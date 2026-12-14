package com.watertank.control.util;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Pure Java Shamsi (Jalali) calendar converter & Tehran (Asia/Tehran) clock helper.
 * Zero external dependencies.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public final class PersianCalendarHelper {

    public static final TimeZone TEHRAN_TZ = TimeZone.getTimeZone("Asia/Tehran");

    private static final String[] JALALI_MONTHS = {
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    };

    private static final String[] PERSIAN_DAYS = {
        "شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنج‌شنبه", "جمعه"
    };

    private PersianCalendarHelper() {}

    public static Calendar nowTehran() {
        return Calendar.getInstance(TEHRAN_TZ);
    }

    public static String getTehranTimeString() {
        Calendar c = nowTehran();
        return String.format(Locale.US, "%02d:%02d",
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    /** Returns 0=شنبه .. 6=جمعه for a Calendar */
    public static int getPersianDow(Calendar cal) {
        return cal.get(Calendar.DAY_OF_WEEK) % 7;
    }

    public static String getPersianDayName(int dow) {
        if (dow < 0 || dow >= PERSIAN_DAYS.length) return PERSIAN_DAYS[0];
        return PERSIAN_DAYS[dow];
    }

    public static String getJalaliMonthName(int jm) {
        if (jm < 1 || jm > 12) return JALALI_MONTHS[0];
        return JALALI_MONTHS[jm - 1];
    }

    public static int[] gregorianToJalali(int gy, int gm, int gd) {
        int[] gdm = {0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334};
        int gy2 = (gm > 2) ? (gy + 1) : gy;
        int days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100)
                + ((gy2 + 399) / 400) + gd + gdm[gm - 1];
        int jy = -1595 + (33 * (days / 12053));
        days %= 12053;
        jy += 4 * (days / 1461);
        days %= 1461;
        if (days > 365) {
            jy += (days - 1) / 365;
            days = (days - 1) % 365;
        }
        int jm, jd;
        if (days < 186) {
            jm = 1 + (days / 31);
            jd = 1 + (days % 31);
        } else {
            jm = 7 + ((days - 186) / 30);
            jd = 1 + ((days - 186) % 30);
        }
        return new int[]{jy, jm, jd};
    }

    public static int[] jalaliToGregorian(int jy, int jm, int jd) {
        int jy2 = jy + 1595;
        int days = -355668 + (365 * jy2) + ((jy2 / 33) * 8) + (((jy2 % 33) + 3) / 4)
                + jd + ((jm < 7) ? ((jm - 1) * 31) : (((jm - 7) * 30) + 186));
        int gy = 400 * (days / 146097);
        days %= 146097;
        if (days > 36524) {
            days--;
            gy += 100 * (days / 36524);
            days %= 36524;
            if (days >= 365) days++;
        }
        gy += 4 * (days / 1461);
        days %= 1461;
        if (days > 365) {
            gy += (days - 1) / 365;
            days = (days - 1) % 365;
        }
        int gd = days + 1;
        boolean leap = (gy % 4 == 0 && gy % 100 != 0) || (gy % 400 == 0);
        int[] salA = {0, 31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
        int gm = 0;
        while (gm < 13 && gd > salA[gm]) {
            gd -= salA[gm];
            gm++;
        }
        return new int[]{gy, gm, gd};
    }

    public static int[] getTodayJalaliTehran() {
        Calendar c = nowTehran();
        return gregorianToJalali(
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH)
        );
    }

    public static String formatJalaliKey(int jy, int jm, int jd) {
        return String.format(Locale.US, "%04d-%02d-%02d", jy, jm, jd);
    }

    public static String formatJalaliDisplay(String key) {
        if (key == null || key.trim().isEmpty()) return "";
        String norm = key.trim().replace('/', '-');
        String[] parts = norm.split("-");
        if (parts.length == 3) {
            try {
                int y = Integer.parseInt(parts[0]);
                int m = Integer.parseInt(parts[1]);
                int d = Integer.parseInt(parts[2]);
                if (y >= 1900) {
                    int[] j = gregorianToJalali(y, m, d);
                    return String.format(Locale.US, "%04d/%02d/%02d", j[0], j[1], j[2]);
                }
            } catch (Exception ignored) {}
        }
        return norm.replace('-', '/');
    }

    public static boolean isJalaliLeap(int jy) {
        int[] g1 = jalaliToGregorian(jy, 12, 29);
        Calendar c = Calendar.getInstance(TEHRAN_TZ);
        c.set(g1[0], g1[1] - 1, g1[2], 12, 0, 0);
        c.add(Calendar.DAY_OF_MONTH, 1);
        int[] next = gregorianToJalali(
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH)
        );
        return next[1] == 12 && next[2] == 30;
    }

    public static int getJalaliMonthDays(int jy, int jm) {
        if (jm <= 6) return 31;
        if (jm <= 11) return 30;
        return isJalaliLeap(jy) ? 30 : 29;
    }

    /** Returns 0=شنبه .. 6=جمعه for a Jalali date */
    public static int getJalaliDow(int jy, int jm, int jd) {
        int[] g = jalaliToGregorian(jy, jm, jd);
        Calendar c = Calendar.getInstance(TEHRAN_TZ);
        c.set(g[0], g[1] - 1, g[2], 12, 0, 0);
        return getPersianDow(c);
    }

    /** Returns 0=بهار, 1=تابستان, 2=پاییز, 3=زمستان */
    public static int getCurrentSeasonIndexTehran() {
        int[] j = getTodayJalaliTehran();
        return (j[1] - 1) / 3;
    }
}
