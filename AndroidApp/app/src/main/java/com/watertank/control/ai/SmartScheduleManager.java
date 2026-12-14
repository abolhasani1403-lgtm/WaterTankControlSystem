package com.watertank.control.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.watertank.control.model.AppSettings;
import com.watertank.control.util.PersianCalendarHelper;
import com.watertank.control.util.SettingsStorage;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 24-hour Mass-Balance + 7x24 EMA Consumption Learning + Operator Calendar
 * + Adaptive Water-Return Probing + Auto-Fallback + GapGPT AI Schedule Manager.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class SmartScheduleManager {

    private static final String PREFS = "smart_ai_prefs";
    private static final String KEY_ENABLED = "ai_enabled";
    private static final String KEY_API_KEY = "api_key";
    private static final String KEY_API_MODEL = "api_model";
    private static final String KEY_API_URL = "api_url";
    private static final String KEY_HOLIDAY = "is_holiday";
    private static final String KEY_WATER_CUT_TEXT = "water_cut_text";
    private static final String KEY_POWER_CUT_TEXT = "power_cut_text";
    private static final String KEY_HOURLY_MIN = "hourly_min_json";
    private static final String KEY_HOURLY_TARGET = "hourly_target_json";
    private static final String KEY_EMA_MATRIX = "ema_7x24_json";
    private static final String KEY_SPECIAL_DATES = "special_dates_json";
    private static final String KEY_AI_SUMMARY = "ai_summary";
    private static final String KEY_DEMO_SIM_HOUR = "demo_sim_hour";
    private static final String KEY_DEMO_USE_SIM_HOUR = "demo_use_sim_hour";
    private static final String KEY_DEMO_SPEED_MIN_PER_SEC = "demo_speed_min_per_sec";
    private static final String KEY_DEMO_CONS_MULT = "demo_cons_mult";
    private static final String KEY_INTAKE_SENSOR = "intake_sensor_enabled";

    public static final String DEFAULT_GAPGPT_URL = "https://api.gapgpt.app/v1/chat/completions";
    public static final String DEFAULT_MODEL = "gpt-4o-mini";

    private static final String[] PERSIAN_DAYS = {
        "شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنج‌شنبه", "جمعه"
    };

    public interface AiCallback {
        void onSuccess(String summaryFa);
        void onError(String errorMsg);
    }

    private static volatile SmartScheduleManager INSTANCE;
    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean aiEnabled = true;
    private String apiKey = "";
    private String apiModel = DEFAULT_MODEL;
    private String apiUrl = DEFAULT_GAPGPT_URL;
    private boolean isHoliday = false;
    private String waterCutText = "16-21";
    private String powerCutText = "14-16";
    private String aiSummary = "برنامه بر اساس الگوریتم محلی (ماتریس ۷×۲۴ EMA + پیش‌پُرکردن قبل از قطعی آب و برق) تنظیم شده است.";

    private final int[] hourlyMinPct = new int[24];
    private final int[] hourlyTargetPct = new int[24];
    // 7x24 EMA matrix: [0=شنبه .. 6=جمعه][0..23]
    private final float[][] emaConsumptionPct = new float[7][24];
    private final boolean[] waterCutHours = new boolean[24];
    private final boolean[] powerCutHours = new boolean[24];
    private final Set<String> specialDates = new LinkedHashSet<>();

    private boolean spikeBoostActive = false;
    private String lastSpikeInfo = "";
    private boolean lastApiFailed = false;

    private boolean intakeSensorEnabled = false;
    private int demoSimHour = 0;
    private int demoSimMinute = 0;
    private boolean demoUseSimHour = true;
    private int demoTimeSpeedMinPerSec = 5;
    private float demoConsumptionMult = 1.0f;

    private SmartScheduleManager(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
        recomputeLocalSchedule();
    }

    public static SmartScheduleManager getInstance(Context ctx) {
        if (INSTANCE == null) {
            synchronized (SmartScheduleManager.class) {
                if (INSTANCE == null) INSTANCE = new SmartScheduleManager(ctx);
            }
        }
        return INSTANCE;
    }

    public void load() {
        aiEnabled = prefs.getBoolean(KEY_ENABLED, true);
        apiKey = prefs.getString(KEY_API_KEY, "");
        apiModel = prefs.getString(KEY_API_MODEL, DEFAULT_MODEL);
        apiUrl = prefs.getString(KEY_API_URL, DEFAULT_GAPGPT_URL);
        isHoliday = prefs.getBoolean(KEY_HOLIDAY, false);
        waterCutText = prefs.getString(KEY_WATER_CUT_TEXT, "16-21");
        powerCutText = prefs.getString(KEY_POWER_CUT_TEXT, "14-16");
        aiSummary = prefs.getString(KEY_AI_SUMMARY, aiSummary);
        intakeSensorEnabled = prefs.getBoolean(KEY_INTAKE_SENSOR, false);
        demoSimHour = prefs.getInt(KEY_DEMO_SIM_HOUR, 0);
        demoUseSimHour = prefs.getBoolean(KEY_DEMO_USE_SIM_HOUR, true);
        demoTimeSpeedMinPerSec = Math.max(1, Math.min(30, prefs.getInt(KEY_DEMO_SPEED_MIN_PER_SEC, 5)));
        demoConsumptionMult = Math.max(0.3f, Math.min(3.0f, prefs.getFloat(KEY_DEMO_CONS_MULT, 1.0f)));

        // Default realistic hourly consumption (% of tank per hour)
        float[] defaultCons = {
            2f, 1.5f, 1.5f, 1.5f, 2f, 3f, 5f, 7f,
            8f, 7f, 6f, 7f, 9f, 10f, 8f, 7f,
            8f, 9f, 10f, 11f, 10f, 8f, 5f, 3f
        };
        for (int d = 0; d < 7; d++) {
            float dayMult = (d == 6) ? 1.30f : (d == 5 ? 1.15f : 1.0f);
            for (int h = 0; h < 24; h++) {
                emaConsumptionPct[d][h] = defaultCons[h] * dayMult;
            }
        }

        try {
            String emaJson = prefs.getString(KEY_EMA_MATRIX, null);
            if (emaJson != null) {
                JSONArray daysArr = new JSONArray(emaJson);
                for (int d = 0; d < 7 && d < daysArr.length(); d++) {
                    JSONArray hrsArr = daysArr.getJSONArray(d);
                    for (int h = 0; h < 24 && h < hrsArr.length(); h++) {
                        emaConsumptionPct[d][h] = (float) hrsArr.getDouble(h);
                    }
                }
            }

            String specialJson = prefs.getString(KEY_SPECIAL_DATES, null);
            specialDates.clear();
            if (specialJson != null) {
                JSONArray sArr = new JSONArray(specialJson);
                for (int i = 0; i < sArr.length(); i++) {
                    String dt = sArr.optString(i, "").trim();
                    if (!dt.isEmpty()) {
                        String normSp = dt.replace('/', '-');
                        String[] spParts = normSp.split("-");
                        if (spParts.length == 3) {
                            try {
                                int gy = Integer.parseInt(spParts[0]);
                                int gm = Integer.parseInt(spParts[1]);
                                int gd = Integer.parseInt(spParts[2]);
                                if (gy >= 1900) {
                                    int[] jj = PersianCalendarHelper.gregorianToJalali(gy, gm, gd);
                                    normSp = PersianCalendarHelper.formatJalaliKey(jj[0], jj[1], jj[2]);
                                }
                            } catch (Exception ignored) {}
                        }
                        specialDates.add(normSp);
                    }
                }
            }

            String minJson = prefs.getString(KEY_HOURLY_MIN, null);
            String tgtJson = prefs.getString(KEY_HOURLY_TARGET, null);
            if (minJson != null && tgtJson != null) {
                JSONArray aMin = new JSONArray(minJson);
                JSONArray aTgt = new JSONArray(tgtJson);
                for (int i = 0; i < 24 && i < aMin.length() && i < aTgt.length(); i++) {
                    hourlyMinPct[i] = aMin.getInt(i);
                    hourlyTargetPct[i] = aTgt.getInt(i);
                }
            }
        } catch (Exception ignored) {}

        parseHourRanges(waterCutText, waterCutHours);
        parseHourRanges(powerCutText, powerCutHours);
    }

    public void save() {
        SharedPreferences.Editor e = prefs.edit();
        e.putBoolean(KEY_ENABLED, aiEnabled);
        e.putString(KEY_API_KEY, apiKey);
        e.putString(KEY_API_MODEL, apiModel);
        e.putString(KEY_API_URL, apiUrl);
        e.putBoolean(KEY_HOLIDAY, isHoliday);
        e.putString(KEY_WATER_CUT_TEXT, waterCutText);
        e.putString(KEY_POWER_CUT_TEXT, powerCutText);
        e.putString(KEY_AI_SUMMARY, aiSummary);
        e.putBoolean(KEY_INTAKE_SENSOR, intakeSensorEnabled);
        e.putInt(KEY_DEMO_SIM_HOUR, demoSimHour);
        e.putBoolean(KEY_DEMO_USE_SIM_HOUR, demoUseSimHour);
        e.putInt(KEY_DEMO_SPEED_MIN_PER_SEC, demoTimeSpeedMinPerSec);
        e.putFloat(KEY_DEMO_CONS_MULT, demoConsumptionMult);

        try {
            JSONArray aMin = new JSONArray();
            JSONArray aTgt = new JSONArray();
            for (int i = 0; i < 24; i++) {
                aMin.put(hourlyMinPct[i]);
                aTgt.put(hourlyTargetPct[i]);
            }
            JSONArray emaArr = new JSONArray();
            for (int d = 0; d < 7; d++) {
                JSONArray hrsArr = new JSONArray();
                for (int h = 0; h < 24; h++) {
                    hrsArr.put((double) emaConsumptionPct[d][h]);
                }
                emaArr.put(hrsArr);
            }
            JSONArray specArr = new JSONArray();
            for (String dt : specialDates) {
                specArr.put(dt);
            }
            e.putString(KEY_HOURLY_MIN, aMin.toString());
            e.putString(KEY_HOURLY_TARGET, aTgt.toString());
            e.putString(KEY_EMA_MATRIX, emaArr.toString());
            e.putString(KEY_SPECIAL_DATES, specArr.toString());
        } catch (Exception ignored) {}
        e.apply();
    }

    /**
     * Parses ranges like "16-21" or "14-16, 22-23".
     */
    public static void parseHourRanges(String text, boolean[] outHours) {
        for (int i = 0; i < 24; i++) outHours[i] = false;
        if (text == null || text.trim().isEmpty()) return;
        String[] parts = text.replace("،", ",").split(",");
        for (String part : parts) {
            String p = part.trim();
            if (p.contains("-")) {
                String[] bounds = p.split("-");
                if (bounds.length >= 2) {
                    try {
                        int s = Integer.parseInt(bounds[0].replaceAll("[^0-9]", ""));
                        int e = Integer.parseInt(bounds[1].replaceAll("[^0-9]", ""));
                        if (s >= 0 && s < 24 && e >= 0 && e <= 24) {
                            if (s <= e) {
                                for (int h = s; h < e && h < 24; h++) outHours[h] = true;
                            } else {
                                for (int h = s; h < 24; h++) outHours[h] = true;
                                for (int h = 0; h < e; h++) outHours[h] = true;
                            }
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
    }

    // ---- Persian Day of Week & Calendar Helpers ----

    /** Returns 0=شنبه .. 6=جمعه */
    public static int getPersianDow(Calendar cal) {
        return PersianCalendarHelper.getPersianDow(cal);
    }

    public int getTodayPersianDow() {
        return PersianCalendarHelper.getPersianDow(PersianCalendarHelper.nowTehran());
    }

    public static String getPersianDayName(int dow) {
        return PersianCalendarHelper.getPersianDayName(dow);
    }

    public static String getTodayDateKey() {
        int[] j = PersianCalendarHelper.getTodayJalaliTehran();
        return PersianCalendarHelper.formatJalaliKey(j[0], j[1], j[2]);
    }

    public boolean isSpecialDate(String dateKey) {
        return dateKey != null && specialDates.contains(dateKey);
    }

    /** Toggles a date as special high-consumption day. Returns true if now marked. */
    public boolean toggleSpecialDate(String dateKey) {
        if (dateKey == null || dateKey.trim().isEmpty()) return false;
        boolean marked;
        if (specialDates.contains(dateKey)) {
            specialDates.remove(dateKey);
            marked = false;
        } else {
            specialDates.add(dateKey);
            marked = true;
        }
        recomputeLocalSchedule();
        return marked;
    }

    public List<String> getSpecialDatesList() {
        List<String> list = new ArrayList<>(specialDates);
        Collections.sort(list);
        return list;
    }

    public boolean isTodayHolidayOrSpecial() {
        int dow = getTodayPersianDow();
        return isHoliday || dow == 5 || dow == 6 || isSpecialDate(getTodayDateKey());
    }

    public float getEffectiveDayMultiplier() {
        int dow = getTodayPersianDow();
        float mult = 1.0f;
        if (isHoliday || isSpecialDate(getTodayDateKey())) {
            mult = 1.35f;
        } else if (dow == 6) {
            mult = 1.30f; // جمعه
        } else if (dow == 5) {
            mult = 1.15f; // پنج‌شنبه
        }
        float seasonMult = TankHistoryDb.getInstance(appContext)
                .getSeasonalMultiplier(TankHistoryDb.getCurrentSeasonIndex());
        mult = mult * seasonMult;
        if (spikeBoostActive) {
            mult = mult * 1.20f;
        }
        return Math.max(0.85f, Math.min(1.75f, mult));
    }

    /**
     * Updates the 7x24 EMA matrix with a new measured consumption sample (%/hour)
     * and triggers instant spike detection if consumption exceeds 1.4x baseline.
     */
    public void recordConsumptionSample(int dow, int hour, float measuredPctPerHour) {
        recordConsumptionSample(dow, hour, measuredPctPerHour, 50f, true);
    }

    public void recordConsumptionSample(int dow, int hour, float measuredPctPerHour,
                                        float avgLevelPct, boolean intakeOk) {
        if (dow < 0 || dow >= 7 || hour < 0 || hour >= 24) return;
        float clamped = Math.max(0.5f, Math.min(35f, measuredPctPerHour));
        float oldVal = emaConsumptionPct[dow][hour];

        if (clamped > oldVal * 1.4f && clamped >= 3.0f) {
            spikeBoostActive = true;
            lastSpikeInfo = String.format(Locale.US,
                    "جهش مصرف در ساعت %02d:00 (%.1f%%/h در برابر میانگین %.1f%%/h)",
                    hour, clamped, oldVal);
        } else if (clamped <= oldVal * 1.1f) {
            spikeBoostActive = false;
        }

        emaConsumptionPct[dow][hour] = Math.max(0.5f, Math.min(35f, 0.7f * oldVal + 0.3f * clamped));
        TankHistoryDb.getInstance(appContext).upsertHourlyLog(
                getTodayDateKey(), dow, hour, clamped, avgLevelPct,
                isWaterCutAt(hour), isPowerCutAt(hour), intakeOk);
        save();
    }

    public String getHistorySummaryFa() {
        return TankHistoryDb.getInstance(appContext).getSummaryTextFa();
    }

    public String buildEspScheduleJson() {
        try {
            Calendar cal = PersianCalendarHelper.nowTehran();
            int hr = demoUseSimHour ? getActiveHour() : cal.get(Calendar.HOUR_OF_DAY);
            int mn = cal.get(Calendar.MINUTE);
            int sc = cal.get(Calendar.SECOND);

            long wMask = 0L;
            long pMask = 0L;
            StringBuilder minSb = new StringBuilder();
            StringBuilder tgtSb = new StringBuilder();
            for (int i = 0; i < 24; i++) {
                if (waterCutHours[i]) wMask |= (1L << i);
                if (powerCutHours[i]) pMask |= (1L << i);
                if (i > 0) {
                    minSb.append(',');
                    tgtSb.append(',');
                }
                minSb.append(hourlyMinPct[i]);
                tgtSb.append(hourlyTargetPct[i]);
            }

            JSONObject obj = new JSONObject();
            obj.put("type", "set_schedule");
            obj.put("enabled", aiEnabled);
            obj.put("hour", hr);
            obj.put("minute", mn);
            obj.put("second", sc);
            obj.put("intakeSensorEnabled", intakeSensorEnabled);
            obj.put("waterCutMask", String.valueOf(wMask));
            obj.put("powerCutMask", String.valueOf(pMask));
            obj.put("min", minSb.toString());
            obj.put("target", tgtSb.toString());
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public boolean isSpikeBoostActive() { return spikeBoostActive; }
    public String getLastSpikeInfo() { return lastSpikeInfo; }

    /**
     * Local Mass-Balance + 7x24 EMA + Outage Overlap Engine.
     * Ensures tank is pre-filled BEFORE any power cut or water cut, and raises
     * safety floor when consumption is high (Thu/Fri/special calendar days/spikes).
     */
    public void recomputeLocalSchedule() {
        parseHourRanges(waterCutText, waterCutHours);
        parseHourRanges(powerCutText, powerCutHours);

        AppSettings settings = new SettingsStorage(appContext).load();
        int baseLow = Math.max(20, Math.min(70, settings.lowLevelPct));
        int baseHigh = Math.max(baseLow + 10, Math.min(98, settings.highLevelPct));

        int dow = getTodayPersianDow();
        float dayMult = getEffectiveDayMultiplier();

        for (int h = 0; h < 24; h++) {
            float consHere = emaConsumptionPct[dow][h] * dayMult;

            // Look ahead up to 8 hours for chained power + water outages
            boolean outageSoon = false;
            int chainedOutageHours = 0;
            float neededBufferPct = 0f;
            for (int offset = 1; offset <= 8; offset++) {
                int fh = (h + offset) % 24;
                if (waterCutHours[fh] || powerCutHours[fh]) {
                    chainedOutageHours++;
                    if (offset <= 2 || (offset <= 4 && chainedOutageHours >= 3)) {
                        outageSoon = true;
                    }
                    if (waterCutHours[fh] && !powerCutHours[fh]) {
                        neededBufferPct += emaConsumptionPct[dow][fh] * dayMult;
                    }
                }
            }

            if (outageSoon || neededBufferPct >= 20f) {
                int safeFloor = Math.min(85, Math.max(baseLow + 25, Math.round(35f + neededBufferPct)));
                hourlyMinPct[h] = Math.max(baseLow, safeFloor);
                hourlyTargetPct[h] = Math.max(baseHigh, 95);
            } else {
                int consBoost = Math.round(consHere * 1.5f);
                hourlyMinPct[h] = Math.min(baseHigh - 10, baseLow + consBoost);
                hourlyTargetPct[h] = baseHigh;
            }
        }
        save();
    }

    /**
     * Adaptive water-return probing interval:
     * - 0 min if water is normally on
     * - 5 min when within 1-2 hours of expected water return
     * - 30 min during deep cut-off windows
     */
    public int getProbeIntervalMinutes(int hour) {
        int h = Math.max(0, Math.min(23, hour));
        if (!isWaterCutAt(h)) return 0;
        int next1 = (h + 1) % 24;
        int next2 = (h + 2) % 24;
        if (!isWaterCutAt(next1) || !isWaterCutAt(next2)) {
            return 5;
        }
        return 30;
    }

    public String getProbeStatusText(int hour) {
        int mins = getProbeIntervalMinutes(hour);
        if (mins == 0) return "پایش ورودی آب: عادی (آب وصل)";
        if (mins == 5) return "تست فلومتر ورودی: هر ۵ دقیقه (نزدیک زمان وصل شدن آب)";
        return "تست فلومتر ورودی: هر ۳۰ دقیقه (بازه قطعی آب)";
    }

    public String getControlModeStatus(boolean bleConnected) {
        if (!aiEnabled) {
            return "حالت کنترل: عادی سخت‌افزاری (هوشمند غیرفعال)";
        }
        if (!bleConnected) {
            return "حالت کنترل: آفلاین / قطع ارتباط — بازگشت خودکار به آستانه ایمن محلی";
        }
        if (apiKey == null || apiKey.trim().isEmpty() || lastApiFailed) {
            return "حالت کنترل: الگوریتم محلی EMA (۷×۲۴) فعال (بدون نیاز به اینترنت)";
        }
        return "حالت کنترل: هوشمند آنلاین (GapGPT + یادگیری EMA ۷×۲۴)";
    }

    public int getHoursUntilNextOutage(int currentHour) {
        for (int offset = 1; offset <= 8; offset++) {
            int fh = (currentHour + offset) % 24;
            if (waterCutHours[fh] || powerCutHours[fh]) return offset;
        }
        return 99;
    }

    public String getNextOutageTypeFa(int currentHour) {
        for (int offset = 1; offset <= 8; offset++) {
            int fh = (currentHour + offset) % 24;
            if (powerCutHours[fh]) return "قطعی برق";
            if (waterCutHours[fh]) return "قطعی آب";
        }
        return "";
    }

    public String getNextOutageDetailWithinHoursFa(int currentHour, int maxHours) {
        boolean hasWater = false;
        boolean hasPower = false;
        for (int offset = 1; offset <= maxHours; offset++) {
            int fh = (currentHour + offset) % 24;
            if (waterCutHours[fh]) hasWater = true;
            if (powerCutHours[fh]) hasPower = true;
        }
        if (hasWater && hasPower) return "آب و برق";
        if (hasPower) return "برق";
        if (hasWater) return "آب";
        return "";
    }

    public interface AlertTextCallback {
        void onTextReady(String textFa);
    }

    /**
     * Uses GapGPT (if configured) to phrase a natural, context-aware Persian alert
     * for the 10 residential units; falls back immediately to fallbackBody if offline.
     */
    public void generateDynamicAlertTextAsync(String situationContext, String fallbackBody, AlertTextCallback cb) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            mainHandler.post(() -> cb.onTextReady(fallbackBody));
            return;
        }
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String prompt = "You are a polite building water-tank assistant for a 10-unit residential building in Iran. "
                        + "Write a concise, clear Persian notification (max 3 short sentences) based strictly on this live telemetry:\n"
                        + situationContext
                        + "\nReturn ONLY plain Persian text (no JSON, no markdown).";

                JSONObject reqBody = new JSONObject();
                reqBody.put("model", apiModel.trim().isEmpty() ? DEFAULT_MODEL : apiModel.trim());
                reqBody.put("temperature", 0.3);
                JSONArray messages = new JSONArray();
                JSONObject uMsg = new JSONObject();
                uMsg.put("role", "user");
                uMsg.put("content", prompt);
                messages.put(uMsg);
                reqBody.put("messages", messages);

                URL url = new URL(apiUrl.trim().isEmpty() ? DEFAULT_GAPGPT_URL : apiUrl.trim());
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(7000);
                conn.setReadTimeout(9000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(reqBody.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    JSONObject respJson = new JSONObject(sb.toString());
                    String text = respJson.getJSONArray("choices").getJSONObject(0)
                            .getJSONObject("message").getString("content").trim();
                    if (!text.isEmpty()) {
                        mainHandler.post(() -> cb.onTextReady(text));
                        return;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            mainHandler.post(() -> cb.onTextReady(fallbackBody));
        });
    }

    public int getActiveHour() {
        if (demoUseSimHour) return Math.max(0, Math.min(23, demoSimHour));
        return PersianCalendarHelper.nowTehran().get(Calendar.HOUR_OF_DAY);
    }

    public int getMinPctForHour(int hour) {
        return hourlyMinPct[Math.max(0, Math.min(23, hour))];
    }

    public int getTargetPctForHour(int hour) {
        return hourlyTargetPct[Math.max(0, Math.min(23, hour))];
    }

    public float getConsumptionPctForHour(int hour) {
        int dow = getTodayPersianDow();
        int h = Math.max(0, Math.min(23, hour));
        float mult = (isHoliday || isSpecialDate(getTodayDateKey())) ? 1.35f : 1.0f;
        if (spikeBoostActive) mult = Math.min(1.55f, mult * 1.20f);
        return emaConsumptionPct[dow][h] * mult;
    }

    public boolean isWaterCutAt(int hour) {
        return waterCutHours[Math.max(0, Math.min(23, hour))];
    }

    public boolean isPowerCutAt(int hour) {
        return powerCutHours[Math.max(0, Math.min(23, hour))];
    }

    public String getPhaseNameForHour(int hour) {
        if (isPowerCutAt(hour)) return "قطعی برق (پمپ و مصرف متوقف)";
        if (isWaterCutAt(hour)) {
            int mins = getProbeIntervalMinutes(hour);
            return "قطعی آب (تست فلومتر هر " + mins + " دقیقه)";
        }
        int next1 = (hour + 1) % 24;
        int next2 = (hour + 2) % 24;
        if (isWaterCutAt(next1) || isWaterCutAt(next2) || isPowerCutAt(next1) || isPowerCutAt(next2)) {
            return "پیش‌پُرکردن هوشمند قبل از قطعی";
        }
        return "عادی (تأمین پایدار آب و برق)";
    }

    /**
     * Calls GapGPT (OpenAI-compatible /v1/chat/completions) to optimize the 24h
     * schedule based on 7x24 EMA consumption, calendar special-day status,
     * water cut-offs, and power outages.
     */
    public void analyzeWithGapGptAsync(AiCallback callback) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            lastApiFailed = true;
            recomputeLocalSchedule();
            mainHandler.post(() -> callback.onError("کلید API گپ‌جی‌پی‌تی وارد نشده است؛ برنامه با الگوریتم محلی EMA (۷×۲۴) به‌روز شد."));
            return;
        }

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                AppSettings settings = new SettingsStorage(appContext).load();
                double totalLiters = settings.computeTotalLiters();
                int dow = getTodayPersianDow();
                String todayKey = getTodayDateKey();

                JSONObject systemData = new JSONObject();
                systemData.put("tank_capacity_liters", Math.round(totalLiters));
                systemData.put("day_of_week_fa", getPersianDayName(dow));
                systemData.put("today_date", todayKey);
                systemData.put("is_holiday_or_special_day", isTodayHolidayOrSpecial());
                systemData.put("spike_detected", spikeBoostActive);
                systemData.put("water_cutoff_schedule", waterCutText);
                systemData.put("power_outage_input", powerCutText);
                JSONArray consArr = new JSONArray();
                for (int i = 0; i < 24; i++) consArr.put(Math.round(getConsumptionPctForHour(i)));
                systemData.put("ema_hourly_consumption_pct", consArr);

                String prompt = "You are an industrial water tank control AI. Analyze this 24h EMA telemetry & outage profile: "
                        + systemData.toString()
                        + "\nRules: During power outage, pump cannot run. Before power or water outage, pre-fill tank to 90-95% so it never empties. "
                        + "On holidays, Thursdays/Fridays, special calendar days, or consumption spikes, raise minimum safety floor. Return ONLY valid JSON with keys: "
                        + "\"hourly_min_pct\" (24 ints 20..85), \"hourly_target_pct\" (24 ints 80..98), \"summary_fa\" (2 concise Persian sentences explaining the plan).";

                JSONObject reqBody = new JSONObject();
                reqBody.put("model", apiModel.trim().isEmpty() ? DEFAULT_MODEL : apiModel.trim());
                reqBody.put("temperature", 0.2);

                JSONArray messages = new JSONArray();
                JSONObject userMsg = new JSONObject();
                userMsg.put("role", "user");
                userMsg.put("content", prompt);
                messages.put(userMsg);
                reqBody.put("messages", messages);

                URL url = new URL(apiUrl.trim().isEmpty() ? DEFAULT_GAPGPT_URL : apiUrl.trim());
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(25000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(reqBody.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                BufferedReader br = new BufferedReader(new InputStreamReader(
                        code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream(),
                        StandardCharsets.UTF_8));
                StringBuilder respSb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) respSb.append(line);
                br.close();

                if (code < 200 || code >= 300) {
                    throw new RuntimeException("HTTP " + code + ": " + respSb);
                }

                JSONObject respJson = new JSONObject(respSb.toString());
                String content = respJson.getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content");

                int sIdx = content.indexOf('{');
                int eIdx = content.lastIndexOf('}');
                if (sIdx >= 0 && eIdx > sIdx) {
                    content = content.substring(sIdx, eIdx + 1);
                }

                JSONObject plan = new JSONObject(content);
                JSONArray aMin = plan.getJSONArray("hourly_min_pct");
                JSONArray aTgt = plan.getJSONArray("hourly_target_pct");
                for (int i = 0; i < 24 && i < aMin.length() && i < aTgt.length(); i++) {
                    hourlyMinPct[i] = Math.max(20, Math.min(88, aMin.getInt(i)));
                    hourlyTargetPct[i] = Math.max(hourlyMinPct[i] + 5, Math.min(98, aTgt.getInt(i)));
                }
                aiSummary = plan.optString("summary_fa", "برنامه ۲۴ ساعته توسط هوش مصنوعی گپ‌جی‌پی‌تی بهینه‌سازی شد.");
                lastApiFailed = false;
                save();

                String finalSummary = aiSummary;
                mainHandler.post(() -> callback.onSuccess(finalSummary));
            } catch (Exception ex) {
                lastApiFailed = true;
                recomputeLocalSchedule();
                String msg = "خطا در ارتباط با API (" + ex.getMessage() + ")؛ الگوریتم محلی EMA (۷×۲۴) فعال ماند.";
                mainHandler.post(() -> callback.onError(msg));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    // ---- Getters & Setters ----
    public boolean isAiEnabled() { return aiEnabled; }
    public void setAiEnabled(boolean enabled) { this.aiEnabled = enabled; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String key) { this.apiKey = key != null ? key.trim() : ""; }

    public String getApiModel() { return apiModel; }
    public void setApiModel(String model) { this.apiModel = model != null ? model.trim() : DEFAULT_MODEL; }

    public String getApiUrl() { return apiUrl; }
    public void setApiUrl(String url) { this.apiUrl = url != null ? url.trim() : DEFAULT_GAPGPT_URL; }

    public boolean isHoliday() { return isHoliday; }
    public void setHoliday(boolean holiday) { this.isHoliday = holiday; }

    public String getWaterCutText() { return waterCutText; }
    public void setWaterCutText(String text) { this.waterCutText = text != null ? text.trim() : ""; }

    public String getPowerCutText() { return powerCutText; }
    public void setPowerCutText(String text) { this.powerCutText = text != null ? text.trim() : ""; }

    public String getAiSummary() { return aiSummary; }

    public int getDemoSimHour() { return demoSimHour; }
    public void setDemoSimHour(int hour) { this.demoSimHour = Math.max(0, Math.min(23, hour)); }

    public int getDemoSimMinute() { return demoSimMinute; }
    public void setDemoSimMinute(int minute) { this.demoSimMinute = Math.max(0, Math.min(59, minute)); }

    public int getDemoTimeSpeedMinPerSec() { return demoTimeSpeedMinPerSec; }
    public void setDemoTimeSpeedMinPerSec(int minPerSec) { this.demoTimeSpeedMinPerSec = Math.max(1, Math.min(30, minPerSec)); }

    public float getDemoConsumptionMult() { return demoConsumptionMult; }
    public void setDemoConsumptionMult(float mult) { this.demoConsumptionMult = Math.max(0.3f, Math.min(3.0f, mult)); }

    public boolean isIntakeSensorEnabled() { return intakeSensorEnabled; }
    public void setIntakeSensorEnabled(boolean enabled) { this.intakeSensorEnabled = enabled; }

    public boolean isDemoUseSimHour() { return demoUseSimHour; }
    public void setDemoUseSimHour(boolean use) { this.demoUseSimHour = use; }
}
