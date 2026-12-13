package com.watertank.control.model;

/**
 * Full system status (received on request).
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class SystemStatus {
    public String fwVersion;
    public String author;
    public String buildDate;
    public long   uptimeMs;
    public int    state;
    public int    bleState;
    public int    nrfState;
    public String resetReason;
    public boolean wdtReset;
    public int    alarms;

    // Sensor block
    public int    sensorMode;
    public int    usMm;
    public boolean usValid;
    public boolean floatLow;
    public boolean floatHigh;
    public boolean floatLowOk;
    public boolean floatHighOk;
    public int    levelMm;
    public int    levelPct;
    public boolean mismatch;
    public int    failFlags;

    // NRF block
    public boolean nrfLinkUp;
    public int     nrfQuality;
    public int     rssi;
    public long    nrfLastRxMs;
    public long    nrfTxAttempts;
    public long    nrfTxFailures;
    public long    nrfRxCount;

    // Remote (Arduino) block
    public boolean pumpState;
    public boolean flowDetected;
    public int     flowRateMlMin;
    public int     flowPulses;
    public int     pumpMinutes;
    public int     remoteAlarms;
    public int     remoteWdResets;
    public int     remoteNrfQ;
    public int     supplyMv;
    public String  remoteFwVersion;

    // Settings block
    public AppSettings settings = new AppSettings();

    public static SystemStatus empty() {
        return new SystemStatus();
    }
}
