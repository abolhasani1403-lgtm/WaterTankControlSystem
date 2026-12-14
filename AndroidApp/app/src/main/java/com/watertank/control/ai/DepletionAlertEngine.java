package com.watertank.control.ai;

import android.content.Context;

import com.watertank.control.model.AppSettings;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmHistory;
import com.watertank.control.util.Constants;

import java.util.Locale;

/**
 * Two-Tier Intelligent Alert Engine for a 10-unit residential building:
 * - Immediate Group+Manager announcement when Pump turns OFF (unexpected/manual/fault/power-cut)
 *   or when Water Intake is cut off. (Full-tank pump stop stays Manager-Only.)
 * - While level is DROPPING and > 50%: sends smart conservation reminder WITHOUT revealing tank level (% or liters).
 * - Once level reaches <= 50% and continues dropping: sends full detailed alerts (%, liters, ETA, 50%/30%/10%,
 *   configured thresholds, and 3-stage water cut-off alerts).
 * - Manager-Only alerts: full-tank stop, slow fill while rising, high/overflow threshold, water restored.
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

    // Pump state tracking
    private boolean pumpStateInitialized = false;
    private boolean lastPumpState = false;

    // Rate tracking across telemetry ticks
    private float rateAnchorPct = -1f;
    private long rateAnchorMs = 0L;
    private float netRatePctPerHour = 0f; // + = filling, - = draining
    private boolean rateMeasured = false;

    // Anti-spam flags & cooldowns
    private static final long COOLDOWN_MS = 15L * 60L * 1000L; // 15 minutes
    private boolean sentAbove50SmartHint = false;
    private long lastAbove50HintMs = 0L;
    private boolean sentDropStartedBelow50 = false;
    private long lastDropAlertMs = 0L;
    private boolean sentLevel50 = false;
    private boolean sentLevel30 = false;
    private boolean sentLevel10 = false;

    private boolean sentConfiguredLow = false;
    private boolean sentUsLow = false;
    private boolean sentUsHigh = false;
    private boolean sentSmartMin = false;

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

    public synchronized void resetSession() {
        cutActive = false;
        cutStartPct = 0f;
        cutStartLiters = 0.0;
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
        sentDropStartedBelow50 = false;
        lastDropAlertMs = 0L;
        sentLevel50 = false;
        sentLevel30 = false;
        sentLevel10 = false;

        sentConfiguredLow = false;
        sentUsLow = false;
        sentUsHigh = false;
        sentSmartMin = false;

        lastSlowFillAlertMs = 0L;
        lastPreOutageAlertMs = 0L;
        lastSpikeAlertMs = 0L;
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

        // ---- 1) Detect pump OFF transition & announce immediately ----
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
                    String fallback = String.format(Locale.US,
                            "پمپ مخزن پس از پر شدن کامل خاموش شد (%s).", reason);
                    dispatchSmartAlert(smartMgr, "مدیریت: خاموشی پمپ (مخزن پر شد)",
                            "Pump stopped because tank is full. Manager-only notice.",
                            fallback, false, false);
                } else {
                    String fallback = String.format(Locale.US,
                            "توجه: پمپ آب ساختمان خاموش شد (%s).\nلطفاً تا وصل مجدد پمپ، در مصرف آب صرفه‌جویی فرمایید.",
                            reason);
                    dispatchSmartAlert(smartMgr, "اعلان خاموش شدن پمپ",
                            "Pump turned OFF (" + reason + "). Do NOT mention tank percentage or liters. Ask residents to conserve water.",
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
        if (pct >= 58f) {
            sentLevel50 = false;
            sentDropStartedBelow50 = false;
        }
        if (pct >= 38f) sentLevel30 = false;
        if (pct >= 18f) sentLevel10 = false;
        if (pct >= settings.lowLevelPct + 6) sentConfiguredLow = false;
        if (pct >= settings.usAlarmLowPct + 6) sentUsLow = false;
        if (pct <= settings.usAlarmHighPct - 5) sentUsHigh = false;
        if (smartMgr.isAiEnabled() && pct >= smartMgr.getMinPctForHour(activeHour) + 6) {
            sentSmartMin = false;
        }
        if (rateMeasured && netRatePctPerHour >= 0.5f) {
            sentAbove50SmartHint = false;
            sentDropStartedBelow50 = false;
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

        // ---- 3) Threshold Checks: Low thresholds ONLY when dropping AND <= 50%; High threshold (Manager-Only) ----
        checkThresholdBreaches(t, settings, smartMgr, activeHour, pct, liters, isDropping);

        // ---- 4) Case A: Water cut-off active -> Announce cut-off, then smart hint >50% / detailed stages <=50% ----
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

            if (pct > 50f) {
                String fallback = "آب ورودی به مخزن ساختمان (۱۰ واحد) قطع شد.\n"
                        + "با توجه به الگوی مصرف هوشمند این ساعت، لطفاً در مصرف آب صرفه‌جویی فرمایید تا ذخیره مخزن حفظ شود.";
                dispatchSmartAlert(smartMgr, "اعلان قطعی آب ورودی",
                        "Water intake stopped while level is above 50%. Do NOT mention tank percentage or liters. Ask residents to conserve water based on smart schedule.",
                        fallback, true, false);
            } else {
                String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
                String fallback = String.format(Locale.US,
                        "آب ورودی به مخزن ساختمان (۱۰ واحد) قطع شد.\n"
                        + "موجودی فعلی: %.0f%% (حدود %.0f لیتر) | زمان تا اتمام (۱۰%%): %s\n"
                        + "لطفاً در مصرف آب صرفه‌جویی فرمایید.",
                        cutStartPct, cutStartLiters, eta);
                dispatchSmartAlert(smartMgr, "اعلان قطعی آب ورودی",
                        "Water intake stopped. Level=" + (int) pct + "%, Liters=" + Math.round(liters) + ", ETA_to_10pct=" + eta,
                        fallback, true, false);
            }
            return;
        }

        if (cutActive && isCutNow) {
            if (pct > 50f) {
                // Above 50% during cut-off: smart saving reminder WITHOUT revealing tank level
                if (pct <= threshold1Pct && highestStageSent < 1) {
                    highestStageSent = 1;
                    String phase = smartMgr.getPhaseNameForHour(activeHour);
                    String fallback = String.format(Locale.US,
                            "یادآوری هوشمند (%s): آب ورودی همچنان قطع است و ذخیره مخزن رو به کاهش است.\n"
                            + "لطفاً مصرف آب را به حداقل برسانید.", phase);
                    dispatchSmartAlert(smartMgr, "یادآوری هوشمند صرفه‌جویی آب",
                            "Water cut ongoing, tank dropping but still >50%, phase=" + phase
                            + ". Do NOT mention tank percentage or liters. Ask residents to reduce usage.",
                            fallback, true, false);
                }
                return;
            }

            // <= 50%: full detailed stages just like before
            if (pct <= 10f && highestStageSent < 3) {
                highestStageSent = 3;
                String fallback = String.format(Locale.US,
                        "موجودی آب مخزن به زیر ۱۰%% (%.0f لیتر) رسید و عملاً خالی است!\n"
                        + "برای جلوگیری از آسیب به پمپ‌های طبقات، مصرف آب را متوقف کنید.", liters);
                dispatchSmartAlert(smartMgr, "اتمام موجودی آب مخزن (زیر ۱۰٪)",
                        "Tank empty <=10%, Liters=" + Math.round(liters) + ". Ask 10 units to stop usage.",
                        fallback, true, true);
            } else if (pct <= threshold2Pct && highestStageSent < 2) {
                highestStageSent = 2;
                String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
                String fallback = String.format(Locale.US,
                        "دو-سوم آب ذخیره مخزن مصرف شد (مرحله ۲ از ۳).\n"
                        + "موجودی: %.0f%% (%.0f لیتر) | زمان تا ۱۰%%: %s. مصارف غیرضروری را متوقف کنید.",
                        pct, liters, eta);
                dispatchSmartAlert(smartMgr, "هشدار جدی مصرف آب (دو-سوم مصرف شد)",
                        "2/3 of reserve consumed. Level=" + (int) pct + "%, Liters=" + Math.round(liters) + ", ETA=" + eta,
                        fallback, true, true);
            } else if ((pct <= threshold1Pct || pct <= 50f) && highestStageSent < 1) {
                highestStageSent = 1;
                String eta = formatEtaToEmpty(pct, lastDrainRatePctPerHour);
                String fallback = String.format(Locale.US,
                        "یک-سوم آب ذخیره مخزن مصرف شد (مرحله ۱ از ۳).\n"
                        + "موجودی: %.0f%% (%.0f لیتر) | زمان تا ۱۰%%: %s. لطفاً مراعات مصرف را بفرمایید.",
                        pct, liters, eta);
                dispatchSmartAlert(smartMgr, "یادآوری صرفه‌جویی آب (یک-سوم مصرف شد)",
                        "1/3 of reserve consumed. Level=" + (int) pct + "%, Liters=" + Math.round(liters) + ", ETA=" + eta,
                        fallback, true, false);
            }
            return;
        }

        if (!isCutNow && cutActive) {
            cutActive = false;
            highestStageSent = -1;
            String fallback = String.format(Locale.US,
                    "آب ورودی شبکه مجدداً وصل شد.\nسطح فعلی مخزن: %.0f%% (%.0f لیتر)%s.",
                    pct, liters, t.pumpState ? " — پمپ در حال پر کردن مخزن است" : " — پمپ خاموش است");
            dispatchSmartAlert(smartMgr, "مدیریت: وصل مجدد آب ورودی",
                    "Water intake restored. Level=" + (int) pct + "%, pumpOn=" + t.pumpState,
                    fallback, false, false);
            return;
        }

        // ---- 5) Case B: Level is DROPPING ----
        if (isDropping) {
            if (pct > 50f) {
                // Above 50% & dropping -> Smart conservation alert WITHOUT announcing level (% or liters)
                if (!sentAbove50SmartHint || (now - lastAbove50HintMs) > COOLDOWN_MS) {
                    sentAbove50SmartHint = true;
                    lastAbove50HintMs = now;
                    String phase = smartMgr.getPhaseNameForHour(activeHour);
                    String fallback = String.format(Locale.US,
                            "توصیه هوشمند (%s): با توجه به روند کاهشی ذخیره آب و الگوی مصرف ساختمان، لطفاً در مصرف آب صرفه‌جویی فرمایید.",
                            phase);
                    dispatchSmartAlert(smartMgr, "توصیه هوشمند صرفه‌جویی آب",
                            "Tank level is dropping while >50% (phase=" + phase + ", pumpOn=" + t.pumpState
                            + "). Do NOT mention any percentage or liter amount. Politely remind 10 units to conserve water.",
                            fallback, true, false);
                }
            } else {
                // <= 50% & dropping -> Full detailed alerts just like before
                String eta = formatEtaToEmpty(pct, Math.abs(netRatePctPerHour));
                String pumpText = t.pumpState ? "با وجود روشن بودن پمپ" : "در حالی که پمپ خاموش است";

                if (!sentDropStartedBelow50 || (now - lastDropAlertMs) > COOLDOWN_MS) {
                    sentDropStartedBelow50 = true;
                    lastDropAlertMs = now;
                    String fallback = String.format(Locale.US,
                            "هشدار کاهش سطح مخزن (%s)!\n"
                            + "موجودی فعلی: %.0f%% (%.0f لیتر) | تخمین زمان تا ۱۰%%: %s.\n"
                            + "لطفاً در مصرف آب صرفه‌جویی فرمایید.",
                            pumpText, pct, liters, eta);
                    dispatchSmartAlert(smartMgr, "کاهش سطح آب مخزن",
                            "Tank level is dropping below 50% (" + (t.pumpState ? "pump ON" : "pump OFF")
                            + "). Level=" + (int) pct + "%, netRate="
                            + String.format(Locale.US, "%.1f%%/h", netRatePctPerHour) + ", ETA=" + eta,
                            fallback, true, true);
                }

                if (pct <= 10f && !sentLevel10) {
                    sentLevel10 = true;
                    String fallback = String.format(Locale.US,
                            "هشدار بحرانی اتمام آب: سطح مخزن به %.0f%% (%.0f لیتر) رسید (%s)!\n"
                            + "مصرف آب را فوراً متوقف کنید.",
                            pct, liters, pumpText);
                    dispatchSmartAlert(smartMgr, "هشدار بحرانی سطح زیر ۱۰٪",
                            "Critical level <=10% (" + (t.pumpState ? "pump ON" : "pump OFF") + "). Liters=" + Math.round(liters),
                            fallback, true, true);
                } else if (pct <= 30f && !sentLevel30) {
                    sentLevel30 = true;
                    String fallback = String.format(Locale.US,
                            "هشدار ۳۰%%: %s سطح مخزن به %.0f%% (%.0f لیتر) افت کرد!\n"
                            + "در صورت ادامه، تا %s دیگر مخزن خالی می‌شود.",
                            pumpText, pct, liters, eta);
                    dispatchSmartAlert(smartMgr, "هشدار افت سطح به ۳۰٪",
                            "Level dropped to <=30% (" + (t.pumpState ? "pump ON" : "pump OFF") + "), ETA=" + eta,
                            fallback, true, true);
                } else if (pct <= 50f && !sentLevel50) {
                    sentLevel50 = true;
                    String fallback = String.format(Locale.US,
                            "توجه: %s سطح مخزن به %.0f%% (%.0f لیتر) کاهش یافت.\n"
                            + "لطفاً برای حفظ ذخیره مخزن، مصرف آب را کاهش دهید.",
                            pumpText, pct, liters);
                    dispatchSmartAlert(smartMgr, "کاهش سطح مخزن به ۵۰٪",
                            "Level fell to <=50% (" + (t.pumpState ? "pump ON" : "pump OFF") + ").",
                            fallback, true, false);
                }
            }
        }

        // ---- 6) Case C: Tank is rising slowly (<4%/h) while <50% -> Manager-Only Notice ----
        if (t.pumpState && !isCutNow && !powerCutNow && pct < 50f
                && rateMeasured && netRatePctPerHour > 0.05f && netRatePctPerHour < 4.0f
                && (now - lastSlowFillAlertMs) > COOLDOWN_MS) {
            lastSlowFillAlertMs = now;
            String fallback = String.format(Locale.US,
                    "مخزن در حال پر شدن است (%.0f%% / %.0f لیتر) اما سرعت بالا آمدن آب کند است (%.1f%%/ساعت).",
                    pct, liters, netRatePctPerHour);
            dispatchSmartAlert(smartMgr, "مدیریت: پر شدن کند مخزن",
                    "Pump is ON and tank is filling slowly (" + String.format(Locale.US, "%.1f%%/h", netRatePctPerHour)
                    + ") while at " + (int) pct + "%.",
                    fallback, false, false);
        }

        // ---- 7) Case D: Upcoming outage within 4h while <=50% & not recovering fast ----
        int hrsToOutage = smartMgr.getHoursUntilNextOutage(activeHour);
        int targetNow = smartMgr.getTargetPctForHour(activeHour);
        boolean notRecoveringFast = !t.pumpState || (rateMeasured && netRatePctPerHour <= 1.0f);
        if (!isCutNow && !powerCutNow && hrsToOutage <= 4 && pct <= 50f && pct < (targetNow - 18)
                && notRecoveringFast && (now - lastPreOutageAlertMs) > COOLDOWN_MS) {
            lastPreOutageAlertMs = now;
            String outageType = smartMgr.getNextOutageTypeFa(activeHour);
            String fallback = String.format(Locale.US,
                    "کمبود ذخیره پیش از %s (حدود %d ساعت دیگر)!\n"
                    + "موجودی فعلی %.0f%% است و تا هدف %d%% فاصله دارد. لطفاً برای پر شدن کامل مخزن قبل از قطعی، مصرف را کم کنید.",
                    outageType, hrsToOutage, pct, targetNow);
            dispatchSmartAlert(smartMgr, "هشدار کمبود ذخیره قبل از " + outageType,
                    outageType + " in " + hrsToOutage + "h, level is " + (int) pct + "% vs target " + targetNow + "%.",
                    fallback, true, true);
        }

        // ---- 8) Case E: Sudden consumption spike (Group only if dropping <=50%, else Manager-Only) ----
        if (smartMgr.isSpikeBoostActive() && (now - lastSpikeAlertMs) > COOLDOWN_MS) {
            lastSpikeAlertMs = now;
            boolean toGroup = isDropping && pct <= 50f;
            String fallback = "جهش غیرعادی مصرف آب در ساختمان شناسایی شد (" + smartMgr.getLastSpikeInfo()
                    + "). لطفاً برای حفظ ذخیره مخزن در مصرف دقت فرمایید.";
            dispatchSmartAlert(smartMgr,
                    toGroup ? "جهش مصرف غیرعادی در ساختمان" : "مدیریت: جهش مصرف ساختمان",
                    "Sudden consumption spike detected: " + smartMgr.getLastSpikeInfo(),
                    fallback, toGroup, toGroup);
        }
    }

    private void checkThresholdBreaches(Telemetry t, AppSettings settings, SmartScheduleManager smartMgr,
                                        int activeHour, float pct, double liters, boolean isDropping) {
        // Detailed low thresholds ONLY fire when dropping AND <= 50% (above 50% is handled without level disclosure)
        if (isDropping && pct <= 50f) {
            if (pct <= settings.lowLevelPct && !sentConfiguredLow) {
                sentConfiguredLow = true;
                String fallback = String.format(Locale.US,
                        "سطح مخزن به حد پایین تنظیم‌شده (%d%%) رسید!\nموجودی فعلی: %.0f%% (%.0f لیتر) | وضعیت پمپ: %s.",
                        settings.lowLevelPct, pct, liters, t.pumpState ? "روشن" : "خاموش");
                dispatchSmartAlert(smartMgr, "رسیدن به حد پایین مخزن (" + settings.lowLevelPct + "٪)",
                        "Tank dropped to configured lowLevelPct=" + settings.lowLevelPct + "%, current=" + (int) pct + "%, pumpOn=" + t.pumpState,
                        fallback, true, true);
            }

            if (settings.usAlarmEnabled && pct <= settings.usAlarmLowPct && !sentUsLow) {
                sentUsLow = true;
                String fallback = String.format(Locale.US,
                        "آلارم سطح پایین التراسونیک (%d%%) فعال شد!\nموجودی: %.0f%% (%.0f لیتر). لطفاً فوراً مصرف را کنترل کنید.",
                        settings.usAlarmLowPct, pct, liters);
                dispatchSmartAlert(smartMgr, "آلارم سطح پایین (" + settings.usAlarmLowPct + "٪)",
                        "Ultrasonic low-level alarm threshold=" + settings.usAlarmLowPct + "% breached while dropping, current=" + (int) pct + "%",
                        fallback, true, true);
            }

            int smartMin = smartMgr.getMinPctForHour(activeHour);
            if (smartMgr.isAiEnabled() && pct <= smartMin && !sentSmartMin) {
                sentSmartMin = true;
                String fallback = String.format(Locale.US,
                        "سطح مخزن در حال کاهش بوده و به زیر حداقل هوشمند این ساعت (%d%%) رسید (%.0f%%)!\nوضعیت پمپ: %s — لطفاً در مصرف صرفه‌جویی کنید.",
                        smartMin, pct, t.pumpState ? "روشن" : "خاموش");
                dispatchSmartAlert(smartMgr, "عبور از حداقل هوشمند (" + smartMin + "٪)",
                        "Tank dropping below smart hourly minPct=" + smartMin + "%, current=" + (int) pct + "%, pumpOn=" + t.pumpState,
                        fallback, true, false);
            }
        }

        // High/overflow threshold is Manager-Only
        if (settings.usAlarmEnabled && pct >= settings.usAlarmHighPct && !sentUsHigh) {
            sentUsHigh = true;
            String fallback = String.format(Locale.US,
                    "هشدار حد بالا / سرریز (%d%%): سطح مخزن به %.0f%% (%.0f لیتر) رسید.",
                    settings.usAlarmHighPct, pct, liters);
            dispatchSmartAlert(smartMgr, "مدیریت: حد بالای مخزن (" + settings.usAlarmHighPct + "٪)",
                    "Ultrasonic high-level threshold=" + settings.usAlarmHighPct + "% reached, current=" + (int) pct + "%",
                    fallback, false, true);
        }
    }

    private String detectPumpOffReason(Telemetry t, AppSettings settings,
                                       boolean isCutNow, boolean powerCutNow, float pct) {
        if ((t.alarms & Constants.ALARM_EMERGENCY) != 0) return "خاموشی اضطراری (Emergency)";
        if ((t.alarms & Constants.ALARM_DRY_RUN) != 0) return "خطای کارکرد خشک (Dry Run)";
        if ((t.alarms & Constants.ALARM_OVERCURRENT) != 0) return "خطای اضافه‌جریان پمپ";
        if ((t.alarms & Constants.ALARM_FLOW_TIMEOUT) != 0) return "عدم تشخیص جریان آب";
        if ((t.alarms & Constants.ALARM_PUMP_FAULT) != 0) return "خطای سخت‌افزاری پمپ";
        if (powerCutNow) return "قطعی برق برنامه‌ریزی‌شده";
        if (isCutNow) return "قطع شدن آب ورودی";
        if (pct >= settings.highLevelPct || t.floatHigh) return "تکمیل ظرفیت تا حد بالا";
        return "توقف دستی یا فرمان سیستم";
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
        String rateStr = rateMeasured
                ? String.format(Locale.US, "%.1f%%/h", netRatePctPerHour)
                : "در حال اندازه‌گیری...";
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
