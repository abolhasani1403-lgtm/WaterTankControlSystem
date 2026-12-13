package com.watertank.control.ai;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.Calendar;
import java.util.Locale;

/**
 * Multi-year SQLite database for hourly tank telemetry & seasonal consumption analysis.
 * Stores compact hourly aggregates (~1 MB per year) on the phone so seasonal/monthly
 * patterns can be learned over multiple years and synced to ESP32 as a 24h schedule.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class TankHistoryDb extends SQLiteOpenHelper {

    private static final String DB_NAME = "water_tank_history.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE_LOGS = "hourly_logs";

    private static volatile TankHistoryDb INSTANCE;

    private static final String[] SEASON_NAMES_FA = {"بهار", "تابستان", "پاییز", "زمستان"};

    private TankHistoryDb(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    public static TankHistoryDb getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (TankHistoryDb.class) {
                if (INSTANCE == null) {
                    INSTANCE = new TankHistoryDb(context);
                }
            }
        }
        return INSTANCE;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_LOGS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "date_key TEXT NOT NULL, "
                + "year INTEGER NOT NULL, "
                + "month INTEGER NOT NULL, "
                + "season INTEGER NOT NULL, "
                + "dow INTEGER NOT NULL, "
                + "hour INTEGER NOT NULL, "
                + "consumption_pct REAL NOT NULL, "
                + "avg_level_pct REAL NOT NULL, "
                + "water_cut INTEGER NOT NULL DEFAULT 0, "
                + "power_cut INTEGER NOT NULL DEFAULT 0, "
                + "intake_ok INTEGER NOT NULL DEFAULT 1, "
                + "UNIQUE(date_key, hour) ON CONFLICT REPLACE"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_logs_season_hour ON " + TABLE_LOGS + "(season, hour)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    /** Returns 0=بهار, 1=تابستان, 2=پاییز, 3=زمستان */
    public static int getCurrentSeasonIndex() {
        Calendar c = Calendar.getInstance();
        int m = c.get(Calendar.MONTH) + 1; // 1..12
        int d = c.get(Calendar.DAY_OF_MONTH);
        if ((m == 3 && d >= 21) || m == 4 || m == 5 || (m == 6 && d <= 21)) return 0;
        if ((m == 6 && d >= 22) || m == 7 || m == 8 || (m == 9 && d <= 22)) return 1;
        if ((m == 9 && d >= 23) || m == 10 || m == 11 || (m == 12 && d <= 21)) return 2;
        return 3;
    }

    public static String getSeasonNameFa(int seasonIdx) {
        if (seasonIdx < 0 || seasonIdx >= SEASON_NAMES_FA.length) return SEASON_NAMES_FA[0];
        return SEASON_NAMES_FA[seasonIdx];
    }

    public void upsertHourlyLog(String dateKey, int dow, int hour, float consumptionPct,
                                float avgLevelPct, boolean waterCut, boolean powerCut, boolean intakeOk) {
        if (dateKey == null || hour < 0 || hour > 23) return;
        try {
            Calendar c = Calendar.getInstance();
            int year = c.get(Calendar.YEAR);
            int month = c.get(Calendar.MONTH) + 1;
            int season = getCurrentSeasonIndex();

            ContentValues cv = new ContentValues();
            cv.put("date_key", dateKey);
            cv.put("year", year);
            cv.put("month", month);
            cv.put("season", season);
            cv.put("dow", dow);
            cv.put("hour", hour);
            cv.put("consumption_pct", consumptionPct);
            cv.put("avg_level_pct", avgLevelPct);
            cv.put("water_cut", waterCut ? 1 : 0);
            cv.put("power_cut", powerCut ? 1 : 0);
            cv.put("intake_ok", intakeOk ? 1 : 0);

            SQLiteDatabase db = getWritableDatabase();
            db.insertWithOnConflict(TABLE_LOGS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {}
    }

    /**
     * Computes seasonal multiplier for the given season by comparing that season's
     * historical average consumption against the overall multi-year average.
     * Returns 1.0f until at least 24 hourly records exist for meaningful comparison.
     */
    public float getSeasonalMultiplier(int seasonIdx) {
        try {
            SQLiteDatabase db = getReadableDatabase();
            long totalRows = 0;
            double overallAvg = 0.0;
            try (Cursor c = db.rawQuery("SELECT COUNT(*), AVG(consumption_pct) FROM " + TABLE_LOGS, null)) {
                if (c.moveToFirst()) {
                    totalRows = c.getLong(0);
                    overallAvg = c.getDouble(1);
                }
            }
            if (totalRows < 24 || overallAvg <= 0.1) return 1.0f;

            long seasonRows = 0;
            double seasonAvg = 0.0;
            try (Cursor c = db.rawQuery("SELECT COUNT(*), AVG(consumption_pct) FROM " + TABLE_LOGS + " WHERE season=?",
                    new String[]{String.valueOf(seasonIdx)})) {
                if (c.moveToFirst()) {
                    seasonRows = c.getLong(0);
                    seasonAvg = c.getDouble(1);
                }
            }
            if (seasonRows < 12 || seasonAvg <= 0.1) return 1.0f;
            float ratio = (float) (seasonAvg / overallAvg);
            return Math.max(0.85f, Math.min(1.35f, ratio));
        } catch (Exception ignored) {
            return 1.0f;
        }
    }

    public String getSummaryTextFa() {
        try {
            SQLiteDatabase db = getReadableDatabase();
            long totalRows = 0;
            long distinctDays = 0;
            try (Cursor c = db.rawQuery(
                    "SELECT COUNT(*), COUNT(DISTINCT date_key) FROM " + TABLE_LOGS, null)) {
                if (c.moveToFirst()) {
                    totalRows = c.getLong(0);
                    distinctDays = c.getLong(1);
                }
            }
            int curSeason = getCurrentSeasonIndex();
            float mult = getSeasonalMultiplier(curSeason);

            StringBuilder sb = new StringBuilder();
            sb.append(String.format(Locale.US,
                    "لاگ بلندمدت SQLite: %d رکورد ساعتی (%d روز ثبت‌شده) | فصل فعلی: %s (ضریب فصلی: %.2fx)",
                    totalRows, distinctDays, getSeasonNameFa(curSeason), mult));

            try (Cursor c = db.rawQuery(
                    "SELECT season, AVG(consumption_pct), COUNT(*) FROM " + TABLE_LOGS + " GROUP BY season ORDER BY season",
                    null)) {
                if (c.getCount() > 0) {
                    sb.append("\nمیانگین مصرف فصول: ");
                    boolean first = true;
                    while (c.moveToNext()) {
                        if (!first) sb.append(" | ");
                        first = false;
                        int sIdx = c.getInt(0);
                        double avg = c.getDouble(1);
                        sb.append(String.format(Locale.US, "%s: %.1f%%/h", getSeasonNameFa(sIdx), avg));
                    }
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return "لاگ بلندمدت SQLite آماده ثبت داده‌های چندساله است.";
        }
    }
}
