package com.classnote.app.ui.settings;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.model.AiConfigData;
import com.classnote.app.model.AiConfigTestData;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** AI 模型设置：跟随系统默认（可切模型）或自定义 OpenAI 兼容服务商。 */
public class AiConfigActivity extends AppCompatActivity {

    private static final String MODE_DEFAULT = "default";
    private static final String MODE_CUSTOM = "custom";

    private static final String[] PROVIDER_KEYS = {
            "deepseek", "openai", "siliconflow", "openrouter", "dashscope", "custom"
    };
    private static final String[] PROVIDER_NAMES = {
            "DeepSeek", "OpenAI", "硅基流动", "OpenRouter", "通义千问", "自定义"
    };
    private static final String[] PROVIDER_URLS = {
            "https://api.deepseek.com",
            "https://api.openai.com/v1",
            "https://api.siliconflow.cn/v1",
            "https://openrouter.ai/api/v1",
            "https://dashscope.aliyuncs.com/compatible-mode/v1",
            ""
    };

    private static final int MAX_FETCHED_MODEL_CHIPS = 24;
    private static final Integer INVALID_VALUE = Integer.MIN_VALUE;

    private ApiClient apiClient;
    private AiConfigData currentConfig;

    private RadioGroup rgAiMode;
    private RadioButton rbAiModeDefault;
    private RadioButton rbAiModeCustom;
    private View groupDefault;
    private View groupCustom;
    private View groupFetchedModels;
    private View groupAdvanced;
    private TextView tvDefaultProvider;
    private TextView tvDefaultModel;
    private TextView tvDefaultWarning;
    private TextView tvAiApiKeyHint;
    private TextView tvAiTestStatus;
    private TextView tvAdvancedToggle;
    private LinearLayout llDefaultModels;
    private LinearLayout llProviders;
    private LinearLayout llFetchedModels;
    private EditText etAiBaseUrl;
    private EditText etAiApiKey;
    private EditText etAiModel;
    private EditText etAiTemperature;
    private EditText etAiMaxTokens;
    private MaterialButton btnAiTest;
    private MaterialButton btnAiSave;

    private String selectedMode = MODE_DEFAULT;
    private String selectedProvider = "deepseek";
    private String selectedDefaultModel = "";
    private boolean suppressModeCallback;
    private boolean requestInFlight;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_config);

        apiClient = ApiClient.getInstance(this);
        bindViews();
        bindListeners();
        loadConfig();
    }

    private void bindViews() {
        findViewById(R.id.btnAiConfigBack).setOnClickListener(v -> finish());
        rgAiMode = findViewById(R.id.rgAiMode);
        rbAiModeDefault = findViewById(R.id.rbAiModeDefault);
        rbAiModeCustom = findViewById(R.id.rbAiModeCustom);
        groupDefault = findViewById(R.id.groupDefault);
        groupCustom = findViewById(R.id.groupCustom);
        groupFetchedModels = findViewById(R.id.groupFetchedModels);
        groupAdvanced = findViewById(R.id.groupAdvanced);
        tvDefaultProvider = findViewById(R.id.tvDefaultProvider);
        tvDefaultModel = findViewById(R.id.tvDefaultModel);
        tvDefaultWarning = findViewById(R.id.tvDefaultWarning);
        tvAiApiKeyHint = findViewById(R.id.tvAiApiKeyHint);
        tvAiTestStatus = findViewById(R.id.tvAiTestStatus);
        tvAdvancedToggle = findViewById(R.id.tvAdvancedToggle);
        llDefaultModels = findViewById(R.id.llDefaultModels);
        llProviders = findViewById(R.id.llProviders);
        llFetchedModels = findViewById(R.id.llFetchedModels);
        etAiBaseUrl = findViewById(R.id.etAiBaseUrl);
        etAiApiKey = findViewById(R.id.etAiApiKey);
        etAiModel = findViewById(R.id.etAiModel);
        etAiTemperature = findViewById(R.id.etAiTemperature);
        etAiMaxTokens = findViewById(R.id.etAiMaxTokens);
        btnAiTest = findViewById(R.id.btnAiTest);
        btnAiSave = findViewById(R.id.btnAiSave);
    }

    private void bindListeners() {
        rgAiMode.setOnCheckedChangeListener((group, checkedId) -> {
            if (suppressModeCallback) {
                return;
            }
            selectedMode = checkedId == R.id.rbAiModeCustom ? MODE_CUSTOM : MODE_DEFAULT;
            applyModeVisibility();
            hideTestStatus();
        });
        btnAiTest.setOnClickListener(v -> testConnection());
        btnAiSave.setOnClickListener(v -> saveConfig());
        findViewById(R.id.btnAiReset).setOnClickListener(v -> confirmReset());
        tvAdvancedToggle.setOnClickListener(v -> {
            boolean showing = groupAdvanced.getVisibility() == View.VISIBLE;
            groupAdvanced.setVisibility(showing ? View.GONE : View.VISIBLE);
            tvAdvancedToggle.setText(showing
                    ? R.string.ai_config_advanced
                    : R.string.ai_config_advanced_expanded);
        });
    }

    private void loadConfig() {
        setRequestBusy(true);
        apiClient.getAiConfig(new ApiCallback<AiConfigData>() {
            @Override
            public void onSuccess(AiConfigData data) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setRequestBusy(false);
                currentConfig = data;
                applyConfig(data);
            }

            @Override
            public void onError(ApiException error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setRequestBusy(false);
                String message = error == null ? "" : error.getMessage();
                Toast.makeText(AiConfigActivity.this,
                        getString(R.string.ai_config_load_failed, message),
                        Toast.LENGTH_SHORT).show();
                applyConfig(null);
            }
        });
    }

    private void applyConfig(AiConfigData data) {
        if (data == null) {
            data = new AiConfigData();
            data.setMode(MODE_DEFAULT);
            data.setDefaultProvider("deepseek");
            data.setDefaultModel("");
            data.setDefaultConfigured(false);
        }
        currentConfig = data;
        boolean custom = MODE_CUSTOM.equals(data.getMode());
        selectedMode = custom ? MODE_CUSTOM : MODE_DEFAULT;
        suppressModeCallback = true;
        rbAiModeDefault.setChecked(!custom);
        rbAiModeCustom.setChecked(custom);
        suppressModeCallback = false;

        String defaultProvider = trimToEmpty(data.getDefaultProvider());
        if (defaultProvider.isEmpty()) {
            defaultProvider = "deepseek";
        }
        String defaultModel = trimToEmpty(data.getDefaultModel());
        tvDefaultProvider.setText(getString(R.string.ai_config_default_provider,
                SettingsActivity.providerDisplayName(defaultProvider)));
        tvDefaultModel.setText(getString(R.string.ai_config_default_model,
                defaultModel.isEmpty() ? getString(R.string.ai_config_not_set) : defaultModel));
        tvDefaultWarning.setVisibility(data.isDefaultConfigured() ? View.GONE : View.VISIBLE);

        String savedModel = trimToEmpty(data.getModel());
        selectedDefaultModel = !savedModel.isEmpty() ? savedModel : defaultModel;
        buildDefaultModelChips(data, defaultModel);

        String provider = trimToEmpty(data.getProvider());
        selectedProvider = provider.isEmpty() ? normalizeProvider(defaultProvider) : provider;
        previousProvider = selectedProvider;
        buildProviderChips();
        String baseUrl = trimToEmpty(data.getBaseUrl());
        if (baseUrl.isEmpty()) {
            baseUrl = presetUrl(selectedProvider);
            if (baseUrl.isEmpty()) {
                baseUrl = trimToEmpty(data.getDefaultBaseUrl());
            }
        }
        etAiBaseUrl.setText(baseUrl);
        etAiApiKey.setText("");
        etAiModel.setText(custom ? savedModel : "");
        etAiTemperature.setText(data.getTemperatureMilli() == null
                ? "" : formatTemperature(data.getTemperatureMilli()));
        etAiMaxTokens.setText(data.getMaxOutputTokens() == null
                ? "" : String.valueOf(data.getMaxOutputTokens()));

        boolean hasSavedKey = custom && data.isHasApiKey();
        if (hasSavedKey && !TextUtils.isEmpty(data.getApiKeyMasked())) {
            tvAiApiKeyHint.setText(getString(R.string.ai_config_api_key_saved,
                    data.getApiKeyMasked()));
            tvAiApiKeyHint.setVisibility(View.VISIBLE);
        } else {
            tvAiApiKeyHint.setVisibility(View.GONE);
        }

        groupFetchedModels.setVisibility(View.GONE);
        llFetchedModels.removeAllViews();
        groupAdvanced.setVisibility(View.GONE);
        tvAdvancedToggle.setText(R.string.ai_config_advanced);
        hideTestStatus();
        applyModeVisibility();
    }

    private void buildDefaultModelChips(AiConfigData data, String defaultModel) {
        List<String> models = new ArrayList<>();
        if (data.getAllowedModels() != null) {
            for (String model : data.getAllowedModels()) {
                String value = trimToEmpty(model);
                if (!value.isEmpty() && !models.contains(value)) {
                    models.add(value);
                }
            }
        }
        String savedModel = trimToEmpty(data.getModel());
        if (!savedModel.isEmpty() && !models.contains(savedModel)) {
            models.add(0, savedModel);
        }
        if (!defaultModel.isEmpty() && !models.contains(defaultModel)) {
            models.add(0, defaultModel);
        }
        llDefaultModels.removeAllViews();
        for (final String model : models) {
            boolean selected = model.equals(selectedDefaultModel);
            TextView chip = createChip(model, model, selected, v -> {
                selectedDefaultModel = model;
                refreshChipSelection(llDefaultModels, model);
                hideTestStatus();
            });
            llDefaultModels.addView(chip);
        }
    }

    private void buildProviderChips() {
        llProviders.removeAllViews();
        for (int i = 0; i < PROVIDER_KEYS.length; i++) {
            final String key = PROVIDER_KEYS[i];
            boolean selected = key.equals(selectedProvider);
            TextView chip = createChip(PROVIDER_NAMES[i], key, selected, v -> selectProvider(key));
            llProviders.addView(chip);
        }
    }

    private void selectProvider(String key) {
        if (key.equals(selectedProvider)) {
            return;
        }
        selectedProvider = key;
        refreshChipSelection(llProviders, key);
        String currentUrl = trimToEmpty(etAiBaseUrl.getText().toString());
        String preset = presetUrl(key);
        if (!preset.isEmpty()) {
            if (currentUrl.isEmpty() || isPresetUrl(currentUrl) || "custom".equals(previousProvider)) {
                etAiBaseUrl.setText(preset);
            }
        } else if (isPresetUrl(currentUrl)) {
            etAiBaseUrl.setText("");
        }
        previousProvider = key;
        groupFetchedModels.setVisibility(View.GONE);
        llFetchedModels.removeAllViews();
        hideTestStatus();
    }

    private String previousProvider = "deepseek";

    private void applyModeVisibility() {
        boolean custom = MODE_CUSTOM.equals(selectedMode);
        groupDefault.setVisibility(custom ? View.GONE : View.VISIBLE);
        groupCustom.setVisibility(custom ? View.VISIBLE : View.GONE);
    }

    private void testConnection() {
        if (requestInFlight) {
            return;
        }
        if (!validateInputs(true)) {
            return;
        }
        Integer temperature = parseTemperature();
        if (INVALID_VALUE.equals(temperature)) {
            return;
        }
        Integer maxTokens = parseMaxTokens();
        if (INVALID_VALUE.equals(maxTokens)) {
            return;
        }
        boolean custom = MODE_CUSTOM.equals(selectedMode);
        String provider = custom ? selectedProvider : null;
        String baseUrl = custom ? trimToEmpty(etAiBaseUrl.getText().toString()) : null;
        String model = custom ? trimToEmpty(etAiModel.getText().toString()) : selectedDefaultModel;
        String apiKey = custom ? trimToEmpty(etAiApiKey.getText().toString()) : null;

        setRequestBusy(true);
        showTestStatus(getString(R.string.ai_config_testing), R.color.text_secondary);
        apiClient.testAiConfig(selectedMode, provider, baseUrl, model, apiKey,
                temperature, maxTokens, new ApiCallback<AiConfigTestData>() {
                    @Override
                    public void onSuccess(AiConfigTestData data) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        setRequestBusy(false);
                        if (data == null) {
                            showTestStatus(getString(R.string.ai_config_test_failed, ""),
                                    R.color.status_failed_text);
                            return;
                        }
                        if (data.isSuccess()) {
                            showTestStatus(getString(R.string.ai_config_test_success_detail,
                                    data.getMessage(), data.getLatencyMs()),
                                    R.color.status_done_text);
                            if (custom && data.getModels() != null && !data.getModels().isEmpty()) {
                                showFetchedModels(data.getModels());
                            }
                        } else {
                            showTestStatus(data.getMessage() == null
                                    ? getString(R.string.ai_config_test_failed, "")
                                    : data.getMessage(), R.color.status_failed_text);
                        }
                    }

                    @Override
                    public void onError(ApiException error) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        setRequestBusy(false);
                        showTestStatus(getString(R.string.ai_config_test_failed,
                                error == null ? "" : error.getMessage()), R.color.status_failed_text);
                    }
                });
    }

    private void saveConfig() {
        if (requestInFlight) {
            return;
        }
        if (!validateInputs(true)) {
            return;
        }
        Integer temperature = parseTemperature();
        if (INVALID_VALUE.equals(temperature)) {
            return;
        }
        Integer maxTokens = parseMaxTokens();
        if (INVALID_VALUE.equals(maxTokens)) {
            return;
        }
        boolean custom = MODE_CUSTOM.equals(selectedMode);
        String provider = custom ? selectedProvider : null;
        String baseUrl = custom ? trimToEmpty(etAiBaseUrl.getText().toString()) : null;
        String model = custom ? trimToEmpty(etAiModel.getText().toString()) : selectedDefaultModel;
        String apiKey = custom ? trimToEmpty(etAiApiKey.getText().toString()) : null;

        setRequestBusy(true);
        apiClient.saveAiConfig(selectedMode, provider, baseUrl, model, apiKey,
                temperature, maxTokens, new ApiCallback<AiConfigData>() {
                    @Override
                    public void onSuccess(AiConfigData data) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        setRequestBusy(false);
                        if (data != null) {
                            applyConfig(data);
                        }
                        Toast.makeText(AiConfigActivity.this,
                                R.string.ai_config_saved, Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(ApiException error) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        setRequestBusy(false);
                        Toast.makeText(AiConfigActivity.this,
                                getString(R.string.ai_config_save_failed,
                                        error == null ? "" : error.getMessage()),
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void confirmReset() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ai_config_reset_title)
                .setMessage(R.string.ai_config_reset_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_confirm, (dialog, which) -> resetConfig())
                .show();
    }

    private void resetConfig() {
        if (requestInFlight) {
            return;
        }
        setRequestBusy(true);
        apiClient.resetAiConfig(new ApiCallback<AiConfigData>() {
            @Override
            public void onSuccess(AiConfigData data) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setRequestBusy(false);
                applyConfig(data);
                Toast.makeText(AiConfigActivity.this,
                        R.string.ai_config_reset_done, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(ApiException error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setRequestBusy(false);
                Toast.makeText(AiConfigActivity.this,
                        getString(R.string.ai_config_reset_failed,
                                error == null ? "" : error.getMessage()),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private boolean validateInputs(boolean needKey) {
        if (!MODE_CUSTOM.equals(selectedMode)) {
            return true;
        }
        if (trimToEmpty(etAiBaseUrl.getText().toString()).isEmpty()) {
            Toast.makeText(this, R.string.ai_config_need_base_url, Toast.LENGTH_SHORT).show();
            return false;
        }
        if (trimToEmpty(etAiModel.getText().toString()).isEmpty()) {
            Toast.makeText(this, R.string.ai_config_need_model, Toast.LENGTH_SHORT).show();
            return false;
        }
        if (needKey && trimToEmpty(etAiApiKey.getText().toString()).isEmpty()
                && (currentConfig == null || !currentConfig.isHasApiKey()
                || !MODE_CUSTOM.equals(currentConfig.getMode()))) {
            Toast.makeText(this, R.string.ai_config_need_key, Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    private Integer parseTemperature() {
        String raw = trimToEmpty(etAiTemperature.getText().toString());
        if (raw.isEmpty()) {
            return null;
        }
        try {
            double value = Double.parseDouble(raw);
            if (value < 0 || value > 2) {
                Toast.makeText(this, R.string.ai_config_invalid_temperature,
                        Toast.LENGTH_SHORT).show();
                return INVALID_VALUE;
            }
            return (int) Math.round(value * 1000);
        } catch (NumberFormatException e) {
            Toast.makeText(this, R.string.ai_config_invalid_temperature,
                    Toast.LENGTH_SHORT).show();
            return INVALID_VALUE;
        }
    }

    private Integer parseMaxTokens() {
        String raw = trimToEmpty(etAiMaxTokens.getText().toString());
        if (raw.isEmpty()) {
            return null;
        }
        try {
            int value = Integer.parseInt(raw);
            if (value < 16 || value > 32768) {
                Toast.makeText(this, R.string.ai_config_invalid_max_tokens,
                        Toast.LENGTH_SHORT).show();
                return INVALID_VALUE;
            }
            return value;
        } catch (NumberFormatException e) {
            Toast.makeText(this, R.string.ai_config_invalid_max_tokens,
                    Toast.LENGTH_SHORT).show();
            return INVALID_VALUE;
        }
    }

    private void showFetchedModels(List<String> models) {
        llFetchedModels.removeAllViews();
        int count = Math.min(models.size(), MAX_FETCHED_MODEL_CHIPS);
        if (count <= 0) {
            groupFetchedModels.setVisibility(View.GONE);
            return;
        }
        groupFetchedModels.setVisibility(View.VISIBLE);
        String currentModel = trimToEmpty(etAiModel.getText().toString());
        for (int i = 0; i < count; i++) {
            final String model = trimToEmpty(models.get(i));
            if (model.isEmpty()) {
                continue;
            }
            TextView chip = createChip(model, model, model.equals(currentModel), v -> {
                etAiModel.setText(model);
                refreshChipSelection(llFetchedModels, model);
            });
            llFetchedModels.addView(chip);
        }
    }

    private TextView createChip(String text, String tag, boolean selected,
                                View.OnClickListener listener) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTag(tag);
        chip.setTextSize(12f);
        chip.setBackgroundResource(R.drawable.bg_chip_filter);
        chip.setPadding(dp(14), dp(7), dp(14), dp(7));
        chip.setSelected(selected);
        chip.setTextColor(getColor(selected ? R.color.primary_dark : R.color.text_secondary));
        chip.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(8));
        chip.setLayoutParams(lp);
        return chip;
    }

    private void refreshChipSelection(LinearLayout container, String selectedTag) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            boolean active = selectedTag != null && selectedTag.equals(child.getTag());
            child.setSelected(active);
            if (child instanceof TextView) {
                ((TextView) child).setTextColor(getColor(active
                        ? R.color.primary_dark : R.color.text_secondary));
            }
        }
    }

    private void showTestStatus(String message, int colorRes) {
        tvAiTestStatus.setText(message);
        tvAiTestStatus.setTextColor(getColor(colorRes));
        tvAiTestStatus.setVisibility(View.VISIBLE);
    }

    private void hideTestStatus() {
        tvAiTestStatus.setVisibility(View.GONE);
    }

    private void setRequestBusy(boolean busy) {
        requestInFlight = busy;
        btnAiTest.setEnabled(!busy);
        btnAiSave.setEnabled(!busy);
        if (!busy) {
            btnAiTest.setText(R.string.ai_config_test);
            btnAiSave.setText(R.string.ai_config_save);
        }
    }

    private String presetUrl(String provider) {
        if (provider == null) {
            return "";
        }
        for (int i = 0; i < PROVIDER_KEYS.length; i++) {
            if (PROVIDER_KEYS[i].equals(provider)) {
                return PROVIDER_URLS[i];
            }
        }
        return "";
    }

    private boolean isPresetUrl(String url) {
        String value = trimToEmpty(url);
        if (value.isEmpty()) {
            return false;
        }
        String normalized = value;
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        for (String preset : PROVIDER_URLS) {
            if (!preset.isEmpty() && preset.equalsIgnoreCase(normalized)) {
                return true;
            }
        }
        return false;
    }

    private String normalizeProvider(String provider) {
        String value = trimToEmpty(provider).toLowerCase(Locale.ROOT);
        for (String key : PROVIDER_KEYS) {
            if (key.equals(value)) {
                return value;
            }
        }
        return "custom";
    }

    private String formatTemperature(int milli) {
        double value = milli / 1000.0;
        if (Math.abs(value - Math.rint(value)) < 0.0001) {
            return String.valueOf((int) Math.rint(value));
        }
        return String.format(Locale.US, "%.2f", value);
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }
}
