package com.watertank.control.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.watertank.control.R;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sends staged water-outage alerts to:
 * 1) Iranian messenger Bale (tapi.bale.ai) group/channel for all 10 residential units
 * 2) Local Android Notification on manager's phone (works offline)
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class BaleNotificationManager {

    private static final String PREFS = "bale_alert_prefs";
    private static final String KEY_BALE_ENABLED = "bale_enabled";
    private static final String KEY_BALE_TOKEN = "bale_token";
    private static final String KEY_BALE_CHAT_ID = "bale_chat_id";
    private static final String KEY_PHONE_NOTIFY = "phone_notify";
    private static final String CHANNEL_ID = "water_tank_depletion";

    public interface SendCallback {
        void onResult(boolean ok, String detail);
    }

    private static volatile BaleNotificationManager INSTANCE;
    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean baleEnabled = false;
    private String baleToken = "";
    private String baleChatId = "";
    private boolean phoneNotifyEnabled = true;
    private int notifyIdSeq = 200;

    private BaleNotificationManager(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
        ensureChannel();
    }

    public static BaleNotificationManager getInstance(Context ctx) {
        if (INSTANCE == null) {
            synchronized (BaleNotificationManager.class) {
                if (INSTANCE == null) INSTANCE = new BaleNotificationManager(ctx);
            }
        }
        return INSTANCE;
    }

    public void load() {
        baleEnabled = prefs.getBoolean(KEY_BALE_ENABLED, false);
        baleToken = prefs.getString(KEY_BALE_TOKEN, "");
        baleChatId = prefs.getString(KEY_BALE_CHAT_ID, "");
        phoneNotifyEnabled = prefs.getBoolean(KEY_PHONE_NOTIFY, true);
    }

    public void save() {
        prefs.edit()
                .putBoolean(KEY_BALE_ENABLED, baleEnabled)
                .putString(KEY_BALE_TOKEN, baleToken)
                .putString(KEY_BALE_CHAT_ID, baleChatId)
                .putBoolean(KEY_PHONE_NOTIFY, phoneNotifyEnabled)
                .apply();
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "هشدارهای سطح مخزن و قطعی آب",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("اطلاع‌رسانی مراحل افت آب مخزن به ساکنین و مدیر");
                nm.createNotificationChannel(ch);
            }
        }
    }

    public void sendAlert(String title, String messageFa, SendCallback cb) {
        if (phoneNotifyEnabled) {
            showLocalNotification(title, messageFa);
        }
        if (!baleEnabled || baleToken.trim().isEmpty() || baleChatId.trim().isEmpty()) {
            if (cb != null) {
                mainHandler.post(() -> cb.onResult(false,
                        phoneNotifyEnabled ? "نوتیفیکیشن گوشی ارسال شد (بله غیرفعال یا بدون توکن است)" : "هشدار غیرفعال است"));
            }
            return;
        }
        sendToBaleAsync(title + "\n\n" + messageFa, cb);
    }

    private void showLocalNotification(String title, String body) {
        try {
            NotificationManager nm = (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    ? new Notification.Builder(appContext, CHANNEL_ID)
                    : new Notification.Builder(appContext);

            builder.setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new Notification.BigTextStyle().bigText(body))
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setAutoCancel(true);

            nm.notify(notifyIdSeq++, builder.build());
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {}
    }

    public void sendToBaleAsync(String text, SendCallback cb) {
        final String token = baleToken.trim();
        final String chatId = baleChatId.trim();
        if (token.isEmpty() || chatId.isEmpty()) {
            if (cb != null) mainHandler.post(() -> cb.onResult(false, "توکن ربات یا آیدی گروه بله وارد نشده است"));
            return;
        }
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL("https://tapi.bale.ai/bot" + token + "/sendMessage");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(15000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");

                JSONObject payload = new JSONObject();
                payload.put("chat_id", chatId);
                payload.put("text", text);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                BufferedReader br = new BufferedReader(new InputStreamReader(
                        code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream(),
                        StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                boolean ok = (code >= 200 && code < 300);
                String msg = ok ? "پیام با موفقیت به گروه بله ارسال شد" : ("خطای بله HTTP " + code + ": " + sb);
                if (cb != null) mainHandler.post(() -> cb.onResult(ok, msg));
            } catch (Exception ex) {
                if (cb != null) mainHandler.post(() -> cb.onResult(false, "خطا در اتصال به بله: " + ex.getMessage()));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    // Getters & Setters
    public boolean isBaleEnabled() { return baleEnabled; }
    public void setBaleEnabled(boolean enabled) { this.baleEnabled = enabled; }

    public String getBaleToken() { return baleToken; }
    public void setBaleToken(String token) { this.baleToken = token != null ? token.trim() : ""; }

    public String getBaleChatId() { return baleChatId; }
    public void setBaleChatId(String chatId) { this.baleChatId = chatId != null ? chatId.trim() : ""; }

    public boolean isPhoneNotifyEnabled() { return phoneNotifyEnabled; }
    public void setPhoneNotifyEnabled(boolean enabled) { this.phoneNotifyEnabled = enabled; }
}
