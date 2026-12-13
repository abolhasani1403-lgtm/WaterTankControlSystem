package com.watertank.control.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.watertank.control.model.AppSettings;
import com.watertank.control.util.SettingsStorage;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 24-hour Mass-Balance + Water/Power Outage + GapGPT AI Schedule Manager.
 * Learns hourly consumption & water cut-off patterns, accounts for overlapping
 * power outages, and optionally optimizes the 24h thresholds via GapGPT API.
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
    private static final String KEY_CONSUMPTION = "hourly_consumption_json";
    private static final String KEY_AI_SUMMARY = "ai_summary";
    private static final String KEY_DEMO_SIM_HOUR = "demo_sim_hour";
    private static final String KEY_DEMO_USE_SIM_HOUR = "demo_use_sim_hour";

    public static final String DEFAULT_GAPGPT_URL = "https://api.gapgpt.app/v1/chat/completions";
    public static final String DEFAULT_MODEL = "gpt-4o-mini";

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
    private String aiSummary = "برنامه بر اساس الگوریتم محلی (تعادل جرم + پیش‌پُرکردن قبل از قطعی آب و برق) تنظیم شده است.";

    private final int[] hourlyMinPct = new int[24];
    private final int[] hourlyTargetPct = new int[24];
    private final float[] hourlyConsumptionPct = new float[24];
    private final boolean[] waterCutHours = new boolean[24];
    private final boolean[] powerCutHours = new boolean[24];

    private int demoSimHour = 13;
    private boolean demoUseSimHour = true;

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
        demoSimHour = prefs.getInt(KEY_DEMO_SIM_HOUR, 13);
        demoUseSimHour = prefs.getBoolean(KEY_DEMO_USE_SIM_HOUR, true);

        // Default realistic hourly consumption (% of tank per hour)
        float[] defaultCons = {
            2f, 1.5f, 1.5f, 1.5f, 2f, 3f, 5f, 7f,
            8f, 7f, 6f, 7f, 9f, 10f, 8f, 7f,
            8f, 9f, 10f, 11f, 10f, 8f, 5f, 3f
        };
        System.arraycopy(defaultCons, 0, hourlyConsumptionPct, 0, 24);

        try {
            String consJson = prefs.getString(KEY_CONSUMPTION, null);
            if (consJson != null) {
                JSONArray arr = new JSONArray(consJson);
                for (int i = 0; i < 24 && i < arr.length(); i++) {
                    hourlyConsumptionPct[i] = (float) arr.getDouble(i);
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
        e.putInt(KEY_DEMO_SIM_HOUR, demoSimHour);
        e.putBoolean(KEY_DEMO_USE_SIM_HOUR, demoUseSimHour);

        try {
            JSONArray aMin = new JSONArray();
            JSONArray aTgt = new JSONArray();
            JSONArray aCons = new JSONArray();
            for (int i = 0; i < 24; i++) {
                aMin.put(hourlyMinPct[i]);
                aTgt.put(hourlyTargetPct[i]);
                aCons.put((double) hourlyConsumptionPct[i]);
            }
            e.putString(KEY_HOURLY_MIN, aMin.toString());
            e.putString(KEY_HOURLY_TARGET, aTgt.toString());
            e.putString(KEY_CONSUMPTION, aCons.toString());
        } catch (Exception ignored) {}
        e.apply();
    }

    /**
     * Parses ranges like "16-21" or "14-16, 22-23" or text containing numbers.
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

    /**
     * Local Mass-Balance + Outage Overlap Engine.
     * Ensures tank is pre-filled BEFORE any power cut or water cut, and raises
     * safety floor when consumption is high (e.g. Fridays/holidays).
     */
    public void recomputeLocalSchedule() {
        parseHourRanges(waterCutText, waterCutHours);
        parseHourRanges(powerCutText, powerCutHours);

        AppSettings settings = new SettingsStorage(appContext).load();
        int baseLow = Math.max(20, Math.min(70, settings.lowLevelPct));
        int baseHigh = Math.max(baseLow + 10, Math.min(98, settings.highLevelPct));
        float holidayMult = isHoliday ? 1.35f : 1.0f;

        for (int h = 0; h < 24; h++) {
            float consHere = hourlyConsumptionPct[h] * holidayMult;

            // Look ahead up to 6 hours for upcoming water or power outage
            boolean outageSoon = false;
            float neededBufferPct = 0f;
            for (int offset = 1; offset <= 6; offset++) {
                int fh = (h + offset) % 24;
                if (waterCutHours[fh] || powerCutHours[fh]) {
                    if (offset <= 2) outageSoon = true;
                    if (waterCutHours[fh] && !powerCutHours[fh]) {
                        // During water cut (with power on), building consumes water
                        neededBufferPct += hourlyConsumptionPct[fh] * holidayMult;
                    }
                }
            }

            if (outageSoon || neededBufferPct >= 20f) {
                // Pre-fill / Pre-charge window: keep tank near maximum capacity
                int safeFloor = Math.min(85, Math.max(baseLow + 25, Math.round(35f + neededBufferPct)));
                hourlyMinPct[h] = Math.max(baseLow, safeFloor);
                hourlyTargetPct[h] = Math.max(baseHigh, 95);
            } else {
                // Normal supply window: adjust floor by current consumption rate
                int consBoost = Math.round(consHere * 1.5f);
                hourlyMinPct[h] = Math.min(baseHigh - 10, baseLow + consBoost);
                hourlyTargetPct[h] = baseHigh;
            }
        }
        save();
    }

    public int getActiveHour() {
        if (demoUseSimHour) return Math.max(0, Math.min(23, demoSimHour));
        return Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
    }

    public int getMinPctForHour(int hour) {
        return hourlyMinPct[Math.max(0, Math.min(23, hour))];
    }

    public int getTargetPctForHour(int hour) {
        return hourlyTargetPct[Math.max(0, Math.min(23, hour))];
    }

    public float getConsumptionPctForHour(int hour) {
        float mult = isHoliday ? 1.35f : 1.0f;
        return hourlyConsumptionPct[Math.max(0, Math.min(23, hour))] * mult;
    }

    public boolean isWaterCutAt(int hour) {
        return waterCutHours[Math.max(0, Math.min(23, hour))];
    }

    public boolean isPowerCutAt(int hour) {
        return powerCutHours[Math.max(0, Math.min(23, hour))];
    }

    public String getPhaseNameForHour(int hour) {
        if (isPowerCutAt(hour)) return "قطعی برق (پمپ و مصرف متوقف)";
        if (isWaterCutAt(hour)) return "بازه قطعی آب (تست دوره‌ای فلومتر)";
        int next1 = (hour + 1) % 24;
        int next2 = (hour + 2) % 24;
        if (isWaterCutAt(next1) || isWaterCutAt(next2) || isPowerCutAt(next1) || isPowerCutAt(next2)) {
            return "پیش‌پُرکردن هوشمند قبل از قطعی";
        }
        return "عادی (تأمین پایدار آب و برق)";
    }

    /**
     * Calls GapGPT (OpenAI-compatible /v1/chat/completions) to optimize the 24h
     * schedule based on consumption, water cut-offs, power outages, and holiday flag.
     */
    public void analyzeWithGapGptAsync(AiCallback callback) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            recomputeLocalSchedule();
            mainHandler.post(() -> callback.onError("کلید API گپ‌جی‌پی‌تی وارد نشده است؛ برنامه با الگوریتم محلی به‌روز شد."));
            return;
        }

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                AppSettings settings = new SettingsStorage(appContext).load();
                double totalLiters = settings.computeTotalLiters();

                JSONObject systemData = new JSONObject();
                systemData.put("tank_capacity_liters", Math.round(totalLiters));
                systemData.put("is_holiday_or_friday", isHoliday);
                systemData.put("water_cutoff_schedule", waterCutText);
                systemData.put("power_outage_input", powerCutText);
                JSONArray consArr = new JSONArray();
                for (int i = 0; i < 24; i++) consArr.put(Math.round(getConsumptionPctForHour(i)));
                systemData.put("hourly_consumption_pct", consArr);

                String prompt = "You are an industrial water tank control AI. Analyze this 24h telemetry & outage profile: "
                        + systemData.toString()
                        + "\nRules: During power outage, pump cannot run. Before power or water outage, pre-fill tank to 90-95% so it never empties. "
                        + "On holidays/high consumption, raise minimum safety floor. Return ONLY valid JSON with keys: "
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

                // Extract JSON block if wrapped in markdown fences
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
                save();

                String finalSummary = aiSummary;
                mainHandler.post(() -> callback.onSuccess(finalSummary));
            } catch (Exception ex) {
                recomputeLocalSchedule();
                String msg = "خطا در ارتباط با API (" + ex.getMessage() + ")؛ الگوریتم محلی فعال ماند.";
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

    public boolean isDemoUseSimHour() { return demoUseSimHour; }
    public void setDemoUseSimHour(boolean use) { this.demoUseSimHour = use; }
}
