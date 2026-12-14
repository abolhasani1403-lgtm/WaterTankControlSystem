package com.watertank.control.ai;

import android.content.Context;

import com.watertank.control.model.AppSettings;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmHistory;

import java.util.Locale;

/**
 * Intelligent Multi-Situation Alert Engine for a 10-unit residential building:
 * 1) Water cut-off: 3 equal-volume stages from cut-start % down to 10% (empty).
 * 2) Pump ON & water ON, but level dropping: alerts at <=50% and <=30%.
 * 3) Tank filling too slowly (<4%/h) while below 50%: asks residents to reduce usage.
 * 4) Pre-outage deficit: power or water cut approaching within 3-4h while tank is low.
 * 5) Sudden consumption spike (>1.4x EMA baseline).
 * Uses GapGPT for context-aware Persian phrasing when configured, with instant local fallback.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class DepletionAlertEngine {

    private static volatile DepletionAlertEngine INSTANCE;
    private final Context appContext;

    // Water cut-off 3-stage state
    private boolean cutActive = false;
    private float cutStartPct = 0f;
    private double cutStartLiters = 0.0;
    private long cutStartMs = 0L;
    private float threshold1Pct = 0f;
    private float threshold2Pct = 0f;
    private int highestStageSent = -1;

    // Rate tracking across telemetry ticks
    private float rateAnchorPct = -1f;
    private long rateAnchorMs = 0L;
    private float netRatePctPerHour = 0f; // + = filling, - = draining

    // Anti-spam flags & cooldowns for non-cutoff situations
    private static final long COOLDOWN_MS = 20L * 60L * 1000L; // 20 minutes
    private boolean sentPumpDrain50 = false;
    private boolean sentPumpDrain30 = false;
    private long lastSlowFillAlertMs = 0L;
    private long lastPreOutageAlertMs = 0L;
    private long lastSpikeAlertMs = 0L;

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

        long now = System.currentTimeMillis();
        int activeHour = smartMgr.getActiveHour();
        boolean isCutNow = smartMgr.isWaterCutAt(activeHour) || !t.intakeWaterOk;
        boolean powerCutNow = smartMgr.isPowerCutAt(activeHour);
        float pct = t.levelPct;
        double liters = t.volumeLiters > 0 ? t.volumeLiters : settings.computeVolumeLiters(t.levelMm);

        lastPct = pct;
        lastLiters = liters;

        // Track net level change rate (%/hour) over >= 30s windows (or faster in Demo Mode)
        if (rateAnchorPct < 0f) {
            rateAnchorPct = pct;
            rateAnchorMs = now;
        } else {
            double dtHrs = (now - rateAnchorMs) / 3600000.0;
            if (dtHrs >= (20.0 / 3600.0) && Math.abs(pct - rateAnchorPct) >= 1.0f) {
                float measuredNet = (float) ((pct - rateAnchorPct) / dtHrs);
                netRatePctPerHour = (netRatePctPerHour == 0f)
                        ? measuredNet
                        : (0.6f * netRatePctPerHour + 0.4f * measuredNet);
                rateAnchorPct = pct;
                rateAnchorMs = now;
            }
        }

        // Reset pump-drain flags once tank recovers above 60%
        if (pct >= 60f) {
            sentPumpDrain50 = false;
            sentPumpDrain30 = false;
        }

        // Estimate drain rate for ETA
        float emaRate = Math.max(1.0f, smartMgr.getConsumptionPctForHour(activeHour));
        if (cutActive && cutStartMs > 0) {
            double elapsedHrs = (now - cutStartMs) / 3600000.0;
            float droppedPct = cutStartPct - pct;
            if (elapsedHrs >= (2.0 / 60.0) && droppedPct >= 1.0f) {
                lastDrainRatePctPerHour = Math.max(1.0f, (float) (droppedPct / elapsedHrs));
            } else {
                lastDrainRatePctPerHour = emaRate;
            }
        } else if (netRatePctPerHour < -0.5f) {
            lastDrainRatePctPerHour = Math.abs(netRatePctPerHour);
        } else {
            lastDrainRatePctPerHour = emaRate;
        }

        // ---- Case A: Water cut-off active (3 equal-volume stages down to 10%) ----
        if (isCutNow && !cutActive) {
            cutActive = true;
            cutStartPct = Math.max(10f, pct);
            cutStartLiters = liters;
            cutStartMs = now;

            float usableSpan = Math.max(0f, cutStartPct - 10f);
            float step = usableSpan / 3.0f;
            threshold1Pct = 10f + (2.0f * step);
            threshold2Pct = 10f + step;
            highestStageSent = 0;

            String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
            String fallback = String.format(Locale.US,
                    "آب ورودی به مخزن ساختمان (۱۰ واحد) قطع شد.\n"
                    + "موجودی فعلی: %.0f%% (حدود %.0f لیتر) | زمان تا اتمام (۱۰%%): %s\n"
                    + "لطفاً در مصرف آب صرفه‌جویی فرمایید.",
                    cutStartPct, cutStartLiters, eta);
            dispatchSmartAlert(smartMgr, "اعلان قطعی آب ورودی",
                    "Water intake stopped. Level=" + (int) pct + "%, Liters=" + Math.round(liters) + ", ETA_to_10pct=" + eta,
                    fallback, false);
            return;
        }

        if (cutActive && isCutNow) {
            if (pct <= 10f && highestStageSent < 3) {
                highestStageSent = 3;
                String fallback = String.format(Locale.US,
                        "موجودی آب مخزن به زیر ۱۰%% (%.0f لیتر) رسید و عملاً خالی است!\n"
                        + "برای جلوگیری از آسیب به پمپ‌های طبقات، مصرف آب را متوقف کنید.", liters);
                dispatchSmartAlert(smartMgr, "اتمام موجودی آب مخزن (زیر ۱۰٪)",
                        "Tank empty <=10%, Liters=" + Math.round(liters) + ". Ask 10 units to stop usage.",
                        fallback, true);
            } else if (pct <= threshold2Pct && highestStageSent < 2) {
                highestStageSent = 2;
                String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
                String fallback = String.format(Locale.US,
                        "دو-سوم آب ذخیره مخزن مصرف شد (مرحله ۲ از ۳).\n"
                        + "موجودی: %.0f%% (%.0f لیتر) | زمان تا ۱۰%%: %s. مصارف غیرضروری را متوقف کنید.",
                        pct, liters, eta);
                dispatchSmartAlert(smartMgr, "هشدار جدی مصرف آب (دو-سوم مصرف شد)",
                        "2/3 of reserve consumed. Level=" + (int) pct + "%, Liters=" + Math.round(liters) + ", ETA=" + eta,
                        fallback, true);
            } else if (pct <= threshold1Pct && highestStageSent < 1) {
                highestStageSent = 1;
                String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
                String fallback = String.format(Locale.US,
                        "یک-سوم آب ذخیره مخزن مصرف شد (مرحله ۱ از ۳).\n"
                        + "موجودی: %.0f%% (%.0f لیتر) | زمان تا ۱۰%%: %s. لطفاً مراعات مصرف را بفرمایید.",
                        pct, liters, eta);
                dispatchSmartAlert(smartMgr, "یادآوری صرفه‌جویی آب (یک-سوم مصرف شد)",
                        "1/3 of reserve consumed. Level=" + (int) pct + "%, Liters=" + Math.round(liters) + ", ETA=" + eta,
                        fallback, false);
            }
            return;
        }

        if (!isCutNow && cutActive) {
            cutActive = false;
            highestStageSent = -1;
            String fallback = String.format(Locale.US,
                    "آب ورودی شبکه مجدداً وصل شد.\nسطح فعلی مخزن: %.0f%% (%.0f لیتر) — پمپ در حال پر کردن مخزن است.",
                    pct, liters);
            dispatchSmartAlert(smartMgr, "وصل مجدد آب ورودی",
                    "Water intake restored. Level=" + (int) pct + "%, filling tank.",
                    fallback, false);
            return;
        }

        // ---- Case B: Pump ON & water ON, but level is DROPPING (excessive building usage) ----
        if (t.pumpState && !isCutNow && !powerCutNow && netRatePctPerHour < -1.0f) {
            String eta = formatEtaToEmpty(pct, Math.abs(netRatePctPerHour));
            if (pct <= 30f && !sentPumpDrain30) {
                sentPumpDrain30 = true;
                String fallback = String.format(Locale.US,
                        "هشدار بحرانی ۳۰%%: با وجود روشن بودن پمپ، مصرف ۱۰ واحد از ورودی بیشتر است!\n"
                        + "موجودی: %.0f%% (%.0f لیتر) | در صورت ادامه مصرف تا %s دیگر مخزن خالی می‌شود.",
                        pct, liters, eta);
                dispatchSmartAlert(smartMgr, "هشدار افت شدید سطح با وجود پمپ روشن (۳۰٪)",
                        "Pump is ON and water is ON, but level dropped to " + (int) pct + "% at "
                        + String.format(Locale.US, "%.1f%%/h", netRatePctPerHour) + ". ETA=" + eta,
                        fallback, true);
            } else if (pct <= 50f && !sentPumpDrain50) {
                sentPumpDrain50 = true;
                String fallback = String.format(Locale.US,
                        "توجه: با وجود روشن بودن پمپ، سطح مخزن به ۵۰%% (%.0f لیتر) کاهش یافت.\n"
                        + "مصرف ساختمان از دبی ورودی بیشتر است؛ لطفاً برای پر شدن مخزن مصرف را کم کنید.",
                        liters);
                dispatchSmartAlert(smartMgr, "کاهش سطح به ۵۰٪ با وجود روشن بودن پمپ",
                        "Pump ON, water ON, yet tank fell to 50% due to high building consumption.",
                        fallback, false);
            }
        }

        // ---- Case C: Tank is low (<50%) and filling VERY SLOWLY ----
        if (t.pumpState && !isCutNow && !powerCutNow && pct < 50f
                && netRatePctPerHour >= 0f && netRatePctPerHour < 4.0f
                && (now - lastSlowFillAlertMs) > COOLDOWN_MS) {
            lastSlowFillAlertMs = now;
            String fallback = String.format(Locale.US,
                    "مخزن در حال پر شدن است (%.0f%% / %.0f لیتر) اما سرعت بالا آمدن آب بسیار کند است (%.1f%%/ساعت).\n"
                    + "لطفاً تا رسیدن مخزن به بالای ۵۰%% مصرف را به حداقل برسانید.",
                    pct, liters, netRatePctPerHour);
            dispatchSmartAlert(smartMgr, "پر شدن کند مخزن — نیاز به کاهش مصرف",
                    "Tank filling slowly (" + String.format(Locale.US, "%.1f%%/h", netRatePctPerHour)
                    + ") while at " + (int) pct + "%. Ask residents to reduce usage until >=50%.",
                    fallback, false);
        }

        // ---- Case D: Upcoming power or water outage within 4h while tank is under-filled ----
        int hrsToOutage = smartMgr.getHoursUntilNextOutage(activeHour);
        int targetNow = smartMgr.getTargetPctForHour(activeHour);
        if (!isCutNow && !powerCutNow && hrsToOutage <= 4 && pct < (targetNow - 18)
                && (now - lastPreOutageAlertMs) > COOLDOWN_MS) {
            lastPreOutageAlertMs = now;
            String outageType = smartMgr.getNextOutageTypeFa(activeHour);
            String fallback = String.format(Locale.US,
                    "کمبود ذخیره پیش از %s (حدود %d ساعت دیگر)!\n"
                    + "موجودی فعلی %.0f%% است و تا هدف %d%% فاصله دارد. لطفاً برای پر شدن کامل مخزن قبل از قطعی، مصرف را کم کنید.",
                    outageType, hrsToOutage, pct, targetNow);
            dispatchSmartAlert(smartMgr, "هشدار کمبود ذخیره قبل از " + outageType,
                    outageType + " in " + hrsToOutage + "h, level is " + (int) pct + "% vs target " + targetNow + "%.",
                    fallback, true);
        }

        // ---- Case E: Sudden consumption spike detected by EMA ----
        if (smartMgr.isSpikeBoostActive() && (now - lastSpikeAlertMs) > COOLDOWN_MS) {
            lastSpikeAlertMs = now;
            String fallback = "جهش غیرعادی مصرف آب در ساختمان شناسایی شد (" + smartMgr.getLastSpikeInfo()
                    + "). لطفاً برای حفظ ذخیره مخزن در مصرف دقت فرمایید.";
            dispatchSmartAlert(smartMgr, "جهش مصرف غیرعادی در ساختمان",
                    "Sudden consumption spike detected: " + smartMgr.getLastSpikeInfo(),
                    fallback, false);
        }
    }

    private void dispatchSmartAlert(SmartScheduleManager smartMgr, String title,
                                    String contextEn, String fallbackBody, boolean critical) {
        TelegramNotificationManager notifier = TelegramNotificationManager.getInstance(appContext);
        smartMgr.generateDynamicAlertTextAsync(contextEn, fallbackBody, textFa -> {
            notifier.sendAlert(title, textFa, null);
            AlarmHistory.getInstance().addCustomAlert(title, textFa, critical);
        });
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
        String rateStr = String.format(Locale.US, "%.1f%%/h", netRatePctPerHour);
        if (!cutActive) {
            return "وضعیت قطعی/تخلیه: آب ورودی وصل است (نرخ تغییر خالص: " + rateStr + ")";
        }
        String stageName;
        if (highestStageSent >= 3) stageName = "مرحله ۳/۳: اتمام موجودی (<=۱۰٪)";
        else if (highestStageSent == 2) stageName = "مرحله ۲/۳: دو-سوم مصرف شده";
        else if (highestStageSent == 1) stageName = "مرحله ۱/۳: یک-سوم مصرف شده";
        else stageName = "شروع قطعی (در انتظار مرحله ۱)";

        return String.format(Locale.US,
                "%s | شروع: %.0f%% ← مرحله۱: %.0f%% ← مرحله۲: %.0f%% ← اتمام: 10%%\n"
                + "تخمین تا اتمام (۱۰%%): %s (موجودی: %.0f لیتر | نرخ: %s)",
                stageName, cutStartPct, threshold1Pct, threshold2Pct,
                formatEtaToEmpty(lastPct, lastDrainRatePctPerHour), lastLiters, rateStr);
    }
}
