package com.watertank.control.model;

/**
 * Diagnostics data.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class Diagnostics {
    public String fwVersion;
    public String fwAuthor;
    public String buildDate;
    public long   uptimeMs;
    public String resetReason;
    public boolean wdtReset;
    public int    bootCount;
    public long   freeHeap;
    public String chipModel;
    public int    chipRev;
    public int    cpuFreqMHz;
    public long   flashSize;
    public long   nrfTxTotal;
    public long   nrfTxFailed;
    public long   nrfRxCount;
    public int    nrfQuality;
    public int    nrfRssi;
    public long   nrfLastRxMs;
    public int    alarms;
}
