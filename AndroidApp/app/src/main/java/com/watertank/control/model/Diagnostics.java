package com.watertank.control.model;

import com.watertank.control.util.Constants;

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
    public int    nrfChannel  = Constants.DEFAULT_NRF_CHANNEL;
    public int    nrfPaLevel  = Constants.DEFAULT_NRF_PA_LEVEL;
    public int    nrfDataRate = Constants.DEFAULT_NRF_DATA_RATE;
    public boolean nrfPending = false;
    public int    alarms;
}
