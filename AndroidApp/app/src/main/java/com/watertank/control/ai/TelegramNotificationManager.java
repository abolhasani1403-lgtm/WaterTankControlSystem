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
 * 1) Telegram group/channel for all 10 residential units (supports optional Proxy / Cloudflare Worker base URL)
 * 2) Local Android Notification on manager's phone (works offline)
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class TelegramNotificationManager {

    private static final String PREFS = "telegram_alert_prefs";
    private static final String KEY_TG_ENABLED = "tg_enabled";
    private static final String KEY_TG_TOKEN = "tg_token";
    private static final String KEY_TG_CHAT_ID = "tg_chat_id";
    private static final String KEY_TG_PROXY = "tg_proxy_url";
    private static final String KEY_PHONE_NOTIFY = "phone_notify";
    private static final String CHANNEL_ID = "water_tank_depletion";
    public static final String DEFAULT_TG_BASE = "https://api.telegram.org";

    public interface SendCallback {
        void onResult(boolean ok, String detail);
    }

    private static volatile TelegramNotificationManager INSTANCE;
    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean telegramEnabled = false;
    private String botToken = "";
    private String chatId = "";
    private String proxyBaseUrl = "";
    private boolean phoneNotifyEnabled = true;
    private int notifyIdSeq = 300;

    private TelegramNotificationManager(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
        ensureChannel();
    }

    public static TelegramNotificationManager getInstance(Context ctx) {
        if (INSTANCE == null) {
            synchronized (TelegramNotificationManager.class) {
                if (INSTANCE == null) INSTANCE = new TelegramNotificationManager(ctx);
            }
        }
        return INSTANCE;
    }

    public void load() {
        telegramEnabled = prefs.getBoolean(KEY_TG_ENABLED, false);
        botToken = prefs.getString(KEY_TG_TOKEN, "");
        chatId = prefs.getString(KEY_TG_CHAT_ID, "");
        proxyBaseUrl = prefs.getString(KEY_TG_PROXY, "");
        phoneNotifyEnabled = prefs.getBoolean(KEY_PHONE_NOTIFY, true);
    }

    public void save() {
        prefs.edit()
                .putBoolean(KEY_TG_ENABLED, telegramEnabled)
                .putString(KEY_TG_TOKEN, botToken)
                .putString(KEY_TG_CHAT_ID, chatId)
                .putString(KEY_TG_PROXY, proxyBaseUrl)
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
                ch.enableVibration(true);
                ch.enableLights(true);
                nm.createNotificationChannel(ch);
            }
        }
    }

    public void sendAlert(String title, String messageFa, SendCallback cb) {
        sendAlert(title, messageFa, true, cb);
    }

    public void sendAlert(String title, String messageFa, boolean sendToTelegram, SendCallback cb) {
        if (phoneNotifyEnabled) {
            showLocalNotification(title, messageFa);
        }
        if (!sendToTelegram) {
            if (cb != null) {
                mainHandler.post(() -> cb.onResult(true, "هشدار مدیریتی روی گوشی نمایش داده شد"));
            }
            return;
        }
        if (!telegramEnabled || botToken.trim().isEmpty() || chatId.trim().isEmpty()) {
            if (cb != null) {
                mainHandler.post(() -> cb.onResult(false,
                        phoneNotifyEnabled ? "نوتیفیکیشن گوشی ارسال شد (تلگرام غیرفعال یا بدون توکن است)" : "هشدار غیرفعال است"));
            }
            return;
        }
        sendToTelegramAsync(title + "\n\n" + messageFa, cb);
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
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setDefaults(Notification.DEFAULT_ALL)
                    .setAutoCancel(true);

            nm.notify(notifyIdSeq++, builder.build());
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {}
    }

    public void sendToTelegramAsync(String text, SendCallback cb) {
        final String token = botToken.trim();
        final String targetChatId = chatId.trim();
        if (token.isEmpty() || targetChatId.isEmpty()) {
            if (cb != null) mainHandler.post(() -> cb.onResult(false, "توکن ربات یا آیدی گروه تلگرام وارد نشده است"));
            return;
        }
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String base = (proxyBaseUrl != null && !proxyBaseUrl.trim().isEmpty())
                        ? proxyBaseUrl.trim()
                        : DEFAULT_TG_BASE;
                while (base.endsWith("/")) {
                    base = base.substring(0, base.length() - 1);
                }
                if (!base.startsWith("http://") && !base.startsWith("https://")) {
                    base = "https://" + base;
                }

                URL url = new URL(base + "/bot" + token + "/sendMessage");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(15000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");

                JSONObject payload = new JSONObject();
                payload.put("chat_id", targetChatId);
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
                String msg = ok ? "پیام با موفقیت به گروه تلگرام ارسال شد" : ("خطای تلگرام HTTP " + code + ": " + sb);
                if (cb != null) mainHandler.post(() -> cb.onResult(ok, msg));
            } catch (Exception ex) {
                if (cb != null) mainHandler.post(() -> cb.onResult(false, "خطا در اتصال به تلگرام: " + ex.getMessage()));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    // Getters & Setters
    public boolean isTelegramEnabled() { return telegramEnabled; }
    public void setTelegramEnabled(boolean enabled) { this.telegramEnabled = enabled; }

    public String getBotToken() { return botToken; }
    public void setBotToken(String token) { this.botToken = token != null ? token.trim() : ""; }

    public String getChatId() { return chatId; }
    public void setChatId(String chatId) { this.chatId = chatId != null ? chatId.trim() : ""; }

    public String getProxyBaseUrl() { return proxyBaseUrl; }
    public void setProxyBaseUrl(String proxyUrl) { this.proxyBaseUrl = proxyUrl != null ? proxyUrl.trim() : ""; }

    public boolean isPhoneNotifyEnabled() { return phoneNotifyEnabled; }
    public void setPhoneNotifyEnabled(boolean enabled) { this.phoneNotifyEnabled = enabled; }
}
