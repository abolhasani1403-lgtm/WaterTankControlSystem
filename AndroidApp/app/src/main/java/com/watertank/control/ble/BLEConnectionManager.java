package com.watertank.control.ble;

/**
 * Singleton wrapper around BLEManager so all fragments share a single
 * connection and listener multiplexer. Includes built-in Demo Mode simulator.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.watertank.control.ai.DepletionAlertEngine;
import com.watertank.control.ai.SmartScheduleManager;
import com.watertank.control.model.AlarmEvent;
import com.watertank.control.model.AppSettings;
import com.watertank.control.model.Diagnostics;
import com.watertank.control.model.SystemStatus;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmHistory;
import com.watertank.control.util.Constants;
import com.watertank.control.util.PersianCalendarHelper;
import com.watertank.control.util.JsonParser;
import com.watertank.control.util.SettingsStorage;

import java.util.ArrayList;
import java.util.List;

public class BLEConnectionManager implements BLEManager.Listener {

    public interface DataListener {
        void onTelemetry(Telemetry t);
        void onStatus(SystemStatus s);
        void onDiagnostics(Diagnostics d);
        void onAlarm(AlarmEvent e);
        void onConnectionStateChanged(BLEManager.State state);
        void onError(String message);
    }

    private static volatile BLEConnectionManager INSTANCE;

    private final Context appContext;
    private final BLEManager ble;
    private final List<DataListener> listeners = new ArrayList<>();
    private Telemetry lastTelemetry = Telemetry.empty();
    private SystemStatus lastStatus = SystemStatus.empty();
    private Diagnostics lastDiagnostics = new Diagnostics();

    // ---- Demo Mode simulator state ----
    private boolean demoMode = false;
    private final Handler demoHandler = new Handler(Looper.getMainLooper());
    private float demoLevelPct = 42f;
    private boolean demoPumpOn = true;
    private boolean demoAutoMode = true;
    private int demoAlarms = 0;
    private long demoStartMs = 0L;
    private long demoSimClockMs = 0L;
    private int demoMinuteOfDay = 0;
    private int demoTickCount = 0;

    private final Runnable demoRunnable = new Runnable() {
        @Override
        public void run() {
            if (!demoMode) return;
            emitDemoTick();
            demoHandler.postDelayed(this, 1000L);
        }
    };

    private BLEConnectionManager(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        ble = new BLEManager(appContext);
        ble.setListener(this);
    }

    public static BLEConnectionManager getInstance(Context ctx) {
        if (INSTANCE == null) {
            synchronized (BLEConnectionManager.class) {
                if (INSTANCE == null) INSTANCE = new BLEConnectionManager(ctx);
            }
        }
        return INSTANCE;
    }

    public BLEManager getBle() { return ble; }

    public void addListener(DataListener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(DataListener l) {
        listeners.remove(l);
    }

    public Telemetry getLastTelemetry() { return lastTelemetry; }
    public SystemStatus getLastStatus() { return lastStatus; }
    public Diagnostics getLastDiagnostics() { return lastDiagnostics; }

    // ---- Demo Mode control ----

    public String getDemoClockText() {
        SmartScheduleManager sm = SmartScheduleManager.getInstance(appContext);
        return String.format(java.util.Locale.US, "%02d:%02d", sm.getDemoSimHour(), sm.getDemoSimMinute());
    }

    public String getDemoForecastSummaryFa() {
        SmartScheduleManager sm = SmartScheduleManager.getInstance(appContext);
        int h = sm.getActiveHour();
        float pct = demoLevelPct;
        boolean waterCut = sm.isWaterCutAt(h);
        boolean powerCut = sm.isPowerCutAt(h);

        String stateStr;
        if (pct >= 90f) stateStr = "مخزن پُر است";
        else if (pct <= 10f) stateStr = "مخزن خالی است";
        else if (demoPumpOn && !waterCut && !powerCut) stateStr = "در حال پر شدن";
        else stateStr = "در حال تخلیه";

        double hrsEmpty = DepletionAlertEngine.estimateHoursToEmpty(
                pct, h, sm.getConsumptionPctForHour(h) * sm.getDemoConsumptionMult(), sm);
        String emptyClock = (pct <= 10f)
                ? "اکنون (خالی)"
                : ("ساعت " + DepletionAlertEngine.formatClockAfterHours(demoSimClockMs, hrsEmpty));
        String refillClock = DepletionAlertEngine.estimateRefillClockFa(pct, h, demoSimClockMs, sm);

        String cutNote = powerCut ? " | قطعی برق" : (waterCut ? " | قطعی آب" : "");
        return String.format(java.util.Locale.US,
                "وضعیت دمو: %s (%.0f%%)%s\nتخمین اتمام (۱۰%%): %s  |  تخمین پُر شدن: %s",
                stateStr, pct, cutNote, emptyClock, refillClock);
    }

    public boolean isDemoMode() {
        return demoMode;
    }

    public void startDemoMode() {
        if (demoMode) return;
        if (ble.getState() != BLEManager.State.DISCONNECTED) {
            ble.disconnect();
        }
        demoMode = true;
        demoLevelPct = 65f;
        demoPumpOn = true;
        demoAutoMode = true;
        demoAlarms = 0;
        demoStartMs = System.currentTimeMillis();
        java.util.Calendar midnightCal = PersianCalendarHelper.nowTehran();
        midnightCal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        midnightCal.set(java.util.Calendar.MINUTE, 0);
        midnightCal.set(java.util.Calendar.SECOND, 0);
        midnightCal.set(java.util.Calendar.MILLISECOND, 0);
        demoSimClockMs = midnightCal.getTimeInMillis();
        demoMinuteOfDay = 0;
        demoTickCount = 0;
        SmartScheduleManager smInit = SmartScheduleManager.getInstance(appContext);
        smInit.setDemoUseSimHour(true);
        smInit.setDemoSimHour(0);
        smInit.setDemoSimMinute(0);
        DepletionAlertEngine.getInstance(appContext).resetSession();

        for (DataListener l : new ArrayList<>(listeners)) {
            l.onConnectionStateChanged(BLEManager.State.READY);
        }
        demoHandler.removeCallbacks(demoRunnable);
        emitDemoTick();
        demoHandler.postDelayed(demoRunnable, 1000L);
    }

    public void refreshDemoFromSettings() {
        if (demoMode) {
            emitDemoTick();
        }
    }

    public void stopDemoMode() {
        if (!demoMode) return;
        demoMode = false;
        demoHandler.removeCallbacks(demoRunnable);
        lastTelemetry = Telemetry.empty();
        for (DataListener l : new ArrayList<>(listeners)) {
            l.onConnectionStateChanged(BLEManager.State.DISCONNECTED);
        }
    }

    private void emitDemoTick() {
        if (!demoMode) return;
        AppSettings settings = new SettingsStorage(appContext).load();
        SmartScheduleManager smartMgr = SmartScheduleManager.getInstance(appContext);
        int speedMin = smartMgr.getDemoTimeSpeedMinPerSec();
        if (smartMgr.isDemoUseSimHour()) {
            if (demoTickCount > 0) {
                int nextMin = demoMinuteOfDay + speedMin;
                if (nextMin >= 24 * 60) {
                    DepletionAlertEngine.getInstance(appContext).resetDailyAlertsForNewCycle();
                }
                demoMinuteOfDay = nextMin % (24 * 60);
                demoSimClockMs += speedMin * 60_000L;
            }
            smartMgr.setDemoSimHour(demoMinuteOfDay / 60);
            smartMgr.setDemoSimMinute(demoMinuteOfDay % 60);
        } else {
            demoSimClockMs = System.currentTimeMillis();
        }

        int activeHour = smartMgr.getActiveHour();
        boolean aiOn = smartMgr.isAiEnabled();
        boolean powerCut = aiOn && smartMgr.isPowerCutAt(activeHour);
        boolean waterCut = aiOn && smartMgr.isWaterCutAt(activeHour);

        int lowThresh = aiOn
                ? smartMgr.getMinPctForHour(activeHour)
                : Math.max(5, Math.min(90, settings.lowLevelPct));
        int highThresh = aiOn
                ? smartMgr.getTargetPctForHour(activeHour)
                : Math.max(lowThresh + 5, Math.min(100, settings.highLevelPct));

        float dtSimHours = speedMin / 60.0f;
        float hourlyCons = (aiOn ? smartMgr.getConsumptionPctForHour(activeHour) : 5.0f)
                * smartMgr.getDemoConsumptionMult();
        float drainThisTick = hourlyCons * dtSimHours;
        float drainRate = Math.max(0.4f, hourlyCons / 8.0f);
        boolean intakeOkNow = !waterCut;
        boolean flowOkNow = !waterCut && intakeOkNow;

        if (powerCut) {
            demoPumpOn = false;
            demoLevelPct -= drainThisTick;
        } else if (demoPumpOn && demoAlarms == 0) {
            if (flowOkNow) {
                demoLevelPct += (18.0f * dtSimHours) - drainThisTick;
            } else {
                demoPumpOn = false;
                demoLevelPct -= drainThisTick;
            }
        } else {
            demoLevelPct -= drainThisTick;
        }
        if (demoLevelPct > 100f) demoLevelPct = 100f;
        if (demoLevelPct < 0f) demoLevelPct = 0f;

        int tankH = settings.tankHeightMm > 0 ? settings.tankHeightMm : Constants.DEFAULT_TANK_HEIGHT;
        int fullDist = Math.max(0, settings.fullDistMm);
        // sensorOffsetMm is "distance from sensor to tank floor" (e.g. 1700mm); fall back to tankH if smaller than fullDist
        int emptyDist = (settings.sensorOffsetMm > fullDist) ? settings.sensorOffsetMm : tankH;
        int usableSpan = Math.max(100, emptyDist - fullDist);

        int rawUsMm = Math.round(emptyDist - usableSpan * (demoLevelPct / 100f));
        int levelMm = Math.max(0, emptyDist - rawUsMm);

        int reedHighDist = settings.hallHighDistMm > 0 ? settings.hallHighDistMm : Constants.DEFAULT_HALL_HIGH_DIST;
        int reedLowDist = reedHighDist + Constants.HALL_SPACING_MM;

        boolean usesUs = (settings.sensorMode != Constants.SENSOR_MODE_FLOAT);
        boolean usesReed = (settings.sensorMode != Constants.SENSOR_MODE_ULTRASONIC);
        boolean usInRange = (rawUsMm >= settings.usMinDistMm && rawUsMm <= settings.usMaxDistMm);
        boolean usValid = settings.usEnabled && usInRange;

        // Both Reed switches are CLOSED (true) when water is at/above them, OPEN (false) when below
        boolean reedHighClosed = usesReed && (rawUsMm <= reedHighDist);
        boolean reedLowClosed  = usesReed && (rawUsMm <= reedLowDist);

        // Self-healing sensor health check & Hybrid control
        boolean reedFault = usesReed && (!reedLowClosed && reedHighClosed);
        if (demoAutoMode && settings.autoControlEnabled && (demoAlarms & Constants.ALARM_EMERGENCY) == 0) {
            if (settings.sensorMode == Constants.SENSOR_MODE_FLOAT || (usesReed && !usValid && !reedFault)) {
                // Reed-only mode (or self-healing fallback when ultrasonic is invalid)
                if (reedHighClosed) demoPumpOn = false;
                else if (!reedLowClosed) demoPumpOn = true;
            } else if (settings.sensorMode == Constants.SENSOR_MODE_ULTRASONIC || (usesUs && usValid && reedFault)) {
                // Ultrasonic-only mode (or self-healing fallback when reed switches fault)
                if (demoLevelPct >= highThresh) demoPumpOn = false;
                else if (demoLevelPct <= lowThresh) demoPumpOn = true;
            } else {
                // Hybrid: tighter-band priority (whichever sensor/switch triggers first keeps band narrower)
                boolean wantOff = reedHighClosed || (demoLevelPct >= highThresh);
                boolean wantOn  = (!reedLowClosed) || (demoLevelPct <= lowThresh);
                if (wantOff) demoPumpOn = false;
                else if (!demoPumpOn && wantOn) demoPumpOn = true;
            }
        }

        demoTickCount++;
        // Periodically feed EMA 7x24 learning matrix in Demo Mode
        if (aiOn && (demoTickCount % 15 == 0)) {
            float estHourlyCons = drainRate * 8.0f;
            smartMgr.recordConsumptionSample(smartMgr.getTodayPersianDow(), activeHour,
                    estHourlyCons, demoLevelPct, intakeOkNow);
        }
        long uptime = System.currentTimeMillis() - demoStartMs;
        int pctInt = Math.round(demoLevelPct);

        // Evaluate ultrasonic alarms dynamically from settings (preserving manual emergency)
        int computedAlarms = (demoAlarms & Constants.ALARM_EMERGENCY);
        if (usesUs && settings.usAlarmEnabled) {
            if (!settings.usEnabled || !usInRange) {
                computedAlarms |= Constants.ALARM_ULTRASONIC_BAD;
            }
            if (pctInt <= settings.usAlarmLowPct) {
                computedAlarms |= Constants.ALARM_US_LOW_LEVEL;
            }
            if (pctInt >= settings.usAlarmHighPct) {
                computedAlarms |= Constants.ALARM_US_OVERFLOW;
            }
        }
        demoAlarms = computedAlarms;

        Telemetry t = new Telemetry();
        t.uptimeMs = uptime;
        t.levelMm = levelMm;
        t.levelPct = pctInt;
        t.usMm = rawUsMm;
        t.usValid = usValid;
        t.floatLow = reedLowClosed;
        t.floatHigh = reedHighClosed;
        t.mismatch = false;
        t.sensorMode = settings.sensorMode;

        t.pumpState = demoPumpOn;
        t.flowDetected = demoPumpOn && flowOkNow;
        t.flowRateMlMin = (demoPumpOn && flowOkNow) ? 18500 : 0;
        t.pumpMinutes = demoTickCount / 60;
        t.remoteAlarms = demoAlarms;
        t.remoteWdResets = 0;
        t.remoteNrfQ = 94;
        t.supplyMv = 5020;

        t.alarms = demoAlarms;
        if (demoAlarms == Constants.ALARM_EMERGENCY) {
            t.systemState = Constants.STATE_EMERGENCY;
        } else if (demoAlarms != 0) {
            t.systemState = Constants.STATE_ALARM;
        } else if (demoPumpOn) {
            t.systemState = Constants.STATE_PUMP_RUNNING;
        } else {
            t.systemState = Constants.STATE_SYSTEM_READY;
        }
        t.bleConnected = true;
        t.nrfLinkUp = true;
        t.nrfQuality = 94;
        t.rssi = -56 - (demoTickCount % 5);
        t.intakeWaterOk = intakeOkNow;
        t.espHour = activeHour;
        t.smartActive = aiOn;
        t.volumeLiters = settings.computeVolumeLiters(levelMm);
        lastTelemetry = t;
        DepletionAlertEngine.getInstance(appContext).onTelemetry(t, settings, smartMgr, demoSimClockMs);

        // Also update Diagnostics & Status so all tabs show live demo data
        Diagnostics d = new Diagnostics();
        d.fwVersion = "1.0.0-DEMO";
        d.fwAuthor = Constants.DEVELOPER_NAME;
        d.buildDate = "2026-07-07";
        d.uptimeMs = uptime;
        d.resetReason = "Demo Simulator";
        d.wdtReset = false;
        d.bootCount = 1;
        d.freeHeap = 184320L;
        d.chipModel = "ESP32-Demo";
        d.chipRev = 3;
        d.cpuFreqMHz = 240;
        d.flashSize = 4194304L;
        d.nrfTxTotal = demoTickCount * 2L;
        d.nrfTxFailed = 0L;
        d.nrfRxCount = demoTickCount * 2L;
        d.nrfQuality = t.nrfQuality;
        d.nrfRssi = t.rssi;
        d.nrfLastRxMs = 120L;
        d.alarms = demoAlarms;
        lastDiagnostics = d;

        SystemStatus s = new SystemStatus();
        s.fwVersion = d.fwVersion;
        s.author = Constants.DEVELOPER_NAME;
        s.uptimeMs = uptime;
        s.state = t.systemState;
        s.alarms = demoAlarms;
        s.sensorMode = t.sensorMode;
        s.usMm = t.usMm;
        s.usValid = true;
        s.floatLow = t.floatLow;
        s.floatHigh = t.floatHigh;
        s.levelMm = t.levelMm;
        s.levelPct = t.levelPct;
        s.nrfLinkUp = true;
        s.nrfQuality = t.nrfQuality;
        s.rssi = t.rssi;
        s.pumpState = t.pumpState;
        s.flowDetected = t.flowDetected;
        s.flowRateMlMin = t.flowRateMlMin;
        s.settings = settings;
        lastStatus = s;

        for (DataListener l : new ArrayList<>(listeners)) {
            l.onTelemetry(t);
            l.onDiagnostics(d);
            l.onStatus(s);
        }
    }

    // ---- BLEManager.Listener ----

    public void syncScheduleToEsp32Async(final java.util.function.Consumer<Boolean> cb) {
        if (demoMode || ble.getState() != BLEManager.State.READY) {
            if (cb != null) demoHandler.post(() -> cb.accept(false));
            return;
        }
        final String json = SmartScheduleManager.getInstance(appContext).buildEspScheduleJson();
        new Thread(() -> {
            boolean ok = ble.sendJson(json);
            if (cb != null) demoHandler.post(() -> cb.accept(ok));
        }).start();
    }

    @Override
    public void onConnectionStateChanged(BLEManager.State state) {
        if (demoMode) return;
        if (state == BLEManager.State.READY) {
            syncScheduleToEsp32Async(null);
        }
        for (DataListener l : new ArrayList<>(listeners)) {
            l.onConnectionStateChanged(state);
        }
    }

    @Override
    public void onDataReceived(String json) {
        if (demoMode) return;
        String type = JsonParser.getType(json);
        switch (type) {
            case JsonParser.MSG_TELEMETRY: {
                lastTelemetry = JsonParser.parseTelemetry(json);
                AppSettings curSet = new SettingsStorage(appContext).load();
                lastTelemetry.volumeLiters = curSet.computeVolumeLiters(lastTelemetry.levelMm);
                DepletionAlertEngine.getInstance(appContext).onTelemetry(
                        lastTelemetry, curSet, SmartScheduleManager.getInstance(appContext));
                for (DataListener l : new ArrayList<>(listeners)) {
                    l.onTelemetry(lastTelemetry);
                }
                if (lastTelemetry.alarms != 0) {
                    AlarmEvent e = new AlarmEvent(
                        lastTelemetry.alarms, 0, System.currentTimeMillis());
                    AlarmHistory.getInstance().add(e);
                }
                break;
            }
            case JsonParser.MSG_STATUS: {
                lastStatus = JsonParser.parseStatus(json);
                for (DataListener l : new ArrayList<>(listeners)) {
                    l.onStatus(lastStatus);
                }
                break;
            }
            case JsonParser.MSG_DIAGNOSTICS: {
                lastDiagnostics = JsonParser.parseDiagnostics(json);
                for (DataListener l : new ArrayList<>(listeners)) {
                    l.onDiagnostics(lastDiagnostics);
                }
                break;
            }
            case JsonParser.MSG_ALARM: {
                AlarmEvent e = JsonParser.parseAlarm(json);
                if (e != null) {
                    AlarmHistory.getInstance().add(e);
                    for (DataListener l : new ArrayList<>(listeners)) {
                        l.onAlarm(e);
                    }
                }
                break;
            }
            default:
                break;
        }
    }

    @Override
    public void onScanStarted() {}

    @Override
    public void onScanStopped() {}

    @Override
    public void onError(String message) {
        for (DataListener l : new ArrayList<>(listeners)) {
            l.onError(message);
        }
    }

    // Convenience senders
    public void sendPumpOn() {
        DepletionAlertEngine.getInstance(appContext).markManualPumpOff(false);
        if (demoMode) {
            demoAutoMode = false;
            if (demoAlarms == 0) demoPumpOn = true;
            emitDemoTick();
            return;
        }
        ble.sendJson(JsonParser.buildCmdJson("pump_on"));
    }

    public void sendPumpOff() {
        DepletionAlertEngine.getInstance(appContext).markManualPumpOff(true);
        if (demoMode) {
            demoAutoMode = false;
            demoPumpOn = false;
            emitDemoTick();
            return;
        }
        ble.sendJson(JsonParser.buildCmdJson("pump_off"));
    }

    public void sendPumpAuto() {
        DepletionAlertEngine.getInstance(appContext).markManualPumpOff(false);
        if (demoMode) {
            demoAutoMode = true;
            emitDemoTick();
            return;
        }
        ble.sendJson(JsonParser.buildCmdJson("pump_auto"));
    }

    public void sendEmergencyOff() {
        if (demoMode) {
            demoAutoMode = false;
            demoPumpOn = false;
            demoAlarms = Constants.ALARM_EMERGENCY;
            AlarmEvent e = new AlarmEvent(Constants.ALARM_EMERGENCY, 0, System.currentTimeMillis());
            AlarmHistory.getInstance().add(e);
            for (DataListener l : new ArrayList<>(listeners)) {
                l.onAlarm(e);
            }
            emitDemoTick();
            return;
        }
        ble.sendJson(JsonParser.buildCmdJson("emergency_off"));
    }

    public void sendResetAlarms() {
        if (demoMode) {
            demoAlarms = 0;
            emitDemoTick();
            return;
        }
        ble.sendJson(JsonParser.buildCmdJson("reset_alarms"));
    }

    public void sendRestart() {
        if (demoMode) {
            demoStartMs = System.currentTimeMillis();
            demoTickCount = 0;
            emitDemoTick();
            return;
        }
        ble.sendJson(JsonParser.buildCmdJson("restart"));
    }

    public void requestStatus() {
        if (demoMode) {
            for (DataListener l : new ArrayList<>(listeners)) {
                l.onStatus(lastStatus);
            }
            return;
        }
        ble.sendJson(JsonParser.buildReqJson("status"));
    }

    public void requestDiagnostics() {
        if (demoMode) {
            for (DataListener l : new ArrayList<>(listeners)) {
                l.onDiagnostics(lastDiagnostics);
            }
            return;
        }
        ble.sendJson(JsonParser.buildReqJson("diagnostics"));
    }

    // === Connection control ===

    public boolean connect() {
        if (demoMode) {
            stopDemoMode();
        }
        BLEManager.State s = ble.getState();
        if (s == BLEManager.State.READY || s == BLEManager.State.CONNECTED) {
            return true;
        }
        if (s == BLEManager.State.SCANNING || s == BLEManager.State.CONNECTING) {
            return true;
        }
        if (!ble.isBluetoothEnabled()) {
            return false;
        }
        ble.startScan();
        return true;
    }

    public void disconnect() {
        if (demoMode) {
            stopDemoMode();
            return;
        }
        ble.disconnect();
    }

    public boolean isConnected() {
        return demoMode || ble.getState() == BLEManager.State.READY;
    }

    public BLEManager.State getConnectionState() {
        return demoMode ? BLEManager.State.READY : ble.getState();
    }
}
