package com.classnote.app.ui.settings;

import android.app.Dialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import com.classnote.app.R;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.classnote.app.data.local.AppPreferences;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.model.AiConfigData;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.auth.LoginActivity;
import com.classnote.app.util.AppExecutors;

import java.util.List;

public class SettingsActivity extends AppCompatActivity {

    private AppPreferences preferences;
    private LectureRepository repository;
    private TextView tvStatNotes;
    private TextView tvStatFav;
    private TextView tvStatCollections;
    private TextView tvSettingsDuration;
    private TextView tvSettingsAiSummary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        preferences = new AppPreferences(this);
        repository = LectureRepository.get(this);

        ImageButton btnBack = findViewById(R.id.btnSettingsBack);
        ImageButton btnGear = findViewById(R.id.btnSettingsGear);
        TextView tvUsername = findViewById(R.id.tvSettingsUsername);
        TextView tvServer = findViewById(R.id.tvSettingsServer);
        TextView tvAccount = findViewById(R.id.tvSettingsAccount);
        tvStatNotes = findViewById(R.id.tvStatNotes);
        tvStatFav = findViewById(R.id.tvStatFav);
        tvStatCollections = findViewById(R.id.tvStatCollections);
        tvSettingsDuration = findViewById(R.id.tvSettingsDuration);
        tvSettingsAiSummary = findViewById(R.id.tvSettingsAiSummary);

        btnBack.setOnClickListener(v -> finish());
        btnGear.setOnClickListener(v -> showSettingsSheet());
        findViewById(R.id.rowAiConfig).setOnClickListener(v ->
                startActivity(new Intent(this, AiConfigActivity.class)));
        String username = preferences.getUsername();
        tvUsername.setText(TextUtils.isEmpty(username) ? getString(R.string.unknown_user) : username);
        tvServer.setText(preferences.getServerUrl());
        tvAccount.setText(TextUtils.isEmpty(username) ? getString(R.string.unknown_user) : username);

        loadStats();
    }

    private void showSettingsSheet() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View sheet = LayoutInflater.from(this).inflate(R.layout.dialog_settings_sheet, null);
        dialog.setContentView(sheet);

        int themeMode = preferences.getThemeMode();
        boolean isNight = isNightMode();
        TextView tvThemeModeTitle = sheet.findViewById(R.id.tvThemeModeTitle);
        tvThemeModeTitle.setText(isNight ? R.string.settings_theme_dark : R.string.settings_theme_light);
        TextView tvThemeModeValue = sheet.findViewById(R.id.tvThemeModeValue);
        if (themeMode == AppPreferences.THEME_FOLLOW_SYSTEM) {
            tvThemeModeValue.setText(R.string.settings_theme_follow_system);
            tvThemeModeValue.setVisibility(View.VISIBLE);
        } else {
            tvThemeModeValue.setVisibility(View.GONE);
        }

        View rowDarkMode = sheet.findViewById(R.id.rowDarkMode);
        rowDarkMode.setOnClickListener(v -> {
            dialog.dismiss();
            showThemeModeDialog();
        });
        sheet.findViewById(R.id.btnSettingsSheetClose).setOnClickListener(v -> dialog.dismiss());
        sheet.findViewById(R.id.rowSheetLogout).setOnClickListener(v -> {
            dialog.dismiss();
            confirmLogout();
        });
        dialog.show();
    }

    private boolean isNightMode() {
        int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private void showThemeModeDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_theme_mode, null);
        dialog.setContentView(content);

        ((TextView) content.findViewById(R.id.tvThemeDialogTitle)).setText(
                isNightMode() ? R.string.settings_theme_dark : R.string.settings_theme_light);
        RadioGroup group = content.findViewById(R.id.rgThemeMode);
        int mode = preferences.getThemeMode();
        int checkedId = mode == AppPreferences.THEME_DARK
                ? R.id.rbThemeDark
                : mode == AppPreferences.THEME_LIGHT ? R.id.rbThemeLight : R.id.rbThemeFollowSystem;
        group.check(checkedId);
        group.setOnCheckedChangeListener((radioGroup, id) -> {
            dialog.dismiss();
            int newMode = id == R.id.rbThemeDark
                    ? AppPreferences.THEME_DARK
                    : id == R.id.rbThemeLight ? AppPreferences.THEME_LIGHT : AppPreferences.THEME_FOLLOW_SYSTEM;
            if (newMode == preferences.getThemeMode()) {
                return;
            }
            preferences.setThemeMode(newMode);
            applyThemeMode(newMode);
        });
        content.findViewById(R.id.btnThemeCancel).setOnClickListener(v -> dialog.dismiss());

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.84f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    private void applyThemeMode(int mode) {
        int nightMode;
        if (mode == AppPreferences.THEME_DARK) {
            nightMode = AppCompatDelegate.MODE_NIGHT_YES;
        } else if (mode == AppPreferences.THEME_LIGHT) {
            nightMode = AppCompatDelegate.MODE_NIGHT_NO;
        } else {
            nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
        AppCompatDelegate.setDefaultNightMode(nightMode);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (repository != null) {
            loadStats();
        }
        loadAiConfigSummary();
    }

    private void loadAiConfigSummary() {
        if (tvSettingsAiSummary == null) {
            return;
        }
        ApiClient.getInstance(this).getAiConfig(new ApiCallback<AiConfigData>() {
            @Override
            public void onSuccess(AiConfigData data) {
                if (isFinishing() || isDestroyed() || data == null) {
                    return;
                }
                tvSettingsAiSummary.setText(formatAiConfigSummary(SettingsActivity.this, data));
            }

            @Override
            public void onError(ApiException error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvSettingsAiSummary.setText(R.string.ai_config_entry_desc);
            }
        });
    }

    static String formatAiConfigSummary(android.content.Context context, AiConfigData data) {
        boolean custom = "custom".equals(data.getMode());
        String provider = custom ? data.getProvider() : data.getDefaultProvider();
        String model = data.getModel();
        if (model == null || model.trim().isEmpty()) {
            model = data.getDefaultModel();
        }
        String providerName = providerDisplayName(provider);
        String modelName = model == null || model.trim().isEmpty()
                ? context.getString(R.string.ai_config_not_set) : model.trim();
        return context.getString(
                custom ? R.string.ai_config_summary_custom : R.string.ai_config_summary_default,
                providerName, modelName);
    }

    static String providerDisplayName(String provider) {
        String value = provider == null ? "" : provider.trim().toLowerCase(java.util.Locale.ROOT);
        switch (value) {
            case "deepseek":
                return "DeepSeek";
            case "openai":
                return "OpenAI";
            case "siliconflow":
                return "硅基流动";
            case "openrouter":
                return "OpenRouter";
            case "dashscope":
                return "通义千问";
            case "custom":
                return "自定义";
            default:
                return value.isEmpty() ? "系统默认" : value;
        }
    }

    private void loadStats() {
        AppExecutors.get().io(() -> {
            List<Lecture> lectures = repository.listLectures(false);
            int favorites = 0;
            long totalDurationMs = 0L;
            for (Lecture lecture : lectures) {
                if (lecture.isFavorite()) {
                    favorites++;
                }
                totalDurationMs += Math.max(0L, lecture.getDurationMs());
            }
            int collections = repository.listCollections().size();
            int notes = lectures.size();
            final int favCount = favorites;
            final String durationText = formatTotalDuration(totalDurationMs);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatNotes.setText(String.valueOf(notes));
                tvStatFav.setText(String.valueOf(favCount));
                tvStatCollections.setText(String.valueOf(collections));
                tvSettingsDuration.setText("录音时长 " + durationText);
            });
        });
    }

    private String formatTotalDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs / 1000L);
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(java.util.Locale.CHINA, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private void confirmLogout() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.logout_button)
                .setMessage(R.string.logout_confirm_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_confirm, (dialog, which) -> logout())
                .show();
    }

    private void logout() {
        preferences.clearSession();
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
