package com.watertank.control.model;

/**
 * Alarm event received from ESP32.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class AlarmEvent {
    public int     flags;       // bitmask of ALARM_* flags
    public int     code;        // specific code (0 if none)
    public long    timestampMs; // local device time when received
    public String  deviceUptime; // ESP32 uptime at time of alarm
    public String  name;        // human-readable name
    public String  description;

    public AlarmEvent() {}

    public AlarmEvent(int flags, int code, long timestampMs) {
        this.flags = flags;
        this.code = code;
        this.timestampMs = timestampMs;
    }

    public boolean isCritical() {
        // Critical alarms: NRF timeout, watchdog, dry run, pump fault, flow timeout, overcurrent
        int criticalMask = 0x0001 | 0x0002 | 0x0004 | 0x0008 | 0x0010 | 0x0100 | 0x0200;
        return (flags & criticalMask) != 0;
    }
}
