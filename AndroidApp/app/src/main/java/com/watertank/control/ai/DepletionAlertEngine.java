package com.watertank.control.ai;

import android.content.Context;

import com.watertank.control.model.AppSettings;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmHistory;
import com.watertank.control.util.Constants;
import com.watertank.control.util.PersianCalendarHelper;

import java.util.Locale;

/**
 * Intelligent Multi-Hour Alert Engine for a 10-unit residential building:
 * 1) Normal pump ON/OFF cycling sends NO alerts.
 * 2) Abnormal pump OFF (Dry-run / intake cut OR Manual OFF) sends immediate alert with reason + multi-hour ETA.
 * 3) Dropping > 50%: 1 polite saving reminder without revealing tank level.
 * 4) Dropping <= 50% (pump OFF / general): clean 50% / 30% / 10% alerts with multi-hour EMA ETA (no liters, no jargon).
 * 5) Pump ON, level < 30%, and STILL dropping: distinct message noting pump is running yet consumption exceeds inflow.
 * 6) Approaching water/power outage within 4h: raises warning threshold to 50% with outage-specific conservation message.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class DepletionAlertEngine {

    private static volatile DepletionAlertEngine INSTANCE;
    private final Context appContext;

    // Water cut-off state
    private boolean cutActive = false;
    private float cutStartPct = 0f;
    private long cutStartMs = 0L;
    private float threshold1Pct = 0f;
    private float threshold2Pct = 0f;
    private int highestStageSent = -1;

    // Pump state tracking
    private boolean pumpStateInitialized = false;
    private boolean lastPumpState = false;
    private boolean manualStopFlag = false;

    // Rate tracking across telemetry ticks
    private float rateAnchorPct = -1f;
    private long rateAnchorMs = 0L;
    private float netRatePctPerHour = 0f; // + = filling, - = draining
    private boolean rateMeasured = false;

    // Anti-spam flags & cooldowns (evaluated in sim/real clock)
    private static final long REMINDER_COOLDOWN_MS = 45L * 60L * 1000L;
    private static final long MANAGER_COOLDOWN_MS = 30L * 60L * 1000L;
    private boolean sentAbnormalPumpOff = false;
    private boolean sentAbove50SmartHint = false;
    private long lastAbove50HintMs = 0L;
    private boolean sentLevel50 = false;
    private boolean sentLevel30 = false;
    private boolean sentLevel10 = false;
    private boolean sentPumpOnDrop30 = false;
    private long lastPreOutageAlertMs = 0L;

    private boolean sentUsHigh = false;
    private long lastSlowFillAlertMs = 0L;
    private long lastOverflowAlertMs = 0L;

    private float lastPct = 100f;
    private float lastDrainRatePctPerHour = 8f;
    private long lastEmaSampleMs = 0L;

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

    public synchronized void markManualPumpOff(boolean manual) {
        this.manualStopFlag = manual;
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
        manualStopFlag = false;

        rateAnchorPct = -1f;
        rateAnchorMs = 0L;
        netRatePctPerHour = 0f;
        rateMeasured = false;

        sentAbnormalPumpOff = false;
        sentAbove50SmartHint = false;
        lastAbove50HintMs = 0L;
        sentLevel50 = false;
        sentLevel30 = false;
        sentLevel10 = false;
        sentPumpOnDrop30 = false;
        lastPreOutageAlertMs = 0L;

        sentUsHigh = false;
        lastSlowFillAlertMs = 0L;
        lastOverflowAlertMs = 0L;
    }

    public synchronized void resetDailyAlertsForNewCycle() {
        sentAbnormalPumpOff = false;
        sentAbove50SmartHint = false;
        lastAbove50HintMs = 0L;
        sentLevel50 = false;
        sentLevel30 = false;
        sentLevel10 = false;
        sentPumpOnDrop30 = false;
        lastPreOutageAlertMs = 0L;
        sentUsHigh = false;
        lastSlowFillAlertMs = 0L;
        lastOverflowAlertMs = 0L;
        highestStageSent = -1;
        cutActive = false;
    }

    public void onTelemetry(Telemetry t, AppSettings settings, SmartScheduleManager smartMgr) {
        onTelemetry(t, settings, smartMgr, System.currentTimeMillis());
    }

    public synchronized void onTelemetry(Telemetry t, AppSettings settings, SmartScheduleManager smartMgr, long nowMs) {
        if (t == null || t.levelPct == 255) return;
        this.lastAlertClockMs = nowMs;

        int activeHour = smartMgr.getActiveHour();
        boolean isCutNow = smartMgr.isWaterCutAt(activeHour) || !t.intakeWaterOk;
        boolean powerCutNow = smartMgr.isPowerCutAt(activeHour);
        float pct = t.levelPct;
        lastPct = pct;

        // ---- 0) Emergency 100%+ Overflow Guard: repeat every 30s if pump stays ON ----
        if (pct >= 100f && t.pumpState) {
            if (lastOverflowAlertMs == 0L || (nowMs - lastOverflowAlertMs) >= 30_000L) {
                lastOverflowAlertMs = nowMs;
                String overflowMsg = String.format(Locale.US,
                        "هشدار اضطراری: سطح آب مخزن %.0f%% (۱۰۰٪ یا بیشتر) است اما پمپ هنوز روشن است! لطفاً فوراً پمپ را خاموش کنید.", pct);
                dispatchSmartAlert(smartMgr, "هشدار اضطراری: سرریز مخزن (۱۰۰٪+)",
                        "Emergency: tank level is >=100% and pump is still ON. Ask user immediately in Persian to turn OFF the pump.",
                        overflowMsg, false, true);
            }
        } else {
            lastOverflowAlertMs = 0L;
        }

        // ---- 1) Pump OFF transition: ignore normal cycling; alert ONLY on dry-run/intake-cut or manual stop ----
        if (!pumpStateInitialized) {
            pumpStateInitialized = true;
            lastPumpState = t.pumpState;
        } else if (lastPumpState != t.pumpState) {
            boolean turnedOff = lastPumpState && !t.pumpState;
            lastPumpState = t.pumpState;

            rateAnchorPct = pct;
            rateAnchorMs = nowMs;
            netRatePctPerHour = 0f;
            rateMeasured = false;

            if (t.pumpState) {
                sentAbnormalPumpOff = false;
                manualStopFlag = false;
            } else if (turnedOff) {
                boolean isDryRun = (t.alarms & (Constants.ALARM_DRY_RUN | Constants.ALARM_FLOW_TIMEOUT)) != 0 || !t.intakeWaterOk;
                boolean isEmergency = (t.alarms & Constants.ALARM_EMERGENCY) != 0;
                boolean isManual = manualStopFlag || isEmergency;

                if ((isDryRun || isManual) && !sentAbnormalPumpOff) {
                    sentAbnormalPumpOff = true;
                    String reason = isDryRun
                            ? "خشک کار کردن پمپ به دلیل قطع آب ورودی"
                            : (isEmergency ? "خاموشی اضطراری دستی" : "خاموش شدن دستی پمپ");
                    String eta = formatMultiHourEta(pct, activeHour, 0f, smartMgr);
                    String fallback = "پمپ آب ساختمان به علت " + reason + " خاموش شد.\n"
                            + "با توجه به الگوی مصرف ساعات پیشِ رو، ذخیره آب مخزن حدود " + eta + " دیگر دوام می‌آورد. لطفاً در مصرف آب صرفه‌جویی فرمایید.";
                    dispatchSmartAlert(smartMgr, "خاموش شدن پمپ آب",
                            "Pump turned OFF due to: " + reason + ". Estimated remaining time across upcoming hours: " + eta
                            + ". Write 2 simple Persian sentences stating the reason and remaining time. No liters or jargon.",
                            fallback, true, true);
                }
            }
        }

        // ---- 2) Track net level change rate (%/hour) ----
        if (rateAnchorPct < 0f) {
            rateAnchorPct = pct;
            rateAnchorMs = nowMs;
        } else {
            long dtMs = nowMs - rateAnchorMs;
            if (dtMs >= 10_000L && Math.abs(pct - rateAnchorPct) >= 0.8f) {
                double dtHrs = dtMs / 3600000.0;
                float measuredNet = (float) ((pct - rateAnchorPct) / dtHrs);
                netRatePctPerHour = !rateMeasured
                        ? measuredNet
                        : (0.6f * netRatePctPerHour + 0.4f * measuredNet);
                rateMeasured = true;
                rateAnchorPct = pct;
                rateAnchorMs = nowMs;
            }
        }

        boolean isDropping = rateMeasured && netRatePctPerHour < -0.5f;

        // Reset hysteresis flags when tank recovers
        if (pct >= 58f) sentLevel50 = false;
        if (pct >= 38f) {
            sentLevel30 = false;
            sentPumpOnDrop30 = false;
        }
        if (pct >= 18f) sentLevel10 = false;
        if (pct <= settings.usAlarmHighPct - 5) sentUsHigh = false;
        if (rateMeasured && netRatePctPerHour >= 0.5f) {
            sentAbove50SmartHint = false;
        }

        // Estimate instantaneous drain rate for multi-hour blending
        float emaRate = Math.max(1.0f, smartMgr.getConsumptionPctForHour(activeHour));
        float instDrain = 0f;
        if (cutActive && cutStartMs > 0) {
            double elapsedHrs = (nowMs - cutStartMs) / 3600000.0;
            float droppedPct = cutStartPct - pct;
            if (elapsedHrs >= (2.0 / 60.0) && droppedPct >= 1.0f) {
                instDrain = Math.max(1.0f, (float) (droppedPct / elapsedHrs));
            }
        } else if (isDropping) {
            instDrain = Math.abs(netRatePctPerHour);
        }
        lastDrainRatePctPerHour = instDrain > 0f ? instDrain : emaRate;

        // Real-world 7x24 EMA learning: record consumption every 15 min when pump is OFF and tank is draining
        if (!t.pumpState && isDropping && (nowMs - lastEmaSampleMs) >= 15L * 60L * 1000L) {
            lastEmaSampleMs = nowMs;
            int dow = smartMgr.getTodayPersianDow();
            smartMgr.recordConsumptionSample(dow, activeHour, Math.abs(netRatePctPerHour), pct, t.intakeWaterOk);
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
            cutStartMs = nowMs;

            float usableSpan = Math.max(0f, cutStartPct - 10f);
            float step = usableSpan / 3.0f;
            threshold1Pct = 10f + (2.0f * step);
            threshold2Pct = 10f + step;
            highestStageSent = 0;

            if (!sentAbnormalPumpOff) {
                String eta = formatMultiHourEta(pct, activeHour, instDrain, smartMgr);
                if (pct > 50f) {
                    dispatchSmartAlert(smartMgr, "اعلان قطعی آب ورودی",
                            "Water intake stopped while tank >50%. Estimated remaining time: " + eta
                            + ". Write 1-2 simple Persian sentences asking residents to conserve water without mentioning percentage or liters.",
                            "آب ورودی ساختمان قطع شده است؛ با توجه به الگوی مصرف ساعات پیشِ رو حدود " + eta + " ذخیره داریم. لطفاً در مصرف آب صرفه‌جویی فرمایید.",
                            true, false);
                } else {
                    String fallback = String.format(Locale.US,
                            "آب ورودی ساختمان قطع شده و ذخیره مخزن زیر %d درصد است (حدود %s دیگر دوام می‌آورد).\nلطفاً در مصرف آب صرفه‌جویی کنید.",
                            pct <= 30f ? 30 : 50, eta);
                    dispatchSmartAlert(smartMgr, "اعلان قطعی آب ورودی",
                            "Water intake stopped, tank <=50%, approx " + eta + " remaining. Write 1-2 simple Persian sentences. No liters or jargon.",
                            fallback, true, true);
                }
            }
            return;
        }

        if (cutActive && isCutNow) {
            String eta = formatMultiHourEta(pct, activeHour, instDrain, smartMgr);
            if (pct > 50f) {
                return;
            }

            if (pct <= 10f && highestStageSent < 3) {
                highestStageSent = 3;
                dispatchSmartAlert(smartMgr, "اتمام آب مخزن (زیر ۱۰٪)",
                        "Tank empty <=10%. Write 1-2 urgent simple Persian sentences asking residents to stop water usage. No liters.",
                        "آب مخزن به زیر ۱۰ درصد رسیده و رو به اتمام است! برای جلوگیری از آسیب به پمپ‌ها، مصرف آب را متوقف کنید.",
                        true, true);
            } else if (pct <= Math.min(30f, threshold2Pct) && highestStageSent < 2) {
                highestStageSent = 2;
                String fallback = "هشدار: ذخیره آب مخزن به زیر ۳۰ درصد رسیده و با توجه به مصرف ساعات پیشِ رو حدود " + eta + " دیگر باقی مانده است.\nلطفاً مصارف غیرضروری را متوقف کنید.";
                dispatchSmartAlert(smartMgr, "هشدار کاهش آب به زیر ۳۰٪",
                        "Tank below 30%, approx " + eta + " left. Write 1-2 simple Persian sentences. No liters, no jargon.",
                        fallback, true, true);
            } else if (pct <= 50f && highestStageSent < 1) {
                highestStageSent = 1;
                String fallback = "توجه: ذخیره آب مخزن به زیر ۵۰ درصد رسیده و با توجه به مصرف ساعات پیشِ رو حدود " + eta + " دیگر دوام می‌آورد.\nلطفاً در مصرف آب صرفه‌جویی کنید.";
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

        // ---- 4) Case B: Approaching outage (water/power) within 4h -> Raise threshold to 50% ----
        int hrsToOutage = smartMgr.getHoursUntilNextOutage(activeHour);
        String outageDetail = smartMgr.getNextOutageDetailWithinHoursFa(activeHour, 4);
        if (!isCutNow && !powerCutNow && hrsToOutage <= 4 && !outageDetail.isEmpty()
                && pct <= 50f && (nowMs - lastPreOutageAlertMs) > REMINDER_COOLDOWN_MS) {
            lastPreOutageAlertMs = nowMs;
            String fallback = "توجه: به ساعات قطع احتمالی " + outageDetail + " نزدیک می‌شویم و با توجه به پایین بودن سطح آب مخزن، جهت سریع‌تر پر شدن آن لطفاً در مصرف آب دقت بیشتری بفرمایید.";
            dispatchSmartAlert(smartMgr, "هشدار پیش از قطعی احتمالی " + outageDetail,
                    "Approaching possible " + outageDetail + " outage in ~" + hrsToOutage + "h while tank is <=50%. "
                    + "Write 1-2 polite Persian sentences saying we are nearing possible outage hours and tank level is low so please save water to let it fill faster. No liters or jargon.",
                    fallback, true, true);
        }

        // ---- 5) Case C: Level is DROPPING ----
        if (isDropping) {
            String eta = formatMultiHourEta(pct, activeHour, instDrain, smartMgr);
            if (t.pumpState) {
                // Pump is ON, yet level is dropping -> Distinct message below 30%
                if (pct < 30f && !sentPumpOnDrop30) {
                    sentPumpOnDrop30 = true;
                    String fallback = "هشدار: با وجود روشن بودن پمپ آب، به دلیل مصرف بالای ساختمان سطح مخزن به زیر ۳۰ درصد رسیده و همچنان رو به کاهش است (حدود "
                            + eta + " تا اتمام).\nلطفاً مصارف غیرضروری را متوقف کنید تا مخزن فرصت پر شدن داشته باشد.";
                    dispatchSmartAlert(smartMgr, "افت سطح با وجود پمپ روشن (زیر ۳۰٪)",
                            "Pump is ON, yet level dropped below 30% and is still falling (approx " + eta
                            + " left). Write 2 clear Persian sentences distinct from pump-off messages. No liters or jargon.",
                            fallback, true, true);
                }
            } else {
                // Pump is OFF and level is dropping
                if (pct <= 50f) {
                    if (pct <= 10f && !sentLevel10) {
                        sentLevel10 = true;
                        dispatchSmartAlert(smartMgr, "هشدار فوری: زیر ۱۰٪",
                                "Tank <=10% with pump OFF. Write 1-2 urgent simple Persian sentences asking residents to stop usage immediately. No liters.",
                                "هشدار فوری: آب مخزن به زیر ۱۰ درصد رسیده و رو به اتمام است! مصرف آب را فوراً متوقف کنید.",
                                true, true);
                    } else if (pct <= 30f && !sentLevel30) {
                        sentLevel30 = true;
                        String fallback = "هشدار: پمپ خاموش است و ذخیره آب مخزن به زیر ۳۰ درصد رسیده؛ با توجه به الگوی مصرف ساعات پیشِ رو حدود " + eta + " دیگر دوام می‌آورد.\nلطفاً مصارف غیرضروری را متوقف کنید.";
                        dispatchSmartAlert(smartMgr, "هشدار: زیر ۳۰ درصد",
                                "Pump OFF and tank <=30%, approx " + eta + " remaining. Write 1-2 simple Persian sentences. No liters, no jargon.",
                                fallback, true, true);
                    } else if (pct <= 50f && !sentLevel50) {
                        sentLevel50 = true;
                        String fallback = "توجه: ذخیره آب مخزن به زیر ۵۰ درصد رسیده و با توجه به مصرف ساعات پیشِ رو حدود " + eta + " دیگر دوام می‌آورد.\nلطفاً در مصرف آب صرفه‌جویی کنید.";
                        dispatchSmartAlert(smartMgr, "کاهش آب به زیر ۵۰ درصد",
                                "Tank <=50% and dropping, approx " + eta + " remaining. Write 1-2 simple Persian sentences. No liters, no jargon.",
                                fallback, true, false);
                    }
                }
            }
        }

        // ---- 6) Case D: Tank rising slowly (<4%/h) while <50% -> Manager-Only ----
        if (t.pumpState && !isCutNow && !powerCutNow && pct < 50f
                && rateMeasured && netRatePctPerHour > 0.05f && netRatePctPerHour < 4.0f
                && (nowMs - lastSlowFillAlertMs) > MANAGER_COOLDOWN_MS) {
            lastSlowFillAlertMs = nowMs;
            dispatchSmartAlert(smartMgr, "مدیریت: پر شدن کند مخزن",
                    "Manager-only notice: tank filling slowly while below 50%. 1 short Persian sentence.",
                    String.format(Locale.US, "مخزن در حال پر شدن است (%.0f%%) اما سرعت بالا آمدن آب کم است (%.1f%%/ساعت).", pct, netRatePctPerHour),
                    false, false);
        }
    }

    /**
     * Multi-hour EMA + instantaneous blended ETA until tank reaches 10%.
     * Integrates hour-by-hour through the learned 24h consumption profile.
     */
    public static String formatMultiHourEta(float currentPct, int startHour, float instDrainPctPerHour,
                                            SmartScheduleManager smartMgr) {
        if (currentPct <= 10f) return "چند دقیقه";
        double remainingPct = currentPct - 10.0;
        double totalHours = 0.0;

        for (int offset = 0; offset < 48 && remainingPct > 0.0; offset++) {
            int h = (startHour + offset) % 24;
            double emaHourRate = Math.max(0.5, smartMgr.getConsumptionPctForHour(h));
            double hourRate;
            if (offset == 0 && instDrainPctPerHour > 0.2f) {
                hourRate = 0.55 * instDrainPctPerHour + 0.45 * emaHourRate;
            } else {
                hourRate = emaHourRate;
            }
            hourRate = Math.max(0.5, hourRate);

            if (remainingPct <= hourRate) {
                totalHours += remainingPct / hourRate;
                remainingPct = 0.0;
            } else {
                totalHours += 1.0;
                remainingPct -= hourRate;
            }
        }

        int totalMins = Math.max(5, (int) Math.round(totalHours * 60.0));
        if (totalMins >= 90) {
            int hrs = (int) Math.round(totalMins / 60.0);
            return hrs + " ساعت";
        }
        if (totalMins >= 60) {
            int mins = ((totalMins - 60 + 7) / 15) * 15;
            return mins == 0 ? "۱ ساعت" : ("۱ ساعت و " + mins + " دقیقه");
        }
        int roundedMins = Math.max(5, ((totalMins + 2) / 5) * 5);
        return roundedMins + " دقیقه";
    }

    private volatile long lastAlertClockMs = System.currentTimeMillis();

    private void dispatchSmartAlert(SmartScheduleManager smartMgr, String title,
                                    String contextEn, String fallbackBody,
                                    boolean sendToGroup, boolean critical) {
        final long ts = lastAlertClockMs;
        java.util.Calendar cal = java.util.Calendar.getInstance(PersianCalendarHelper.TEHRAN_TZ);
        cal.setTimeInMillis(ts);
        final String clockTag = String.format(Locale.US, "ساعت %02d:%02d",
                cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE));
        TelegramNotificationManager notifier = TelegramNotificationManager.getInstance(appContext);
        smartMgr.generateDynamicAlertTextAsync(contextEn, fallbackBody, textFa -> {
            String stamped = "[" + clockTag + "] " + textFa;
            notifier.sendAlert(title, stamped, sendToGroup, null);
            AlarmHistory.getInstance().addCustomAlert(title, stamped, critical, ts);
        });
    }

    public static String formatClockAfterHours(long baseClockMs, double hoursToAdd) {
        long targetMs = baseClockMs + Math.round(hoursToAdd * 3600000.0);
        java.util.Calendar cal = java.util.Calendar.getInstance(PersianCalendarHelper.TEHRAN_TZ);
        cal.setTimeInMillis(targetMs);
        return String.format(Locale.US, "%02d:%02d",
                cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE));
    }

    public static double estimateHoursToEmpty(float currentPct, int startHour, float instDrainPctPerHour,
                                              SmartScheduleManager smartMgr) {
        if (currentPct <= 10f) return 0.0;
        double remainingPct = currentPct - 10.0;
        double totalHours = 0.0;
        for (int offset = 0; offset < 48 && remainingPct > 0.0; offset++) {
            int h = (startHour + offset) % 24;
            double emaHourRate = Math.max(0.5, smartMgr.getConsumptionPctForHour(h));
            double hourRate = (offset == 0 && instDrainPctPerHour > 0.2f)
                    ? (0.55 * instDrainPctPerHour + 0.45 * emaHourRate)
                    : emaHourRate;
            hourRate = Math.max(0.5, hourRate);
            if (remainingPct <= hourRate) {
                totalHours += remainingPct / hourRate;
                remainingPct = 0.0;
            } else {
                totalHours += 1.0;
                remainingPct -= hourRate;
            }
        }
        return totalHours;
    }

    public static String estimateRefillClockFa(float currentPct, int startHour, long baseClockMs,
                                               SmartScheduleManager smartMgr) {
        if (currentPct >= 90f) return "پُر است";
        double pctSim = currentPct;
        double stepHours = 0.25; // 15-min steps
        for (int step = 0; step < 96; step++) {
            int h = (startHour + (int) ((step * stepHours))) % 24;
            boolean waterCut = smartMgr.isWaterCutAt(h);
            boolean powerCut = smartMgr.isPowerCutAt(h);
            double cons = smartMgr.getConsumptionPctForHour(h);
            double netPerHour = (!waterCut && !powerCut) ? (18.0 - cons) : (-cons);
            pctSim = Math.max(0.0, Math.min(100.0, pctSim + netPerHour * stepHours));
            if (pctSim >= 90.0) {
                return "ساعت " + formatClockAfterHours(baseClockMs, (step + 1) * stepHours);
            }
        }
        return "بیش از ۲۴ ساعت";
    }

    public synchronized String getStatusSummaryFa() {
        String rateStr = rateMeasured
                ? String.format(Locale.US, "%.1f%%/h", netRatePctPerHour)
                : "در حال اندازه‌گیری...";
        if (!cutActive) {
            return "وضعیت: آب ورودی وصل است (نرخ تغییر: " + rateStr + ")";
        }
        return "آب ورودی قطع است | نرخ تغییر: " + rateStr;
    }
}
