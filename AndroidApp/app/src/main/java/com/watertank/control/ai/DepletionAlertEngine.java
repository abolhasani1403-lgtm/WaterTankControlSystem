package com.watertank.control.ai;

import android.content.Context;

import com.watertank.control.model.AppSettings;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmHistory;
import com.watertank.control.util.Constants;

import java.util.Locale;

/**
 * Clean, Low-Noise Two-Tier Alert Engine for a 10-unit residential building:
 * - Manager-Only (Phone Notification + AlarmHistory):
 *     Full-tank pump stop, slow fill while rising, high/overflow threshold, water restored.
 * - Residents Telegram Group + Manager (High-signal, zero-jargon, no liter volumes):
 *     1) Pump OFF (non-full) or Water Intake Cut-Off -> 1 clear notice.
 *     2) Dropping while > 50% -> 1 polite saving reminder (no level/percentage mentioned).
 *     3) Dropping <= 50%, <= 30%, <= 10% -> 1 simple message per milestone with ~ETA remaining (no liters, no jargon).
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class DepletionAlertEngine {

    private static volatile DepletionAlertEngine INSTANCE;
    private final Context appContext;

    // Water cut-off 3-stage state
    private boolean cutActive = false;
    private float cutStartPct = 0f;
    private long cutStartMs = 0L;
    private float threshold1Pct = 0f;
    private float threshold2Pct = 0f;
    private int highestStageSent = -1;

    // Pump state tracking
    private boolean pumpStateInitialized = false;
    private boolean lastPumpState = false;

    // Rate tracking across telemetry ticks
    private float rateAnchorPct = -1f;
    private long rateAnchorMs = 0L;
    private float netRatePctPerHour = 0f; // + = filling, - = draining
    private boolean rateMeasured = false;

    // Anti-spam flags & long cooldowns to prevent alert fatigue
    private static final long REMINDER_COOLDOWN_MS = 45L * 60L * 1000L; // 45 minutes
    private static final long MANAGER_COOLDOWN_MS = 30L * 60L * 1000L;  // 30 minutes
    private boolean sentAbove50SmartHint = false;
    private long lastAbove50HintMs = 0L;
    private boolean sentLevel50 = false;
    private boolean sentLevel30 = false;
    private boolean sentLevel10 = false;

    private boolean sentUsHigh = false;
    private long lastSlowFillAlertMs = 0L;
    private long lastPreOutageAlertMs = 0L;

    private float lastPct = 100f;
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

    public synchronized void resetSession() {
        cutActive = false;
        cutStartPct = 0f;
        cutStartMs = 0L;
        threshold1Pct = 0f;
        threshold2Pct = 0f;
        highestStageSent = -1;

        pumpStateInitialized = false;
        lastPumpState = false;

        rateAnchorPct = -1f;
        rateAnchorMs = 0L;
        netRatePctPerHour = 0f;
        rateMeasured = false;

        sentAbove50SmartHint = false;
        lastAbove50HintMs = 0L;
        sentLevel50 = false;
        sentLevel30 = false;
        sentLevel10 = false;

        sentUsHigh = false;
        lastSlowFillAlertMs = 0L;
        lastPreOutageAlertMs = 0L;
    }

    public synchronized void onTelemetry(Telemetry t, AppSettings settings, SmartScheduleManager smartMgr) {
        if (t == null || t.levelPct == 255) return;

        long now = System.currentTimeMillis();
        int activeHour = smartMgr.getActiveHour();
        boolean isCutNow = smartMgr.isWaterCutAt(activeHour) || !t.intakeWaterOk;
        boolean powerCutNow = smartMgr.isPowerCutAt(activeHour);
        float pct = t.levelPct;
        lastPct = pct;

        // ---- 1) Detect pump OFF transition ----
        if (!pumpStateInitialized) {
            pumpStateInitialized = true;
            lastPumpState = t.pumpState;
        } else if (lastPumpState != t.pumpState) {
            boolean turnedOff = lastPumpState && !t.pumpState;
            lastPumpState = t.pumpState;

            rateAnchorPct = pct;
            rateAnchorMs = now;
            netRatePctPerHour = 0f;
            rateMeasured = false;

            if (turnedOff) {
                String reason = detectPumpOffReason(t, settings, isCutNow, powerCutNow, pct);
                boolean isFullStop = (pct >= settings.highLevelPct || t.floatHigh)
                        && (t.alarms & (Constants.ALARM_EMERGENCY | Constants.ALARM_DRY_RUN
                        | Constants.ALARM_PUMP_FAULT | Constants.ALARM_OVERCURRENT
                        | Constants.ALARM_FLOW_TIMEOUT)) == 0
                        && !powerCutNow && !isCutNow;

                if (isFullStop) {
                    dispatchSmartAlert(smartMgr, "مدیریت: خاموشی پمپ (مخزن پر شد)",
                            "Manager-only notice: pump stopped because tank is full. Keep it 1 short Persian sentence.",
                            "پمپ مخزن پس از پر شدن کامل خاموش شد.", false, false);
                } else {
                    String fallback = "توجه: پمپ آب ساختمان خاموش شد (" + reason + ").\nلطفاً تا وصل مجدد در مصرف آب صرفه‌جویی کنید.";
                    dispatchSmartAlert(smartMgr, "خاموش شدن پمپ آب",
                            "Pump turned OFF (" + reason + "). Write 1-2 simple Persian sentences asking residents to save water. Do NOT mention percentage, liters, or technical threshold names.",
                            fallback, true, true);
                }
            }
        }

        // ---- 2) Track net level change rate (%/hour) over >= 5s windows with >= 1% change ----
        if (rateAnchorPct < 0f) {
            rateAnchorPct = pct;
            rateAnchorMs = now;
        } else {
            long dtMs = now - rateAnchorMs;
            if (dtMs >= 5_000L && Math.abs(pct - rateAnchorPct) >= 1.0f) {
                double dtHrs = dtMs / 3600000.0;
                float measuredNet = (float) ((pct - rateAnchorPct) / dtHrs);
                netRatePctPerHour = !rateMeasured
                        ? measuredNet
                        : (0.6f * netRatePctPerHour + 0.4f * measuredNet);
                rateMeasured = true;
                rateAnchorPct = pct;
                rateAnchorMs = now;
            }
        }

        boolean isDropping = rateMeasured && netRatePctPerHour < -0.5f;

        // Reset hysteresis flags when tank recovers
        if (pct >= 58f) sentLevel50 = false;
        if (pct >= 38f) sentLevel30 = false;
        if (pct >= 18f) sentLevel10 = false;
        if (pct <= settings.usAlarmHighPct - 5) sentUsHigh = false;
        if (rateMeasured && netRatePctPerHour >= 0.5f) {
            sentAbove50SmartHint = false;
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
        } else if (isDropping) {
            lastDrainRatePctPerHour = Math.abs(netRatePctPerHour);
        } else {
            lastDrainRatePctPerHour = emaRate;
        }

        // Manager-only overflow notice
        if (settings.usAlarmEnabled && pct >= settings.usAlarmHighPct && !sentUsHigh) {
            sentUsHigh = true;
            dispatchSmartAlert(smartMgr, "مدیریت: رسیدن به حد بالای مخزن",
                    "Manager-only notice: tank reached high level (" + (int) pct + "%). 1 short Persian sentence.",
                    String.format(Locale.US, "سطح مخزن به %.0f%% رسید (حد بالا).", pct),
                    false, true);
        }

        // ---- 3) Case A: Water cut-off active ----
        if (isCutNow && !cutActive) {
            cutActive = true;
            cutStartPct = Math.max(10f, pct);
            cutStartMs = now;

            float usableSpan = Math.max(0f, cutStartPct - 10f);
            float step = usableSpan / 3.0f;
            threshold1Pct = 10f + (2.0f * step);
            threshold2Pct = 10f + step;
            highestStageSent = 0;

            if (pct > 50f) {
                dispatchSmartAlert(smartMgr, "اعلان قطعی آب ورودی",
                        "Water intake stopped while tank is >50%. Write 1-2 simple Persian sentences asking residents to conserve water. Do NOT mention tank percentage, liters, or technical terms.",
                        "آب ورودی ساختمان قطع شده است؛ لطفاً در مصرف آب صرفه‌جویی فرمایید.",
                        true, false);
            } else {
                String eta = formatApproxEta(pct, lastDrainRatePctPerHour);
                String fallback = String.format(Locale.US,
                        "آب ورودی ساختمان قطع شده و ذخیره مخزن زیر %d درصد است (حدود %s دیگر دوام می‌آورد).\nلطفاً در مصرف آب صرفه‌جویی کنید.",
                        pct <= 30f ? 30 : 50, eta);
                dispatchSmartAlert(smartMgr, "اعلان قطعی آب ورودی",
                        "Water intake stopped, tank at " + (int) pct + "%, approx " + eta + " remaining. Write 1-2 simple Persian sentences without mentioning liters or technical terms.",
                        fallback, true, true);
            }
            return;
        }

        if (cutActive && isCutNow) {
            if (pct > 50f) {
                if (pct <= threshold1Pct && highestStageSent < 1) {
                    highestStageSent = 1;
                    dispatchSmartAlert(smartMgr, "یادآوری صرفه‌جویی آب",
                            "Water cut ongoing, tank dropping but >50%. Write 1-2 simple Persian sentences asking residents to conserve water. Do NOT mention percentage or liters.",
                            "آب ورودی همچنان قطع است و ذخیره مخزن رو به کاهش است؛ لطفاً در مصرف صرفه‌جویی کنید.",
                            true, false);
                }
                return;
            }

            // <= 50%: simple milestone messages with approx ETA (no liters, no stage jargon)
            if (pct <= 10f && highestStageSent < 3) {
                highestStageSent = 3;
                dispatchSmartAlert(smartMgr, "اتمام آب مخزن (زیر ۱۰٪)",
                        "Tank empty <=10%. Write 1-2 urgent simple Persian sentences asking residents to stop water usage. No liters.",
                        "آب مخزن به زیر ۱۰ درصد رسیده و رو به اتمام است! برای جلوگیری از آسیب به پمپ‌ها، مصرف آب را متوقف کنید.",
                        true, true);
            } else if (pct <= Math.min(30f, threshold2Pct) && highestStageSent < 2) {
                highestStageSent = 2;
                String eta = formatApproxEta(pct, lastDrainRatePctPerHour);
                String fallback = "هشدار: ذخیره آب مخزن به زیر ۳۰ درصد رسیده و با مصرف فعلی حدود " + eta + " دیگر باقی مانده است.\nلطفاً مصارف غیرضروری را متوقف کنید.";
                dispatchSmartAlert(smartMgr, "هشدار کاهش آب به زیر ۳۰٪",
                        "Tank below 30%, approx " + eta + " left. Write 1-2 simple Persian sentences. No liters, no jargon.",
                        fallback, true, true);
            } else if (pct <= 50f && highestStageSent < 1) {
                highestStageSent = 1;
                String eta = formatApproxEta(pct, lastDrainRatePctPerHour);
                String fallback = "توجه: ذخیره آب مخزن به زیر ۵۰ درصد رسیده و با مصرف فعلی حدود " + eta + " دیگر دوام می‌آورد.\nلطفاً در مصرف آب صرفه‌جویی کنید.";
                dispatchSmartAlert(smartMgr, "کاهش آب مخزن به زیر ۵۰٪",
                        "Tank below 50%, approx " + eta + " left. Write 1-2 simple Persian sentences. No liters, no jargon.",
                        fallback, true, false);
            }
            return;
        }

        if (!isCutNow && cutActive) {
            cutActive = false;
            highestStageSent = -1;
            dispatchSmartAlert(smartMgr, "مدیریت: وصل مجدد آب ورودی",
                    "Manager-only notice: intake water restored. 1 short Persian sentence.",
                    String.format(Locale.US, "آب ورودی شبکه مجدداً وصل شد (سطح مخزن: %.0f%%).", pct),
                    false, false);
            return;
        }

        // ---- 4) Case B: Level is DROPPING (pump OFF or usage > inflow) ----
        if (isDropping) {
            if (pct > 50f) {
                // Above 50% & dropping -> 1 polite reminder without percentage or liters
                if (!sentAbove50SmartHint && (now - lastAbove50HintMs) > REMINDER_COOLDOWN_MS) {
                    sentAbove50SmartHint = true;
                    lastAbove50HintMs = now;
                    dispatchSmartAlert(smartMgr, "توصیه صرفه‌جویی آب",
                            "Tank is dropping while >50%. Write 1-2 polite, simple Persian sentences asking residents to conserve water. Do NOT mention percentage, liters, or technical terms.",
                            "ذخیره آب ساختمان رو به کاهش است؛ لطفاً با توجه به ساعات مصرف، در مصرف آب صرفه‌جویی فرمایید.",
                            true, false);
                }
            } else {
                // <= 50% & dropping -> Clean 50% / 30% / 10% milestones ONLY (no extra duplicate messages)
                String eta = formatApproxEta(pct, Math.abs(netRatePctPerHour));

                if (pct <= 10f && !sentLevel10) {
                    sentLevel10 = true;
                    dispatchSmartAlert(smartMgr, "هشدار فوری: زیر ۱۰٪",
                            "Tank <=10%. Write 1-2 urgent simple Persian sentences asking residents to stop usage immediately. No liters.",
                            "هشدار فوری: آب مخزن به زیر ۱۰ درصد رسیده و رو به اتمام است! مصرف آب را فوراً متوقف کنید.",
                            true, true);
                } else if (pct <= 30f && !sentLevel30) {
                    sentLevel30 = true;
                    String fallback = "هشدار: ذخیره آب مخزن به زیر ۳۰ درصد رسیده و با مصرف فعلی حدود " + eta + " دیگر دوام می‌آورد.\nلطفاً مصارف غیرضروری را متوقف کنید.";
                    dispatchSmartAlert(smartMgr, "هشدار: زیر ۳۰ درصد",
                            "Tank <=30%, approx " + eta + " remaining. Write 1-2 simple Persian sentences. No liters, no jargon.",
                            fallback, true, true);
                } else if (pct <= 50f && !sentLevel50) {
                    sentLevel50 = true;
                    String fallback = "توجه: ذخیره آب مخزن به زیر ۵۰ درصد رسیده و با مصرف فعلی حدود " + eta + " دیگر دوام می‌آورد.\nلطفاً در مصرف آب صرفه‌جویی کنید.";
                    dispatchSmartAlert(smartMgr, "کاهش آب به زیر ۵۰ درصد",
                            "Tank <=50%, approx " + eta + " remaining. Write 1-2 simple Persian sentences. No liters, no jargon.",
                            fallback, true, false);
                }
            }
        }

        // ---- 5) Case C: Tank rising slowly (<4%/h) while <50% -> Manager-Only ----
        if (t.pumpState && !isCutNow && !powerCutNow && pct < 50f
                && rateMeasured && netRatePctPerHour > 0.05f && netRatePctPerHour < 4.0f
                && (now - lastSlowFillAlertMs) > MANAGER_COOLDOWN_MS) {
            lastSlowFillAlertMs = now;
            dispatchSmartAlert(smartMgr, "مدیریت: پر شدن کند مخزن",
                    "Manager-only notice: tank filling slowly while below 50%. 1 short Persian sentence.",
                    String.format(Locale.US, "مخزن در حال پر شدن است (%.0f%%) اما سرعت بالا آمدن آب کم است (%.1f%%/ساعت).", pct, netRatePctPerHour),
                    false, false);
        }

        // ---- 6) Case D: Upcoming outage within 4h while <=50% & not recovering fast ----
        int hrsToOutage = smartMgr.getHoursUntilNextOutage(activeHour);
        int targetNow = smartMgr.getTargetPctForHour(activeHour);
        boolean notRecoveringFast = !t.pumpState || (rateMeasured && netRatePctPerHour <= 1.0f);
        if (!isCutNow && !powerCutNow && hrsToOutage <= 4 && pct <= 50f && pct < (targetNow - 18)
                && notRecoveringFast && (now - lastPreOutageAlertMs) > REMINDER_COOLDOWN_MS) {
            lastPreOutageAlertMs = now;
            String outageType = smartMgr.getNextOutageTypeFa(activeHour);
            String fallback = String.format(Locale.US,
                    "تا حدود %d ساعت دیگر %s داریم و مخزن زیر ۵۰ درصد است؛ لطفاً برای پر شدن ذخیره، در مصرف صرفه‌جویی کنید.",
                    hrsToOutage, outageType);
            dispatchSmartAlert(smartMgr, "یادآوری پیش از " + outageType,
                    outageType + " in " + hrsToOutage + "h while tank <=50%. Write 1-2 simple Persian sentences. No liters, no jargon.",
                    fallback, true, true);
        }
    }

    private String detectPumpOffReason(Telemetry t, AppSettings settings,
                                       boolean isCutNow, boolean powerCutNow, float pct) {
        if ((t.alarms & Constants.ALARM_EMERGENCY) != 0) return "خاموشی اضطراری";
        if ((t.alarms & Constants.ALARM_DRY_RUN) != 0) return "کارکرد خشک پمپ";
        if ((t.alarms & Constants.ALARM_OVERCURRENT) != 0) return "اضافه‌جریان پمپ";
        if ((t.alarms & Constants.ALARM_FLOW_TIMEOUT) != 0) return "نبود جریان آب";
        if ((t.alarms & Constants.ALARM_PUMP_FAULT) != 0) return "خطای پمپ";
        if (powerCutNow) return "قطعی برق";
        if (isCutNow) return "قطعی آب ورودی";
        if (pct >= settings.highLevelPct || t.floatHigh) return "پر شدن مخزن";
        return "توقف دستی";
    }

    private void dispatchSmartAlert(SmartScheduleManager smartMgr, String title,
                                    String contextEn, String fallbackBody,
                                    boolean sendToGroup, boolean critical) {
        TelegramNotificationManager notifier = TelegramNotificationManager.getInstance(appContext);
        smartMgr.generateDynamicAlertTextAsync(contextEn, fallbackBody, textFa -> {
            notifier.sendAlert(title, textFa, sendToGroup, null);
            AlarmHistory.getInstance().addCustomAlert(title, textFa, critical);
        });
    }

    /**
     * Human-friendly approximate time remaining (e.g. "۳ ساعت", "۱ ساعت و ۳۰ دقیقه", "۴۵ دقیقه").
     */
    public static String formatApproxEta(float currentPct, float drainPctPerHour) {
        if (currentPct <= 10f) return "چند دقیقه";
        float rate = Math.max(0.5f, drainPctPerHour);
        float hoursLeft = (currentPct - 10f) / rate;
        int totalMins = Math.max(5, Math.round(hoursLeft * 60f));
        if (totalMins >= 90) {
            int hrs = Math.round(totalMins / 60f);
            return hrs + " ساعت";
        }
        if (totalMins >= 60) {
            int mins = ((totalMins - 60 + 7) / 15) * 15;
            return mins == 0 ? "۱ ساعت" : ("۱ ساعت و " + mins + " دقیقه");
        }
        int roundedMins = Math.max(5, ((totalMins + 2) / 5) * 5);
        return roundedMins + " دقیقه";
    }

    public synchronized String getStatusSummaryFa() {
        String rateStr = rateMeasured
                ? String.format(Locale.US, "%.1f%%/h", netRatePctPerHour)
                : "در حال اندازه‌گیری...";
        if (!cutActive) {
            return "وضعیت: آب ورودی وصل است (نرخ تغییر: " + rateStr + ")";
        }
        return String.format(Locale.US,
                "آب ورودی قطع است | زمان تخمینی تا ۱۰٪: حدود %s (نرخ: %s)",
                formatApproxEta(lastPct, lastDrainRatePctPerHour), rateStr);
    }
}
