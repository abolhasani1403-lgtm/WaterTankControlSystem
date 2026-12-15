package com.watertank.control.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.watertank.control.model.AppSettings;

/**
 * Loads/saves settings to SharedPreferences.
 * NOTE: Settings are NOT stored on the ESP32 (no EEPROM). They are
 * stored locally on the phone and pushed to the ESP32 on connect.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class SettingsStorage {

    private final SharedPreferences prefs;

    public SettingsStorage(Context ctx) {
        prefs = ctx.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE);
    }

    public AppSettings load() {
        AppSettings s = new AppSettings();
        s.sensorMode        = prefs.getInt(Constants.PREF_SENSOR_MODE, Constants.DEFAULT_SENSOR_MODE);
        s.tankHeightMm      = prefs.getInt(Constants.PREF_TANK_HEIGHT, Constants.DEFAULT_TANK_HEIGHT);
        s.tankDiameterMm    = prefs.getInt(Constants.PREF_TANK_DIAMETER, Constants.DEFAULT_TANK_DIAMETER);
        s.sensorOffsetMm    = prefs.getInt(Constants.PREF_SENSOR_OFFSET, Constants.DEFAULT_SENSOR_OFFSET);
        s.fullDistMm        = prefs.getInt(Constants.PREF_FULL_DIST, Constants.DEFAULT_FULL_DIST);
        s.offsetMm          = prefs.getInt(Constants.PREF_OFFSET, Constants.DEFAULT_OFFSET);
        s.calibration       = prefs.getFloat(Constants.PREF_CALIBRATION, Constants.DEFAULT_CALIBRATION);
        s.lowLevelPct       = prefs.getInt(Constants.PREF_LOW_LEVEL, Constants.DEFAULT_LOW_LEVEL);
        s.highLevelPct      = prefs.getInt(Constants.PREF_HIGH_LEVEL, Constants.DEFAULT_HIGH_LEVEL);
        s.flowSensorEnabled = prefs.getBoolean(Constants.PREF_FLOW_SENSOR_ENABLED, Constants.DEFAULT_FLOW_SENSOR_ENABLED);
        s.flowCheckSec      = prefs.getInt(Constants.PREF_FLOW_CHECK, Constants.DEFAULT_FLOW_CHECK);
        s.pumpRetryMin      = prefs.getInt(Constants.PREF_RETRY_MIN, Constants.DEFAULT_RETRY_MIN);
        s.nrfTimeoutMs      = prefs.getInt(Constants.PREF_NRF_TIMEOUT, Constants.DEFAULT_NRF_TIMEOUT);
        s.pumpActiveHigh    = prefs.getBoolean(Constants.PREF_PUMP_ACTIVE_HIGH, Constants.DEFAULT_PUMP_ACTIVE_HIGH);
        s.flowPulsePerLiter = prefs.getInt(Constants.PREF_FLOW_PULSE, Constants.DEFAULT_FLOW_PULSE);
        s.minFlowMlMin      = prefs.getInt(Constants.PREF_MIN_FLOW_ML_MIN, Constants.DEFAULT_MIN_FLOW_ML_MIN);
        s.setControlEnabled = prefs.getBoolean(Constants.PREF_SET_CONTROL_EN, Constants.DEFAULT_SET_CONTROL_EN);
        s.enableWatchdog    = prefs.getBoolean(Constants.PREF_ENABLE_WATCHDOG, Constants.DEFAULT_ENABLE_WATCHDOG);
        s.nrfChannel        = prefs.getInt(Constants.PREF_NRF_CHANNEL, Constants.DEFAULT_NRF_CHANNEL);
        s.nrfPaLevel        = prefs.getInt(Constants.PREF_NRF_PA_LEVEL, Constants.DEFAULT_NRF_PA_LEVEL);
        s.nrfDataRate       = prefs.getInt(Constants.PREF_NRF_DATA_RATE, Constants.DEFAULT_NRF_DATA_RATE);
        s.requireBothAgree  = prefs.getBoolean(Constants.PREF_REQUIRE_BOTH, Constants.DEFAULT_REQUIRE_BOTH);
        s.autoControlEnabled= prefs.getBoolean(Constants.PREF_AUTO_CONTROL, Constants.DEFAULT_AUTO_CONTROL);
        s.usEnabled         = prefs.getBoolean(Constants.PREF_US_ENABLED, Constants.DEFAULT_US_ENABLED);
        s.usMinDistMm       = prefs.getInt(Constants.PREF_US_MIN_DIST, Constants.DEFAULT_US_MIN_DIST);
        s.usMaxDistMm       = prefs.getInt(Constants.PREF_US_MAX_DIST, Constants.DEFAULT_US_MAX_DIST);
        s.usAlarmEnabled    = prefs.getBoolean(Constants.PREF_US_ALARM_ENABLED, Constants.DEFAULT_US_ALARM_ENABLED);
        s.usAlarmLowPct     = prefs.getInt(Constants.PREF_US_ALARM_LOW_PCT, Constants.DEFAULT_US_ALARM_LOW_PCT);
        s.usAlarmHighPct    = prefs.getInt(Constants.PREF_US_ALARM_HIGH_PCT, Constants.DEFAULT_US_ALARM_HIGH_PCT);
        s.hallHighDistMm    = prefs.getInt(Constants.PREF_HALL_HIGH_DIST, Constants.DEFAULT_HALL_HIGH_DIST);
        return s;
    }

    public void save(AppSettings s) {
        SharedPreferences.Editor e = prefs.edit();
        e.putInt(Constants.PREF_SENSOR_MODE, s.sensorMode);
        e.putInt(Constants.PREF_TANK_HEIGHT, s.tankHeightMm);
        e.putInt(Constants.PREF_TANK_DIAMETER, s.tankDiameterMm);
        e.putInt(Constants.PREF_SENSOR_OFFSET, s.sensorOffsetMm);
        e.putInt(Constants.PREF_FULL_DIST, s.fullDistMm);
        e.putInt(Constants.PREF_OFFSET, s.offsetMm);
        e.putFloat(Constants.PREF_CALIBRATION, s.calibration);
        e.putInt(Constants.PREF_LOW_LEVEL, s.lowLevelPct);
        e.putInt(Constants.PREF_HIGH_LEVEL, s.highLevelPct);
        e.putBoolean(Constants.PREF_FLOW_SENSOR_ENABLED, s.flowSensorEnabled);
        e.putInt(Constants.PREF_FLOW_CHECK, s.flowCheckSec);
        e.putInt(Constants.PREF_RETRY_MIN, s.pumpRetryMin);
        e.putInt(Constants.PREF_NRF_TIMEOUT, s.nrfTimeoutMs);
        e.putBoolean(Constants.PREF_PUMP_ACTIVE_HIGH, s.pumpActiveHigh);
        e.putInt(Constants.PREF_FLOW_PULSE, s.flowPulsePerLiter);
        e.putInt(Constants.PREF_MIN_FLOW_ML_MIN, s.minFlowMlMin);
        e.putBoolean(Constants.PREF_SET_CONTROL_EN, s.setControlEnabled);
        e.putBoolean(Constants.PREF_ENABLE_WATCHDOG, s.enableWatchdog);
        e.putInt(Constants.PREF_NRF_CHANNEL, s.nrfChannel);
        e.putInt(Constants.PREF_NRF_PA_LEVEL, s.nrfPaLevel);
        e.putInt(Constants.PREF_NRF_DATA_RATE, s.nrfDataRate);
        e.putBoolean(Constants.PREF_REQUIRE_BOTH, s.requireBothAgree);
        e.putBoolean(Constants.PREF_AUTO_CONTROL, s.autoControlEnabled);
        e.putBoolean(Constants.PREF_US_ENABLED, s.usEnabled);
        e.putInt(Constants.PREF_US_MIN_DIST, s.usMinDistMm);
        e.putInt(Constants.PREF_US_MAX_DIST, s.usMaxDistMm);
        e.putBoolean(Constants.PREF_US_ALARM_ENABLED, s.usAlarmEnabled);
        e.putInt(Constants.PREF_US_ALARM_LOW_PCT, s.usAlarmLowPct);
        e.putInt(Constants.PREF_US_ALARM_HIGH_PCT, s.usAlarmHighPct);
        e.putInt(Constants.PREF_HALL_HIGH_DIST, s.hallHighDistMm);
        e.apply();
    }
}
