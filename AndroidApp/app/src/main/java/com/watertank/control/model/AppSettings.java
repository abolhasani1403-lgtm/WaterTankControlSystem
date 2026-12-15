package com.watertank.control.model;

import com.watertank.control.util.Constants;

/**
 * Holds all app settings (sent to ESP32 on apply).
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class AppSettings {
    public int    sensorMode       = Constants.DEFAULT_SENSOR_MODE;
    public int    tankHeightMm     = Constants.DEFAULT_TANK_HEIGHT;
    public int    tankDiameterMm   = Constants.DEFAULT_TANK_DIAMETER;
    public int    sensorOffsetMm   = Constants.DEFAULT_SENSOR_OFFSET;
    public int    fullDistMm       = Constants.DEFAULT_FULL_DIST;
    public int    offsetMm         = Constants.DEFAULT_OFFSET;
    public float  calibration      = Constants.DEFAULT_CALIBRATION;
    public int    lowLevelPct      = Constants.DEFAULT_LOW_LEVEL;
    public int    highLevelPct     = Constants.DEFAULT_HIGH_LEVEL;
    public boolean flowSensorEnabled = Constants.DEFAULT_FLOW_SENSOR_ENABLED;
    public int    flowCheckSec     = Constants.DEFAULT_FLOW_CHECK;
    public int    pumpRetryMin     = Constants.DEFAULT_RETRY_MIN;
    public int    nrfTimeoutMs     = Constants.DEFAULT_NRF_TIMEOUT;
    public boolean pumpActiveHigh  = Constants.DEFAULT_PUMP_ACTIVE_HIGH;
    public int    flowPulsePerLiter= Constants.DEFAULT_FLOW_PULSE;
    public int    minFlowMlMin     = Constants.DEFAULT_MIN_FLOW_ML_MIN;
    public boolean setControlEnabled = Constants.DEFAULT_SET_CONTROL_EN;
    public boolean enableWatchdog  = Constants.DEFAULT_ENABLE_WATCHDOG;
    public int    nrfChannel       = Constants.DEFAULT_NRF_CHANNEL;
    public int    nrfPaLevel       = Constants.DEFAULT_NRF_PA_LEVEL;
    public int    nrfDataRate      = Constants.DEFAULT_NRF_DATA_RATE;
    public boolean requireBothAgree= Constants.DEFAULT_REQUIRE_BOTH;
    public boolean autoControlEnabled = Constants.DEFAULT_AUTO_CONTROL;

    // Ultrasonic sensor specs & alarm thresholds
    public boolean usEnabled          = Constants.DEFAULT_US_ENABLED;
    public int     usMinDistMm        = Constants.DEFAULT_US_MIN_DIST;
    public int     usMaxDistMm        = Constants.DEFAULT_US_MAX_DIST;
    public boolean usAlarmEnabled     = Constants.DEFAULT_US_ALARM_ENABLED;
    public int     usAlarmLowPct      = Constants.DEFAULT_US_ALARM_LOW_PCT;
    public int     usAlarmHighPct     = Constants.DEFAULT_US_ALARM_HIGH_PCT;

    // Hall-effect float sensors (fixed 500mm apart on rod)
    public int     hallHighDistMm     = Constants.DEFAULT_HALL_HIGH_DIST;

    /**
     * Compute tank volume in liters for a given water level (mm).
     * V = π * r² * h / 1,000,000  (mm³ to liters)
     */
    public double computeVolumeLiters(int levelMm) {
        if (levelMm <= 0 || tankDiameterMm <= 0) return 0.0;
        double r = tankDiameterMm / 2.0;
        double volMm3 = Math.PI * r * r * Math.max(0, Math.min(levelMm, tankHeightMm));
        return volMm3 / 1_000_000.0;
    }

    /**
     * Total tank capacity in liters.
     */
    public double computeTotalLiters() {
        return computeVolumeLiters(tankHeightMm);
    }
}
