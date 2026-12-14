package com.watertank.control.util;

import com.watertank.control.model.AlarmEvent;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * In-memory alarm history (singleton).
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class AlarmHistory {
    private static final int MAX_ALARMS = 200;

    private static volatile AlarmHistory INSTANCE;
    private final List<AlarmEvent> alarms = Collections.synchronizedList(new ArrayList<>());
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault());

    private AlarmHistory() {}

    public static AlarmHistory getInstance() {
        if (INSTANCE == null) {
            synchronized (AlarmHistory.class) {
                if (INSTANCE == null) INSTANCE = new AlarmHistory();
            }
        }
        return INSTANCE;
    }

    public AlarmEvent addCustomAlert(String title, String description, boolean critical) {
        return addCustomAlert(title, description, critical, System.currentTimeMillis());
    }

    public AlarmEvent addCustomAlert(String title, String description, boolean critical, long timestampMs) {
        AlarmEvent e = new AlarmEvent(title, description, timestampMs, critical);
        add(e);
        return e;
    }

    public void add(AlarmEvent e) {
        if (e == null) return;
        alarms.add(0, e);  // newest first
        if (alarms.size() > MAX_ALARMS) {
            alarms.remove(alarms.size() - 1);
        }
    }

    public List<AlarmEvent> getAll() {
        return new ArrayList<>(alarms);
    }

    public void clear() {
        alarms.clear();
    }

    public int size() { return alarms.size(); }

    public String formatTime(long timestampMs) {
        return sdf.format(new Date(timestampMs));
    }
}
