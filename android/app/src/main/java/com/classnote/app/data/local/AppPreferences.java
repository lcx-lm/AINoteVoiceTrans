package com.classnote.app.data.local;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Base64;

import com.classnote.app.model.AuthData;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;

public class AppPreferences {

    public static final String DEFAULT_SERVER_URL = "http://10.0.2.2:8080";
    public static final String DEFAULT_DEVICE_SERVER_URL = "http://127.0.0.1:8080";

    private static final String PREFS_NAME = "classnote_prefs";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_ACCESS_TOKEN = "access_token";
    private static final String KEY_REFRESH_TOKEN = "refresh_token";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_STUDENT_ID = "student_id";
    private static final String KEY_COLLEGE = "college";
    private static final String KEY_REAL_NAME = "real_name";
    private static final String KEY_PHONE = "phone";
    private static final String KEY_GENDER = "gender";
    private static final String KEY_DARK_MODE = "dark_mode";
    private static final String KEY_THEME_MODE = "theme_mode";

    public static final int THEME_FOLLOW_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    private final SharedPreferences preferences;

    public AppPreferences(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getServerUrl() {
        String stored = preferences.getString(KEY_SERVER_URL, defaultServerUrl());
        String normalized = normalizeServerUrl(stored);
        if (!isEmulator() && DEFAULT_SERVER_URL.equals(normalized)) {
            return DEFAULT_DEVICE_SERVER_URL;
        }
        return normalized;
    }

    public void setServerUrl(String serverUrl) {
        String normalized = normalizeServerUrl(serverUrl);
        if (!isEmulator() && DEFAULT_SERVER_URL.equals(normalized)) {
            normalized = DEFAULT_DEVICE_SERVER_URL;
        }
        preferences.edit().putString(KEY_SERVER_URL, normalized).apply();
    }

    private static boolean isEmulator() {
        String fingerprint = android.os.Build.FINGERPRINT == null ? "" : android.os.Build.FINGERPRINT;
        String model = android.os.Build.MODEL == null ? "" : android.os.Build.MODEL;
        String hardware = android.os.Build.HARDWARE == null ? "" : android.os.Build.HARDWARE;
        String product = android.os.Build.PRODUCT == null ? "" : android.os.Build.PRODUCT;
        return fingerprint.startsWith("generic")
                || fingerprint.contains("generic")
                || fingerprint.contains("emulator")
                || model.contains("Emulator")
                || model.contains("sdk_gphone")
                || hardware.contains("goldfish")
                || hardware.contains("ranchu")
                || product.contains("sdk_gphone");
    }

    private static String defaultServerUrl() {
        return isEmulator() ? DEFAULT_SERVER_URL : DEFAULT_DEVICE_SERVER_URL;
    }

    public void saveSession(AuthData authData) {
        SharedPreferences.Editor editor = preferences.edit();
        editor.putString(KEY_ACCESS_TOKEN, authData.getAccessToken());
        editor.putString(KEY_REFRESH_TOKEN, authData.getRefreshToken());
        if (authData.getUser() != null) {
            editor.putString(KEY_USER_ID, authData.getUser().getId());
            editor.putString(KEY_USERNAME, authData.getUser().getUsername());
            editor.putString(KEY_STUDENT_ID, authData.getUser().getStudentId() == null
                    ? "" : authData.getUser().getStudentId());
            editor.putString(KEY_COLLEGE, authData.getUser().getCollege() == null
                    ? "" : authData.getUser().getCollege());
            editor.putString(KEY_REAL_NAME, authData.getUser().getRealName() == null
                    ? "" : authData.getUser().getRealName());
            editor.putString(KEY_PHONE, authData.getUser().getPhone() == null
                    ? "" : authData.getUser().getPhone());
            editor.putString(KEY_GENDER, authData.getUser().getGender() == null
                    ? "" : authData.getUser().getGender());
        }
        editor.apply();
    }

    public void clearSession() {
        preferences.edit()
                .remove(KEY_ACCESS_TOKEN)
                .remove(KEY_REFRESH_TOKEN)
                .remove(KEY_USER_ID)
                .remove(KEY_USERNAME)
                .apply();
    }

    public int getThemeMode() {
        if (!preferences.contains(KEY_THEME_MODE) && preferences.contains(KEY_DARK_MODE)) {
            return preferences.getBoolean(KEY_DARK_MODE, false) ? THEME_DARK : THEME_LIGHT;
        }
        //默认是浅色模式（之前默认跟随系统，避免系统为深色时开箱即黑）
        return preferences.getInt(KEY_THEME_MODE, THEME_LIGHT);
    }

    public void setThemeMode(int mode) {
        preferences.edit().putInt(KEY_THEME_MODE, mode).apply();
    }

    public String getAccessToken() {
        return preferences.getString(KEY_ACCESS_TOKEN, "");
    }

    public String getRefreshToken() {
        return preferences.getString(KEY_REFRESH_TOKEN, "");
    }

    public String getUserId() {
        return preferences.getString(KEY_USER_ID, "");
    }

    public String getStudentId() {
        String value = preferences.getString(KEY_STUDENT_ID, "");
        return value == null ? "" : value;
    }

    public String getCollege() {
        String value = preferences.getString(KEY_COLLEGE, "");
        return value == null ? "" : value;
    }

    public String getRealName() {
        String value = preferences.getString(KEY_REAL_NAME, "");
        return value == null ? "" : value;
    }

    public String getPhone() {
        String value = preferences.getString(KEY_PHONE, "");
        return value == null ? "" : value;
    }

    public String getGender() {
        String value = preferences.getString(KEY_GENDER, "");
        return value == null ? "" : value;
    }

    /** 资料修改后同步本地缓存。 */
    public void updateProfile(String username, String realName, String studentId, String college,
                              String phone, String gender) {
        preferences.edit()
                .putString(KEY_USERNAME, username == null ? "" : username)
                .putString(KEY_REAL_NAME, realName == null ? "" : realName)
                .putString(KEY_STUDENT_ID, studentId == null ? "" : studentId)
                .putString(KEY_COLLEGE, college == null ? "" : college)
                .putString(KEY_PHONE, phone == null ? "" : phone)
                .putString(KEY_GENDER, gender == null ? "" : gender)
                .apply();
    }

    public String getUsername() {
        return preferences.getString(KEY_USERNAME, "");
    }

    public boolean isLoggedIn() {
        return !TextUtils.isEmpty(getAccessToken());
    }

    /** 判断 access token 是否已过期（读取 JWT 载荷中的 exp，留 30 秒余量）。 */
    public boolean isAccessTokenExpired() {
        String token = getAccessToken();
        if (TextUtils.isEmpty(token)) {
            return true;
        }
        String[] parts = token.split("\\.");
        if (parts.length < 2) {
            return false;
        }
        try {
            byte[] decoded = Base64.decode(parts[1],
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            JsonElement element = JsonParser.parseString(new String(decoded, StandardCharsets.UTF_8));
            if (!element.isJsonObject()) {
                return false;
            }
            JsonObject payload = element.getAsJsonObject();
            JsonElement expElement = payload.get("exp");
            if (expElement == null || !expElement.isJsonPrimitive()) {
                return false;
            }
            long expMs = expElement.getAsLong() * 1000L;
            return expMs <= System.currentTimeMillis() + 30_000L;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static String normalizeServerUrl(String serverUrl) {
        String value = serverUrl == null ? "" : serverUrl.trim();
        if (value.isEmpty()) {
            return defaultServerUrl();
        }
        if (!value.startsWith("http://") && !value.startsWith("https://")) {
            value = "http://" + value;
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
