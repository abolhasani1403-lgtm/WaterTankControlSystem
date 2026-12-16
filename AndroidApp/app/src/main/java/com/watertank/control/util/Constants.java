package com.watertank.control.util;

/**
 * Central constants for the app.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public final class Constants {

    private Constants() {}

    // BLE Service and Characteristic UUIDs (must match ESP32 firmware)
    public static final String BLE_SERVICE_UUID = "6e400001-b5a3-f393-e0a9-e50e24dcca9e";
    public static final String BLE_CHAR_TX_UUID = "6e400002-b5a3-f393-e0a9-e50e24dcca9e";  // notify
    public static final String BLE_CHAR_RX_UUID = "6e400003-b5a3-f393-e0a9-e50e24dcca9e";  // write

    public static final String BLE_DEVICE_NAME = "WaterTankCtrl";

    // BLE message types
    public static final String MSG_TELEMETRY    = "telemetry";
    public static final String MSG_STATUS       = "status";
    public static final String MSG_ALARM        = "alarm";
    public static final String MSG_DIAGNOSTICS  = "diagnostics";
    public static final String MSG_ACK          = "ack";
    public static final String MSG_NACK         = "nack";
    public static final String MSG_INFO         = "info";

    // Sensor modes
    public static final int SENSOR_MODE_ULTRASONIC = 0;
    public static final int SENSOR_MODE_FLOAT      = 1;
    public static final int SENSOR_MODE_HYBRID     = 2;
    public static final int DEFAULT_SENSOR_MODE    = SENSOR_MODE_HYBRID;

    // System states (must match ESP32 Config.h SystemState enum)
    public static final int STATE_BOOTING          = 0;
    public static final int STATE_WAITING_FOR_APP  = 1;
    public static final int STATE_APP_CONNECTED    = 2;
    public static final int STATE_NRF_CHECKING     = 3;
    public static final int STATE_SYSTEM_READY     = 4;
    public static final int STATE_PUMP_RUNNING     = 5;
    public static final int STATE_ALARM            = 6;
    public static final int STATE_COMM_FAULT       = 7;
    public static final int STATE_SENSOR_FAULT     = 8;
    public static final int STATE_EMERGENCY        = 9;

    // BLE commands
    public static final String CMD_CONNECT         = "connect";
    public static final String CMD_DISCONNECT      = "disconnect";

    // Alarm flags (must match Protocol.h)
    public static final int ALARM_NRF_TIMEOUT    = 0x0001;
    public static final int ALARM_WATCHDOG_RESET = 0x0002;
    public static final int ALARM_DRY_RUN        = 0x0004;
    public static final int ALARM_PUMP_FAULT     = 0x0008;
    public static final int ALARM_FLOW_TIMEOUT   = 0x0010;
    public static final int ALARM_SENSOR_FAIL    = 0x0020;
    public static final int ALARM_MISMATCH       = 0x0040;
    public static final int ALARM_FLOAT_FAULT    = 0x0080;
    public static final int ALARM_OVERCURRENT    = 0x0100;
    public static final int ALARM_SYSTEM         = 0x0200;
    public static final int ALARM_ULTRASONIC_BAD = 0x0400;
    public static final int ALARM_CONFIG_ERROR   = 0x0800;
    public static final int ALARM_EMERGENCY      = 0x1000;
    public static final int ALARM_US_LOW_LEVEL   = 0x2000;
    public static final int ALARM_US_OVERFLOW    = 0x4000;

    // SharedPreferences keys
    public static final String PREFS_NAME = "water_tank_prefs";
    public static final String PREF_SENSOR_MODE = "sensor_mode";
    public static final String PREF_TANK_HEIGHT = "tank_height_mm";
    public static final String PREF_TANK_DIAMETER = "tank_diameter_mm";
    public static final String PREF_SENSOR_OFFSET = "sensor_offset_mm";
    public static final String PREF_FULL_DIST = "full_dist_mm";
    public static final String PREF_OFFSET = "offset_mm";
    public static final String PREF_CALIBRATION = "calibration";
    public static final String PREF_LOW_LEVEL = "low_level_pct";
    public static final String PREF_HIGH_LEVEL = "high_level_pct";
    public static final String PREF_FLOW_CHECK = "flow_check_sec";
    public static final String PREF_RETRY_MIN = "retry_min";
    public static final String PREF_NRF_TIMEOUT = "nrf_timeout_ms";
    public static final String PREF_PUMP_ACTIVE_HIGH = "pump_active_high";
    public static final String PREF_FLOW_PULSE = "flow_pulse_per_liter";
    public static final String PREF_FLOW_MIN_PULSES = "flow_min_pulses";
    public static final String PREF_MIN_FLOW_ML_MIN = "min_flow_ml_min";
    public static final String PREF_SET_CONTROL_EN = "set_control_enabled";
    public static final String PREF_ENABLE_WATCHDOG = "enable_watchdog";
    public static final String PREF_NRF_CHANNEL = "nrf_channel";
    public static final String PREF_NRF_PA_LEVEL = "nrf_pa_level";
    public static final String PREF_NRF_DATA_RATE = "nrf_data_rate";
    public static final String PREF_REQUIRE_BOTH = "require_both_agree";
    public static final String PREF_AUTO_CONTROL = "auto_control";
    public static final String PREF_FLOW_SENSOR_ENABLED = "flow_sensor_enabled";
    public static final String PREF_US_ENABLED = "us_enabled";
    public static final String PREF_US_MIN_DIST = "us_min_dist_mm";
    public static final String PREF_US_MAX_DIST = "us_max_dist_mm";
    public static final String PREF_US_ALARM_ENABLED = "us_alarm_enabled";
    public static final String PREF_US_ALARM_LOW_PCT = "us_alarm_low_pct";
    public static final String PREF_US_ALARM_HIGH_PCT = "us_alarm_high_pct";
    public static final String PREF_HALL_HIGH_DIST = "hall_high_dist_mm";

    // Default values
    public static final int DEFAULT_TANK_HEIGHT = 2000;
    public static final int DEFAULT_TANK_DIAMETER = 1000;
    public static final int DEFAULT_SENSOR_OFFSET = 100;
    public static final int DEFAULT_FULL_DIST = 100;
    public static final int DEFAULT_OFFSET = 0;
    public static final float DEFAULT_CALIBRATION = 1.0f;
    public static final int DEFAULT_LOW_LEVEL = 20;
    public static final int DEFAULT_HIGH_LEVEL = 90;
    public static final int DEFAULT_FLOW_CHECK = 6;
    public static final int DEFAULT_RETRY_MIN = 30;
    public static final int DEFAULT_NRF_TIMEOUT = 5000;
    public static final boolean DEFAULT_PUMP_ACTIVE_HIGH = true;
    public static final int DEFAULT_FLOW_PULSE = 450;
    public static final int DEFAULT_FLOW_MIN_PULSES = 1;
    public static final int DEFAULT_MIN_FLOW_ML_MIN = 200;
    public static final boolean DEFAULT_SET_CONTROL_EN = false;
    public static final boolean DEFAULT_ENABLE_WATCHDOG = true;
    public static final int DEFAULT_NRF_CHANNEL = 108;
    public static final int DEFAULT_NRF_PA_LEVEL = 3;
    public static final int DEFAULT_NRF_DATA_RATE = 0;
    public static final boolean DEFAULT_REQUIRE_BOTH = false;
    public static final boolean DEFAULT_AUTO_CONTROL = true;
    public static final boolean DEFAULT_US_ENABLED = true;
    public static final boolean DEFAULT_FLOW_SENSOR_ENABLED = true;
    public static final int DEFAULT_US_MIN_DIST = 200;
    public static final int DEFAULT_US_MAX_DIST = 4500;
    public static final boolean DEFAULT_US_ALARM_ENABLED = true;
    public static final int DEFAULT_US_ALARM_LOW_PCT = 15;
    public static final int DEFAULT_US_ALARM_HIGH_PCT = 95;
    public static final int DEFAULT_HALL_HIGH_DIST = 350;
    public static final int HALL_SPACING_MM = 500;

    // Request codes
    public static final int REQ_BLUETOOTH_PERMISSIONS = 1001;
    public static final int REQ_ENABLE_BT = 1002;

    // Developer info
    public static final String DEVELOPER_NAME = "احسان ابوالحسنی";
    public static final String DEVELOPER_NAME_EN = "Ehsan Abolhasani";
    public static final String APP_VERSION = "3.7.9";
}
