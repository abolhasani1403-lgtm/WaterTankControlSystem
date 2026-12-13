package com.watertank.control.ble;

/**
 * Singleton wrapper around BLEManager so all fragments share a single
 * connection and listener multiplexer.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */

import android.content.Context;

import com.watertank.control.model.AlarmEvent;
import com.watertank.control.model.Diagnostics;
import com.watertank.control.model.SystemStatus;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmHistory;
import com.watertank.control.util.JsonParser;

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

    private final BLEManager ble;
    private final List<DataListener> listeners = new ArrayList<>();
    private Telemetry lastTelemetry = Telemetry.empty();
    private SystemStatus lastStatus = SystemStatus.empty();
    private Diagnostics lastDiagnostics = new Diagnostics();

    private BLEConnectionManager(Context ctx) {
        ble = new BLEManager(ctx.getApplicationContext());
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

    @Override
    public void onConnectionStateChanged(BLEManager.State state) {
        // Notify listeners on main thread (BLEManager already does this)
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
                for (DataListener l : new ArrayList<>(listeners)) {
                    l.onTelemetry(lastTelemetry);
                }
                // Auto-record alarms if any new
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
                // ack, nack, info: ignore for now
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
        ble.sendJson(JsonParser.buildCmdJson("pump_on"));
    }
    public void sendPumpOff() {
        ble.sendJson(JsonParser.buildCmdJson("pump_off"));
    }
    public void sendPumpAuto() {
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
    // These methods allow the user to manually connect/disconnect from the ESP32.

    /**
     * Start scanning for the ESP32 and connect to it.
     * Returns false if Bluetooth is not available or not enabled.
     */
    public boolean connect() {
        BLEManager.State s = ble.getState();
        if (s == BLEManager.State.READY || s == BLEManager.State.CONNECTED) {
            return true;  // Already connected
        }
        if (s == BLEManager.State.SCANNING || s == BLEManager.State.CONNECTING) {
            return true;  // Already in progress
        }
        if (!ble.isBluetoothEnabled()) {
            return false;  // BT not enabled
        }
        ble.startScan();
        return true;
    }

    /**
     * Disconnect from the ESP32.
     */
    public void disconnect() {
        ble.disconnect();
    }

    /**
     * Check if currently connected to ESP32.
     */
    public boolean isConnected() {
        return ble.getState() == BLEManager.State.READY;
    }

    /**
     * Get current BLE connection state.
     */
    public BLEManager.State getConnectionState() {
        return ble.getState();
    }
}
