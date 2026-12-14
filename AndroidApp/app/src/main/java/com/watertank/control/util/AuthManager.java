package com.watertank.control.util;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Manages Admin vs. Read-Only User mode.
 * - Master Password is hardcoded in code only ("9124973988") and works under any condition.
 * - 4-digit Admin PIN defaults to "1111" and can be changed in Settings by Admin.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class AuthManager {

    private static final String PREFS_NAME = "water_tank_auth_prefs";
    private static final String KEY_ADMIN_PIN = "admin_pin_4digit";
    private static final String DEFAULT_ADMIN_PIN = "1111";

    // Master password: only changeable in source code
    private static final String MASTER_PASSWORD = "9124973988";

    private static volatile AuthManager INSTANCE;
    private final SharedPreferences prefs;
    private boolean adminSession = false;
    private boolean masterSession = false;

    private AuthManager(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static AuthManager getInstance(Context ctx) {
        if (INSTANCE == null) {
            synchronized (AuthManager.class) {
                if (INSTANCE == null) INSTANCE = new AuthManager(ctx);
            }
        }
        return INSTANCE;
    }

    public boolean isAdmin() {
        return adminSession;
    }

    public boolean isMasterAdmin() {
        return adminSession && masterSession;
    }

    public void setAdmin(boolean admin) {
        this.adminSession = admin;
        if (!admin) this.masterSession = false;
    }

    public boolean loginWithPassword(String input) {
        if (input == null) {
            setAdmin(false);
            return false;
        }
        String trimmed = input.trim();
        if (MASTER_PASSWORD.equals(trimmed)) {
            this.adminSession = true;
            this.masterSession = true;
            return true;
        }
        String savedPin = prefs.getString(KEY_ADMIN_PIN, DEFAULT_ADMIN_PIN);
        if (savedPin.equals(trimmed)) {
            this.adminSession = true;
            this.masterSession = false;
            return true;
        }
        setAdmin(false);
        return false;
    }

    public boolean verifyPassword(String input) {
        if (input == null) return false;
        String trimmed = input.trim();
        if (MASTER_PASSWORD.equals(trimmed)) {
            return true;
        }
        String savedPin = prefs.getString(KEY_ADMIN_PIN, DEFAULT_ADMIN_PIN);
        return savedPin.equals(trimmed);
    }

    public boolean changeAdminPin(String newPin) {
        if (newPin == null) return false;
        String trimmed = newPin.trim();
        if (!trimmed.matches("\\d{4}")) {
            return false;
        }
        prefs.edit().putString(KEY_ADMIN_PIN, trimmed).apply();
        return true;
    }
}
