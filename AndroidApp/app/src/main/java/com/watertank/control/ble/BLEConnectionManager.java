package com.watertank.control.ble;

/**
 * Singleton wrapper around BLEManager so all fragments share a single
 * connection and listener multiplexer. Thread-safe BLE listener multiplexer.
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
    private int prevTelemetryAlarms = 0;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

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

    // ---- BLEManager.Listener ----

    public void syncScheduleToEsp32Async(final java.util.function.Consumer<Boolean> cb) {
        if (ble.getState() != BLEManager.State.READY) {
            if (cb != null) mainHandler.post(() -> cb.accept(false));
            return;
        }
        final String json = SmartScheduleManager.getInstance(appContext).buildEspScheduleJson();
        new Thread(() -> {
            boolean ok = ble.sendJson(json);
            if (cb != null) mainHandler.post(() -> cb.accept(ok));
        }).start();
    }

    @Override
    public void onConnectionStateChanged(BLEManager.State state) {
        if (state == BLEManager.State.READY) {
            syncScheduleToEsp32Async(null);
        }
        for (DataListener l : new ArrayList<>(listeners)) {
            l.onConnectionStateChanged(state);
        }
    }

    @Override
    public void onDataReceived(String json) {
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
                int newAlarmBits = lastTelemetry.alarms & ~prevTelemetryAlarms;
                if (newAlarmBits != 0) {
                    AlarmEvent e = new AlarmEvent(
                        newAlarmBits, 0, System.currentTimeMillis());
                    AlarmHistory.getInstance().add(e);
                    for (DataListener l : new ArrayList<>(listeners)) {
                        l.onAlarm(e);
                    }
                }
                prevTelemetryAlarms = lastTelemetry.alarms;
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
        ble.sendJson(JsonParser.buildCmdJson("pump_on"));
    }

    public void sendPumpOff() {
        DepletionAlertEngine.getInstance(appContext).markManualPumpOff(true);
        ble.sendJson(JsonParser.buildCmdJson("pump_off"));
    }

    public void sendPumpAuto() {
        DepletionAlertEngine.getInstance(appContext).markManualPumpOff(false);
        ble.sendJson(JsonParser.buildCmdJson("pump_auto"));
    }

    public void sendEmergencyOff() {
        ble.sendJson(JsonParser.buildCmdJson("emergency_off"));
    }

    public void sendResetAlarms() {
        ble.sendJson(JsonParser.buildCmdJson("reset_alarms"));
    }

    public void sendRestart() {
        ble.sendJson(JsonParser.buildCmdJson("restart"));
    }

    public void requestStatus() {
        ble.sendJson(JsonParser.buildReqJson("status"));
    }

    public void requestDiagnostics() {
        ble.sendJson(JsonParser.buildReqJson("diagnostics"));
    }

    // === Connection control ===

    public boolean connect() {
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
        ble.disconnect();
    }

    public boolean isConnected() {
        return ble.getState() == BLEManager.State.READY;
    }

    public BLEManager.State getConnectionState() {
        return ble.getState();
    }
}
