package com.watertank.control.model;

/**
 * Telemetry data received from ESP32 (1Hz updates).
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class Telemetry {
    public long   uptimeMs;
    public int    levelMm;
    public int    levelPct;        // 0-100, or 255 = invalid
    public int    usMm;            // raw ultrasonic distance in mm
    public boolean usValid;
    public boolean floatLow;
    public boolean floatHigh;
    public boolean mismatch;
    public int    sensorMode;      // 0=US, 1=Float, 2=Hybrid

    // Remote (Arduino) state
    public boolean pumpState;
    public boolean flowDetected;
    public int     flowRateMlMin;
    public int     pumpMinutes;
    public int     remoteAlarms;
    public int     remoteWdResets;
    public int     remoteNrfQ;
    public int     supplyMv;
    public boolean intakeWaterOk = true;
    public int     espHour = -1;
    public boolean smartActive = false;

    // Aggregated
    public int     alarms;
    public int     systemState;
    public boolean bleConnected;
    public boolean nrfLinkUp;
    public int     nrfQuality;
    public int     rssi;

    // Derived (computed in app from tank dimensions)
    public double  volumeLiters;

    public static Telemetry empty() {
        Telemetry t = new Telemetry();
        t.levelPct = 255;
        return t;
    }

    public boolean hasAlarms() {
        return alarms != 0;
    }
}
