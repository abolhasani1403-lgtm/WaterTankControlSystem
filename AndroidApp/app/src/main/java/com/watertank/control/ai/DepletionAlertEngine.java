package com.watertank.control.ai;

import android.content.Context;

import com.watertank.control.model.AppSettings;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmHistory;

import java.util.Locale;

/**
 * Equal-volume 3-stage water depletion alert engine for 10 residential units:
 * 1) On water cut-off start: snapshots starting % and liters, divides usable
 *    range (startPct -> 10%) into 3 equal-volume segments, and sends initial notice.
 * 2) Stage 1 (1/3 consumed): sends conservation reminder + estimated time to 10%.
 * 3) Stage 2 (2/3 consumed): sends urgent conservation warning + estimated time to 10%.
 * 4) Stage 3 (<= 10%): announces tank empty (usable reserve exhausted).
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class DepletionAlertEngine {

    private static volatile DepletionAlertEngine INSTANCE;
    private final Context appContext;

    private boolean cutActive = false;
    private float cutStartPct = 0f;
    private double cutStartLiters = 0.0;
    private long cutStartMs = 0L;
    private float threshold1Pct = 0f; // 1/3 consumed (2/3 left above 10%)
    private float threshold2Pct = 0f; // 2/3 consumed (1/3 left above 10%)
    private int highestStageSent = -1; // 0=cut started, 1=1/3 used, 2=2/3 used, 3=empty(<=10%)

    private float lastPct = 100f;
    private double lastLiters = 0.0;
    private float lastDrainRatePctPerHour = 8f;

    private DepletionAlertEngine(Context ctx) {
        this.appContext = ctx.getApplicationContext();
    }

    public static DepletionAlertEngine getInstance(Context ctx) {
        if (INSTANCE == null) {
            synchronized (DepletionAlertEngine.class) {
                if (INSTANCE == null) INSTANCE = new DepletionAlertEngine(ctx);
            }
        }
        return INSTANCE;
    }

    public synchronized void onTelemetry(Telemetry t, AppSettings settings, SmartScheduleManager smartMgr) {
        if (t == null || t.levelPct == 255) return;

        int activeHour = smartMgr.getActiveHour();
        boolean isCutNow = smartMgr.isWaterCutAt(activeHour) || !t.intakeWaterOk;
        float pct = t.levelPct;
        double liters = t.volumeLiters > 0 ? t.volumeLiters : settings.computeVolumeLiters(t.levelMm);

        lastPct = pct;
        lastLiters = liters;

        // Estimate drain rate (%/hour): prefer live measured drop if >= 2 minutes elapsed
        float emaRate = Math.max(1.0f, smartMgr.getConsumptionPctForHour(activeHour));
        if (cutActive && cutStartMs > 0) {
            double elapsedHrs = (System.currentTimeMillis() - cutStartMs) / 3600000.0;
            float droppedPct = cutStartPct - pct;
            if (elapsedHrs >= (2.0 / 60.0) && droppedPct >= 1.0f) {
                lastDrainRatePctPerHour = Math.max(1.0f, (float) (droppedPct / elapsedHrs));
            } else {
                lastDrainRatePctPerHour = emaRate;
            }
        } else {
            lastDrainRatePctPerHour = emaRate;
        }

        BaleNotificationManager notifier = BaleNotificationManager.getInstance(appContext);

        if (isCutNow && !cutActive) {
            // Water cut-off just started: snapshot starting volume & divide into 3 equal segments to 10%
            cutActive = true;
            cutStartPct = Math.max(10f, pct);
            cutStartLiters = liters;
            cutStartMs = System.currentTimeMillis();

            float usableSpan = Math.max(0f, cutStartPct - 10f);
            float step = usableSpan / 3.0f;
            threshold1Pct = 10f + (2.0f * step);
            threshold2Pct = 10f + step;
            highestStageSent = 0;

            String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
            String msg = String.format(Locale.US,
                    "آب ورودی به مخزن ساختمان (۱۰ واحد) قطع شد.\n"
                    + "موجودی فعلی: %.0f%% (حدود %.0f لیتر)\n"
                    + "زمان تقریبی تا اتمام ذخیره (۱۰%%): %s\n"
                    + "لطفاً در مصرف آب صرفه‌جویی فرمایید.",
                    cutStartPct, cutStartLiters, eta);
            notifier.sendAlert("اعلان قطعی آب ورودی", msg, null);
            AlarmHistory.getInstance().addCustomAlert("اعلان قطعی آب ورودی", msg, false);
            return;
        }

        if (cutActive && isCutNow) {
            if (pct <= 10f && highestStageSent < 3) {
                highestStageSent = 3;
                String msg = String.format(Locale.US,
                        "موجودی آب مخزن به زیر ۱۰%% (%.0f لیتر) رسید و عملاً خالی است!\n"
                        + "برای جلوگیری از آسیب به پمپ‌های طبقات، مصرف آب را متوقف کنید.",
                        liters);
                notifier.sendAlert("اتمام موجودی آب مخزن (زیر ۱۰٪)", msg, null);
                AlarmHistory.getInstance().addCustomAlert("اتمام موجودی آب مخزن (زیر ۱۰٪)", msg, true);
            } else if (pct <= threshold2Pct && highestStageSent < 2) {
                highestStageSent = 2;
                String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
                String msg = String.format(Locale.US,
                        "دو-سوم آب ذخیره مخزن مصرف شد (مرحله ۲ از ۳).\n"
                        + "موجودی باقی‌مانده: %.0f%% (حدود %.0f لیتر) | آستانه این مرحله: %.0f%%\n"
                        + "با مصرف فعلی تا %s دیگر مخزن به ۱۰%% می‌رسد. مصارف غیرضروری را متوقف کنید.",
                        pct, liters, threshold2Pct, eta);
                notifier.sendAlert("هشدار جدی مصرف آب (دو-سوم مصرف شد)", msg, null);
                AlarmHistory.getInstance().addCustomAlert("هشدار جدی مصرف آب (دو-سوم مصرف شد)", msg, true);
            } else if (pct <= threshold1Pct && highestStageSent < 1) {
                highestStageSent = 1;
                String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
                String msg = String.format(Locale.US,
                        "یک-سوم آب ذخیره مخزن مصرف شد (مرحله ۱ از ۳).\n"
                        + "موجودی باقی‌مانده: %.0f%% (حدود %.0f لیتر)\n"
                        + "با مصرف فعلی تا %s دیگر ذخیره به ۱۰%% می‌رسد. لطفاً مراعات مصرف را بفرمایید.",
                        pct, liters, eta);
                notifier.sendAlert("یادآوری صرفه‌جویی آب (یک-سوم مصرف شد)", msg, null);
                AlarmHistory.getInstance().addCustomAlert("یادآوری صرفه‌جویی آب (یک-سوم مصرف شد)", msg, false);
            }
        } else if (!isCutNow && cutActive) {
            // Water returned
            cutActive = false;
            highestStageSent = -1;
            String msg = String.format(Locale.US,
                    "آب ورودی شبکه مجدداً وصل شد.\nسطح فعلی مخزن: %.0f%% (%.0f لیتر) — پمپ در حال جبران ذخیره است.",
                    pct, liters);
            notifier.sendAlert("وصل مجدد آب ورودی", msg, null);
            AlarmHistory.getInstance().addCustomAlert("وصل مجدد آب ورودی", msg, false);
        }
    }

    public static String formatEtaToEmpty(float currentPct, float drainPctPerHour) {
        if (currentPct <= 10f) return "تمام‌شده (زیر ۱۰٪)";
        float rate = Math.max(0.5f, drainPctPerHour);
        float hoursLeft = (currentPct - 10f) / rate;
        int totalMins = Math.max(1, Math.round(hoursLeft * 60f));
        int hrs = totalMins / 60;
        int mins = totalMins % 60;
        if (hrs == 0) return mins + " دقیقه";
        if (mins == 0) return hrs + " ساعت";
        return hrs + " ساعت و " + mins + " دقیقه";
    }

    public synchronized String getStatusSummaryFa() {
        if (!cutActive) {
            return "وضعیت قطعی/تخلیه: آب ورودی وصل است (در انتظار قطعی برای محاسبه ۳ مرحله‌ای)";
        }
        String stageName;
        if (highestStageSent >= 3) stageName = "مرحله ۳/۳: اتمام موجودی (<=۱۰٪)";
        else if (highestStageSent == 2) stageName = "مرحله ۲/۳: دو-سوم مصرف شده";
        else if (highestStageSent == 1) stageName = "مرحله ۱/۳: یک-سوم مصرف شده";
        else stageName = "شروع قطعی (در انتظار مرحله ۱)";

        return String.format(Locale.US,
                "%s | شروع: %.0f%% ← مرحله۱: %.0f%% ← مرحله۲: %.0f%% ← اتمام: 10%%\n"
                + "تخمین تا اتمام (۱۰%%): %s (موجودی: %.0f لیتر)",
                stageName, cutStartPct, threshold1Pct, threshold2Pct,
                formatEtaToEmpty(lastPct, lastDrainRatePctPerHour), lastLiters);
    }
}
