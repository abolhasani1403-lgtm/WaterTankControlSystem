package com.watertank.control.ble;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.watertank.control.util.Constants;

import java.util.UUID;

/**
 * BLE Central manager that connects to ESP32 GATT server.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class BLEManager {

    private static final String TAG = "BLEManager";

    public interface Listener {
        void onConnectionStateChanged(State state);
        void onDataReceived(String json);
        void onScanStarted();
        void onScanStopped();
        void onError(String message);
    }

    public enum State {
        DISCONNECTED,
        SCANNING,
        CONNECTING,
        CONNECTED,
        DISCOVERING,
        READY,
        ERROR
    }

    private final Context ctx;
    private final BluetoothManager bm;
    private final BluetoothAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Listener listener;

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic txChar;
    private BluetoothGattCharacteristic rxChar;
    private State state = State.DISCONNECTED;

    // RX buffer accumulation
    private final StringBuilder rxBuffer = new StringBuilder();

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            String name = device.getName() != null ? device.getName() : "";

            // Match by exact name OR by service UUID in scan record
            boolean nameMatch = Constants.BLE_DEVICE_NAME.equals(name);
            boolean uuidMatch = false;

            // Check if the scan record contains our service UUID
            android.bluetooth.le.ScanRecord record = result.getScanRecord();
            if (record != null) {
                java.util.List<android.os.ParcelUuid> uuids = record.getServiceUuids();
                if (uuids != null) {
                    for (android.os.ParcelUuid puuid : uuids) {
                        if (Constants.BLE_SERVICE_UUID.equalsIgnoreCase(puuid.getUuid().toString())) {
                            uuidMatch = true;
                            break;
                        }
                    }
                }
            }

            if (nameMatch || uuidMatch) {
                Log.i(TAG, "Found target device: " + name + " (nameMatch=" + nameMatch + ", uuidMatch=" + uuidMatch + ")");
                stopScan();
                connectToDevice(device);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            Log.e(TAG, "Scan failed: " + errorCode);
            setState(State.ERROR);
            if (listener != null) listener.onError("Scan failed: " + errorCode);
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    setState(State.DISCOVERING);
                    g.discoverServices();
                } else {
                    Log.e(TAG, "GATT connect failed: " + status);
                    setState(State.ERROR);
                    if (listener != null) listener.onError("GATT connect failed: " + status);
                    cleanup();
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                setState(State.DISCONNECTED);
                cleanup();
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.e(TAG, "Service discovery failed: " + status);
                setState(State.ERROR);
                return;
            }
            // Get characteristics
            txChar = g.getService(UUID.fromString(Constants.BLE_SERVICE_UUID))
                       .getCharacteristic(UUID.fromString(Constants.BLE_CHAR_TX_UUID));
            rxChar = g.getService(UUID.fromString(Constants.BLE_SERVICE_UUID))
                       .getCharacteristic(UUID.fromString(Constants.BLE_CHAR_RX_UUID));

            if (txChar == null || rxChar == null) {
                Log.e(TAG, "Characteristics not found");
                setState(State.ERROR);
                if (listener != null) listener.onError("Characteristics not found");
                return;
            }

            // Enable notifications on TX characteristic
            // This is critical for receiving data from ESP32
            g.setCharacteristicNotification(txChar, true);
            BluetoothGattDescriptor desc = txChar.getDescriptor(
                UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"));
            if (desc != null) {
                desc.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                g.writeDescriptor(desc);
            }

            // Request higher MTU for faster data transfer
            // Note: This is asynchronous, we don't wait for it
            g.requestMtu(247);

            // Mark as READY - the app can now send/receive data
            // Note: writeDescriptor is async but we proceed anyway;
            // notifications will start working once the descriptor write completes
            setState(State.READY);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g,
                                            BluetoothGattCharacteristic c) {
            // New API on Android 13 (T) uses a different signature, but for compatibility
            // we use the deprecated version which still works on all API levels.
            byte[] value = c.getValue();
            if (value == null) return;
            String chunk = new String(value);
            rxBuffer.append(chunk);

            // Try to extract complete JSON messages (brace-balanced)
            int start = -1;
            int depth = 0;
            for (int i = 0; i < rxBuffer.length(); i++) {
                char ch = rxBuffer.charAt(i);
                if (ch == '{') {
                    if (depth == 0) start = i;
                    depth++;
                } else if (ch == '}') {
                    depth--;
                    if (depth == 0 && start >= 0) {
                        final String msg = rxBuffer.substring(start, i + 1);
                        handler.post(() -> {
                            if (listener != null) listener.onDataReceived(msg);
                        });
                        // remove consumed portion
                        rxBuffer.delete(0, i + 1);
                        i = -1;  // restart scan
                        start = -1;
                    }
                }
            }
            // Discard if buffer grows too large without finding JSON
            if (rxBuffer.length() > 8192) {
                rxBuffer.setLength(0);
            }
        }

        @SuppressLint("NewApi")
        @Override
        public void onCharacteristicWrite(BluetoothGatt g,
                                          BluetoothGattCharacteristic c, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.w(TAG, "Write failed: " + status);
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            Log.i(TAG, "MTU changed to " + mtu);
        }
    };

    public BLEManager(Context ctx) {
        this.ctx = ctx;
        this.bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        this.adapter = bm != null ? bm.getAdapter() : null;
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public State getState() { return state; }

    public boolean isBluetoothEnabled() {
        return adapter != null && adapter.isEnabled();
    }

    private void setState(State s) {
        this.state = s;
        handler.post(() -> {
            if (listener != null) listener.onConnectionStateChanged(s);
        });
    }

    @SuppressLint("MissingPermission")
    public void startScan() {
        if (adapter == null || !adapter.isEnabled()) {
            setState(State.ERROR);
            if (listener != null) listener.onError("Bluetooth not enabled");
            return;
        }
        setState(State.SCANNING);
        if (listener != null) listener.onScanStarted();

        android.bluetooth.le.BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            setState(State.ERROR);
            if (listener != null) listener.onError("Scanner unavailable");
            return;
        }
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .build();
        scanner.startScan(null, settings, scanCallback);

        // Auto-stop after 10 seconds
        handler.postDelayed(() -> {
            if (state == State.SCANNING) {
                stopScan();
                setState(State.DISCONNECTED);
                if (listener != null) listener.onError("Device not found");
            }
        }, 10000);
    }

    @SuppressLint("MissingPermission")
    public void stopScan() {
        if (adapter == null) return;
        android.bluetooth.le.BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (Exception ignored) {}
        }
        if (listener != null) listener.onScanStopped();
    }

    @SuppressLint("MissingPermission")
    private void connectToDevice(BluetoothDevice device) {
        setState(State.CONNECTING);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            gatt = device.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        } else {
            gatt = device.connectGatt(ctx, false, gattCallback);
        }
    }

    @SuppressLint("MissingPermission")
    public void disconnect() {
        if (gatt != null) {
            gatt.disconnect();
        }
    }

    @SuppressLint("MissingPermission")
    private void cleanup() {
        if (gatt != null) {
            try {
                gatt.close();
            } catch (Exception ignored) {}
            gatt = null;
        }
        txChar = null;
        rxChar = null;
        rxBuffer.setLength(0);
    }

    @SuppressLint("MissingPermission")
    public boolean sendJson(String json) {
        if (gatt == null || rxChar == null || state != State.READY) {
            return false;
        }
        // Chunk into MTU - 3
        int chunkSize = 20;  // safe default
        int total = json.length();
        int sent = 0;
        while (sent < total) {
            int len = Math.min(chunkSize, total - sent);
            String chunk = json.substring(sent, sent + len);
            rxChar.setValue(chunk);
            rxChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            boolean ok = gatt.writeCharacteristic(rxChar);
            if (!ok) {
                Log.w(TAG, "Write chunk failed at offset " + sent);
                return false;
            }
            sent += len;
            try { Thread.sleep(20); } catch (InterruptedException ignored) {}
        }
        // Send terminator
        rxChar.setValue("\n");
        gatt.writeCharacteristic(rxChar);
        return true;
    }
}
