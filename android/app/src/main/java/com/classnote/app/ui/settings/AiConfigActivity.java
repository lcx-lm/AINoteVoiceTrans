package com.classnote.app.ui.settings;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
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

    /** 预置服务商（不再包含「自定义」，自定义改由用户在下方自行添加）。 */
    private static final String[] PROVIDER_KEYS = {
            "deepseek", "openai", "siliconflow", "openrouter", "dashscope"
    };
    private static final String[] PROVIDER_NAMES = {
            "DeepSeek", "OpenAI", "硅基流动", "OpenRouter", "通义千问"
    };
    private static final String[] PROVIDER_URLS = {
            "https://api.deepseek.com",
            "https://api.openai.com/v1",
            "https://api.siliconflow.cn/v1",
            "https://openrouter.ai/api/v1",
            "https://dashscope.aliyuncs.com/compatible-mode/v1"
    };

    private static final int MAX_FETCHED_MODEL_CHIPS = 24;
    private static final Integer INVALID_VALUE = Integer.MIN_VALUE;

    private ApiClient apiClient;
    private AiConfigData currentConfig;

    private RadioGroup rgAiMode;
    private RadioButton rbAiModeDefault;
    private RadioButton rbAiModeCustom;
    private View cardAiModeDefault;
    private View cardAiModeCustom;
    private TextView tvEntryCustomDesc;
    private TextView tvDefaultModelSelected;
    private TextView tvProviderSelected;
    private LinearLayout llProviderDropdown;
    private ImageView ivProviderArrow;
    private final List<String> defaultModelOptions = new ArrayList<>();
    private View groupDefault;
    private View groupCustom;
    private View groupFetchedModels;
    private TextView tvDefaultProvider;
    private TextView tvDefaultModel;
    private TextView tvDefaultWarning;
    private TextView tvAiTestStatus;
    private LinearLayout llDefaultModels;
    private LinearLayout llProviders;
    private LinearLayout llFetchedModels;
    private EditText etAiBaseUrl;
    private EditText etAiApiKey;
    private EditText etAiModel;
    private MaterialButton btnAiTest;
    private MaterialButton btnAiSave;

    private String selectedMode = MODE_DEFAULT;
    private String selectedProvider = "deepseek";
    /** 用户自己保存的服务商（来自后端 providers 列表）。 */
    private final List<AiConfigData.ProviderView> customProviders = new ArrayList<>();
    /** 当前选中的自定义服务商 id；为空表示选的是预置服务商。 */
    private String selectedCustomProviderId;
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
        cardAiModeDefault = findViewById(R.id.cardAiModeDefault);
        cardAiModeCustom = findViewById(R.id.cardAiModeCustom);
        tvDefaultModelSelected = findViewById(R.id.tvDefaultModelSelected);
        tvProviderSelected = findViewById(R.id.tvProviderSelected);
        llProviderDropdown = findViewById(R.id.llProviderDropdown);
        ivProviderArrow = findViewById(R.id.ivProviderArrow);
        groupDefault = findViewById(R.id.groupDefault);
        groupCustom = findViewById(R.id.groupCustom);
        groupFetchedModels = findViewById(R.id.groupFetchedModels);
        tvDefaultProvider = findViewById(R.id.tvDefaultProvider);
        tvDefaultModel = findViewById(R.id.tvDefaultModel);
        tvDefaultWarning = findViewById(R.id.tvDefaultWarning);
        tvAiTestStatus = findViewById(R.id.tvAiTestStatus);
        llDefaultModels = findViewById(R.id.llDefaultModels);
        llProviders = findViewById(R.id.llProviders);
        llFetchedModels = findViewById(R.id.llFetchedModels);
        etAiBaseUrl = findViewById(R.id.etAiBaseUrl);
        etAiApiKey = findViewById(R.id.etAiApiKey);
        etAiModel = findViewById(R.id.etAiModel);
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
        //两个入口二选一：点系统默认 / 自定义 API Key 就展开对应配置
        if (cardAiModeDefault != null) {
            cardAiModeDefault.setOnClickListener(v -> chooseMode(MODE_DEFAULT));
        }
        if (cardAiModeCustom != null) {
            cardAiModeCustom.setOnClickListener(v -> chooseMode(MODE_CUSTOM));
        }
        //系统默认模型改成下拉选择
        View rowDefaultModelPicker = findViewById(R.id.rowDefaultModelPicker);
        if (rowDefaultModelPicker != null) {
            rowDefaultModelPicker.setOnClickListener(v -> showDefaultModelPicker());
        }
        //自定义服务商改成下拉选择
        View rowProviderPicker = findViewById(R.id.rowProviderPicker);
        if (rowProviderPicker != null) {
            rowProviderPicker.setOnClickListener(v -> showProviderPicker());
        }
        btnAiTest.setOnClickListener(v -> testConnection());
        btnAiSave.setOnClickListener(v -> saveConfig());
        findViewById(R.id.btnAiReset).setOnClickListener(v -> confirmReset());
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
        // 左边已有「服务商 / 模型」标签，右边的值只放内容，避免文字重复
        tvDefaultProvider.setText(SettingsActivity.providerDisplayName(defaultProvider));
        tvDefaultModel.setText(defaultModel.isEmpty()
                ? getString(R.string.ai_config_not_set) : defaultModel);
        tvDefaultWarning.setVisibility(data.isDefaultConfigured() ? View.GONE : View.VISIBLE);

        String savedModel = trimToEmpty(data.getModel());
        selectedDefaultModel = !savedModel.isEmpty() ? savedModel : defaultModel;
        buildDefaultModelChips(data, defaultModel);

        //同步用户自己保存的服务商
        customProviders.clear();
        if (data.getProviders() != null) {
            customProviders.addAll(data.getProviders());
        }
        String provider = trimToEmpty(data.getProvider());
        selectedProvider = provider.isEmpty() ? normalizeProvider(defaultProvider) : provider;
        selectedCustomProviderId = trimToEmpty(data.getProviderId());
        if (selectedCustomProviderId.isEmpty() && "custom".equals(selectedProvider)) {
            //兼容旧数据：provider=custom 且无 providerId 时按 baseUrl 找一条
            for (AiConfigData.ProviderView pv : customProviders) {
                if (trimToEmpty(pv.getBaseUrl()).equals(trimToEmpty(data.getBaseUrl()))) {
                    selectedCustomProviderId = pv.getId();
                    break;
                }
            }
        }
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
        setAiApiKeyValue(custom && data.isHasApiKey(), data.getApiKeyMasked());
        etAiModel.setText(custom ? savedModel : "");

        groupFetchedModels.setVisibility(View.GONE);
        llFetchedModels.removeAllViews();
        hideTestStatus();
        applyModeVisibility();
    }

    /** 系统默认可用模型：改成下拉选择，点击当前值弹出单选列表。 */
    private void buildDefaultModelChips(AiConfigData data, String defaultModel) {
        defaultModelOptions.clear();
        if (data.getAllowedModels() != null) {
            for (String model : data.getAllowedModels()) {
                String value = trimToEmpty(model);
                if (!value.isEmpty() && !defaultModelOptions.contains(value)) {
                    defaultModelOptions.add(value);
                }
            }
        }
        String savedModel = trimToEmpty(data.getModel());
        if (!savedModel.isEmpty() && !defaultModelOptions.contains(savedModel)) {
            defaultModelOptions.add(0, savedModel);
        }
        if (!defaultModel.isEmpty() && !defaultModelOptions.contains(defaultModel)) {
            defaultModelOptions.add(0, defaultModel);
        }
        bindDefaultModelPicker();
    }

    private void bindDefaultModelPicker() {
        if (tvDefaultModelSelected != null) {
            tvDefaultModelSelected.setText(selectedDefaultModel == null || selectedDefaultModel.isEmpty()
                    ? getString(R.string.ai_config_not_set) : selectedDefaultModel);
        }
    }

    private void showDefaultModelPicker() {
        if (defaultModelOptions.isEmpty()) {
            Toast.makeText(this, R.string.ai_config_not_set, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = defaultModelOptions.toArray(new String[0]);
        int checked = defaultModelOptions.indexOf(selectedDefaultModel);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ai_config_model_select)
                .setSingleChoiceItems(items, checked, (dialog, which) -> {
                    selectedDefaultModel = defaultModelOptions.get(which);
                    bindDefaultModelPicker();
                    hideTestStatus();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    /** 服务商改成下拉选择：选中值可能是预置服务商，也可能是用户自己添加的服务商。 */
    private void buildProviderChips() {
        bindProviderPicker();
    }

    private void bindProviderPicker() {
        if (tvProviderSelected == null) {
            return;
        }
        String name;
        if (selectedCustomProviderId != null && !selectedCustomProviderId.isEmpty()) {
            AiConfigData.ProviderView pv = findCustomProvider(selectedCustomProviderId);
            name = pv != null ? trimToEmpty(pv.getName()) : selectedCustomProviderId;
        } else {
            int index = providerIndex(selectedProvider);
            if (index >= 0) {
                name = PROVIDER_NAMES[index];
            } else if (selectedProvider != null && !selectedProvider.isEmpty()
                    && !"custom".equals(selectedProvider)) {
                name = selectedProvider;
            } else {
                // 没有对应的预置服务商（如刚删掉自定义那条）：不显示内部 id，提示去选择
                name = getString(R.string.ai_config_provider_not_selected);
            }
        }
        tvProviderSelected.setText(name == null || name.isEmpty()
                ? getString(R.string.ai_config_not_set) : name);
    }

    private AiConfigData.ProviderView findCustomProvider(String id) {
        if (id == null) {
            return null;
        }
        for (AiConfigData.ProviderView pv : customProviders) {
            if (id.equals(pv.getId())) {
                return pv;
            }
        }
        return null;
    }

    private int providerIndex(String key) {
        for (int i = 0; i < PROVIDER_KEYS.length; i++) {
            if (PROVIDER_KEYS[i].equals(key)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 服务商下拉选择：点击输入框展开内联选项列表（不弹窗），
     * 列表 = 预置服务商 + 用户自己添加的服务商，底部单独一行「＋ 添加服务商…」。
     */
    private void showProviderPicker() {
        if (llProviderDropdown == null) {
            return;
        }
        boolean opening = llProviderDropdown.getVisibility() != View.VISIBLE;
        if (!opening) {
            llProviderDropdown.setVisibility(View.GONE);
            if (ivProviderArrow != null) {
                ivProviderArrow.setRotation(0f);
            }
            return;
        }
        buildProviderDropdown();
        llProviderDropdown.setVisibility(View.VISIBLE);
        if (ivProviderArrow != null) {
            ivProviderArrow.setRotation(180f);
        }
    }

    private void hideProviderDropdown() {
        if (llProviderDropdown != null) {
            llProviderDropdown.setVisibility(View.GONE);
        }
        if (ivProviderArrow != null) {
            ivProviderArrow.setRotation(0f);
        }
    }

    /** 动态填充内联下拉列表：预置 + 自定义（带选中态）+ 分隔线 +「＋ 添加服务商…」。 */
    private void buildProviderDropdown() {
        llProviderDropdown.removeAllViews();
        for (int i = 0; i < PROVIDER_KEYS.length; i++) {
            final String key = PROVIDER_KEYS[i];
            boolean selected = selectedCustomProviderId == null && key.equals(selectedProvider);
            llProviderDropdown.addView(buildProviderOptionRow(PROVIDER_NAMES[i], selected,
                    v -> {
                        hideProviderDropdown();
                        selectProvider(key);
                        // 重复点当前已选中的预置服务商时 selectProvider 会提前返回，这里兜底清掉残留的模型/密钥
                        if (selectedCustomProviderId == null && key.equals(selectedProvider)) {
                            etAiModel.setText("");
                            setAiApiKeyValue(false, null);
                        }
                    }));
        }
        for (final AiConfigData.ProviderView pv : customProviders) {
            boolean selected = selectedCustomProviderId != null
                    && selectedCustomProviderId.equals(pv.getId());
            View row = buildProviderOptionRow(pv.getName(), selected,
                    v -> {
                        hideProviderDropdown();
                        selectCustomProvider(pv);
                    });
            // 自己添加的服务商支持长按弹出编辑 / 删除
            row.setOnLongClickListener(v -> {
                showProviderActions(pv);
                return true;
            });
            llProviderDropdown.addView(row);
        }

        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(4);
        dlp.bottomMargin = dp(2);
        llProviderDropdown.addView(divider, dlp);

        llProviderDropdown.addView(buildProviderActionRow(getString(R.string.ai_config_add_provider_entry),
                v -> {
                    hideProviderDropdown();
                    showAddProviderDialog(null);
                }));
    }

    /** 一行可选服务商：名称 + 选中时右侧蓝色对勾；选中行浅蓝底。 */
    private View buildProviderOptionRow(final String name, boolean selected,
                                        View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), 0, dp(12), 0);
        row.setBackgroundResource(selected
                ? R.drawable.bg_angle_card_active : R.drawable.bg_card_small);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        rlp.bottomMargin = dp(4);
        row.setLayoutParams(rlp);
        row.setOnClickListener(onClick);

        TextView tv = new TextView(this);
        tv.setText(name);
        tv.setTextSize(14f);
        tv.setTextColor(getColor(R.color.text_primary));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(tv, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (selected) {
            ImageView check = new ImageView(this);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(18), dp(18));
            clp.setMarginStart(dp(8));
            check.setLayoutParams(clp);
            check.setImageResource(R.drawable.ic_check);
            check.setColorFilter(getColor(R.color.primary_dark));
            check.setContentDescription(null);
            row.addView(check);
        }
        return row;
    }

    /** 底部动作行（＋ 添加服务商…）。 */
    private View buildProviderActionRow(final String text, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), 0, dp(10), 0);
        row.setBackgroundResource(R.drawable.bg_card_small);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        rlp.bottomMargin = dp(4);
        row.setLayoutParams(rlp);
        row.setOnClickListener(onClick);

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14f);
        tv.setTextColor(getColor(R.color.primary_dark));
        tv.setSingleLine(true);
        row.addView(tv);
        return row;
    }

    /**
     * 选中预置服务商：清空上一条自定义服务商留下的模型与密钥回显，Base URL 用该服务商的预设地址。
     * 密钥只能由用户重新填写，不能沿用别家的。
     */
    private void selectProvider(String key) {
        if (key.equals(selectedProvider) && selectedCustomProviderId == null) {
            return;
        }
        selectedProvider = key;
        selectedCustomProviderId = null;
        hideProviderDropdown();
        bindProviderPicker();
        String preset = presetUrl(key);
        etAiBaseUrl.setText(preset);
        etAiModel.setText("");
        setAiApiKeyValue(false, null);
        previousProvider = key;
        groupFetchedModels.setVisibility(View.GONE);
        llFetchedModels.removeAllViews();
        hideTestStatus();
    }

    /** 选中一条用户自己添加的服务商：回填 Base URL、模型，密钥提示显示已保存。 */
    private void selectCustomProvider(AiConfigData.ProviderView pv) {
        selectedCustomProviderId = pv.getId();
        selectedProvider = trimToEmpty(pv.getProvider()).isEmpty() ? "custom" : pv.getProvider();
        previousProvider = selectedProvider;
        hideProviderDropdown();
        bindProviderPicker();
        etAiBaseUrl.setText(trimToEmpty(pv.getBaseUrl()));
        if (!TextUtils.isEmpty(pv.getModel())) {
            etAiModel.setText(pv.getModel());
        }
        setAiApiKeyValue(pv.isHasApiKey(), pv.getApiKeyMasked());
        groupFetchedModels.setVisibility(View.GONE);
        llFetchedModels.removeAllViews();
        hideTestStatus();
    }

    /**
     * API Key 输入框的回显：已保存时直接以密文形式填入（如 ****5581），点眼睛可切换查看；
     * 未保存时清空并显示默认提示。
     */
    /** 读取 API Key 输入：若仍是已保存的掩码文本（****xxxx），视为“未改动”。 */
    private String readAiApiKeyInput() {
        String value = trimToEmpty(etAiApiKey.getText().toString());
        if (value.startsWith("****")) {
            return "";
        }
        return value;
    }

    private void setAiApiKeyValue(boolean hasSavedKey, String masked) {
        if (hasSavedKey && !TextUtils.isEmpty(masked)) {
            etAiApiKey.setText(masked);
        } else {
            etAiApiKey.setText("");
        }
        etAiApiKey.setVisibility(View.VISIBLE);
        etAiApiKey.setSelection(etAiApiKey.getText().length());
    }

    private String previousProvider = "deepseek";

    /** 点入口卡片切换方式：选中哪张卡，就在下方展开哪一套配置。 */
    private void chooseMode(String mode) {
        if (mode.equals(selectedMode)) {
            return;
        }
        selectedMode = mode;
        if (MODE_CUSTOM.equals(mode)) {
            suppressModeCallback = true;
            rbAiModeCustom.setChecked(true);
            suppressModeCallback = false;
        } else {
            suppressModeCallback = true;
            rbAiModeDefault.setChecked(true);
            suppressModeCallback = false;
        }
        applyModeVisibility();
        hideTestStatus();
    }

    private void applyModeVisibility() {
        boolean custom = MODE_CUSTOM.equals(selectedMode);
        groupDefault.setVisibility(custom ? View.GONE : View.VISIBLE);
        groupCustom.setVisibility(custom ? View.VISIBLE : View.GONE);
        //选中的入口卡片加浅蓝底提示
        if (cardAiModeDefault != null) {
            cardAiModeDefault.setBackgroundResource(custom
                    ? R.drawable.bg_card : R.drawable.bg_angle_card_active);
        }
        if (cardAiModeCustom != null) {
            cardAiModeCustom.setBackgroundResource(custom
                    ? R.drawable.bg_angle_card_active : R.drawable.bg_card);
        }
    }

    private void testConnection() {
        if (requestInFlight) {
            return;
        }
        if (!validateInputs(true)) {
            return;
        }
        Integer temperature = null;
        Integer maxTokens = null;
        boolean custom = MODE_CUSTOM.equals(selectedMode);
        String provider = custom ? selectedProvider : null;
        String baseUrl = custom ? trimToEmpty(etAiBaseUrl.getText().toString()) : null;
        String model = custom ? trimToEmpty(etAiModel.getText().toString()) : selectedDefaultModel;
        String apiKey = custom ? readAiApiKeyInput() : null;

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
        Integer temperature = null;
        Integer maxTokens = null;
        boolean custom = MODE_CUSTOM.equals(selectedMode);
        String provider = custom ? selectedProvider : null;
        String baseUrl = custom ? trimToEmpty(etAiBaseUrl.getText().toString()) : null;
        String model = custom ? trimToEmpty(etAiModel.getText().toString()) : selectedDefaultModel;
        String apiKey = custom ? readAiApiKeyInput() : null;

        setRequestBusy(true);
        apiClient.saveAiConfig(selectedMode, provider, baseUrl, model, apiKey,
                temperature, maxTokens, selectedCustomProviderId, new ApiCallback<AiConfigData>() {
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
        if (needKey && readAiApiKeyInput().isEmpty()
                && (currentConfig == null || !currentConfig.isHasApiKey()
                || !MODE_CUSTOM.equals(currentConfig.getMode()))) {
            Toast.makeText(this, R.string.ai_config_need_key, Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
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

    // ---------------- 添加/编辑自定义服务商 ----------------

    /**
     * 添加或编辑一条自定义服务商：名称、Base URL、API Key、模型，支持先测试连接再保存。
     * @param editingProvider 为 null 时是新增；非 null 时是编辑已有服务商（密钥留空则保持不变）。
     */
    private void showAddProviderDialog(AiConfigData.ProviderView editingProvider) {
        if (requestInFlight) {
            return;
        }
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_add_provider, null);
        TextView tvTitle = content.findViewById(R.id.tvAddProviderTitle);
        EditText etName = content.findViewById(R.id.etProviderName);
        EditText etBaseUrl = content.findViewById(R.id.etProviderBaseUrl);
        EditText etApiKey = content.findViewById(R.id.etProviderApiKey);
        EditText etModel = content.findViewById(R.id.etProviderModel);
        TextView tvKeyHint = content.findViewById(R.id.tvProviderApiKeyHint);
        TextView tvTestStatus = content.findViewById(R.id.tvProviderTestStatus);
        TextView btnTest = content.findViewById(R.id.btnProviderTest);
        TextView btnSave = content.findViewById(R.id.btnProviderSave);
        View btnCancel = content.findViewById(R.id.btnProviderCancel);

        final boolean editing = editingProvider != null;
        tvTitle.setText(editing ? R.string.ai_config_edit_provider_title
                : R.string.ai_config_add_provider_title);
        btnSave.setText(editing ? R.string.ai_config_add_provider_save
                : R.string.ai_config_add_provider_save);

        if (editing) {
            etName.setText(trimToEmpty(editingProvider.getName()));
            etBaseUrl.setText(trimToEmpty(editingProvider.getBaseUrl()));
            etModel.setText(trimToEmpty(editingProvider.getModel()));
            etApiKey.setText("");
            if (editingProvider.isHasApiKey() && !TextUtils.isEmpty(editingProvider.getApiKeyMasked())) {
                tvKeyHint.setText(getString(R.string.ai_config_add_provider_key_keep,
                        editingProvider.getApiKeyMasked()));
                tvKeyHint.setVisibility(View.VISIBLE);
            }
        }

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        btnCancel.setOnClickListener(v -> dialog.dismiss());

        btnTest.setOnClickListener(v -> {
            String baseUrl = trimToEmpty(etBaseUrl.getText().toString());
            String model = trimToEmpty(etModel.getText().toString());
            String apiKey = trimToEmpty(etApiKey.getText().toString());
            if (baseUrl.isEmpty()) {
                toastStatus(tvTestStatus, getString(R.string.ai_config_add_provider_need_url),
                        R.color.status_failed_text);
                return;
            }
            if (model.isEmpty()) {
                toastStatus(tvTestStatus, getString(R.string.ai_config_add_provider_need_model),
                        R.color.status_failed_text);
                return;
            }
            if (apiKey.isEmpty() && !(editing && editingProvider.isHasApiKey())) {
                toastStatus(tvTestStatus, getString(R.string.ai_config_add_provider_need_key),
                        R.color.status_failed_text);
                return;
            }
            btnTest.setEnabled(false);
            toastStatus(tvTestStatus, getString(R.string.ai_config_testing),
                    R.color.text_secondary);
            apiClient.testAiConfig(MODE_CUSTOM, "custom", baseUrl, model, apiKey,
                    null, null, new ApiCallback<AiConfigTestData>() {
                        @Override
                        public void onSuccess(AiConfigTestData data) {
                            btnTest.setEnabled(true);
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            if (data != null && data.isSuccess()) {
                                toastStatus(tvTestStatus, getString(
                                                R.string.ai_config_test_success_detail,
                                                data.getMessage(), data.getLatencyMs()),
                                        R.color.status_done_text);
                            } else {
                                toastStatus(tvTestStatus, data == null
                                                ? getString(R.string.ai_config_test_failed, "")
                                                : (data.getMessage() == null
                                                ? getString(R.string.ai_config_test_failed, "")
                                                : data.getMessage()),
                                        R.color.status_failed_text);
                            }
                        }

                        @Override
                        public void onError(ApiException error) {
                            btnTest.setEnabled(true);
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            toastStatus(tvTestStatus, getString(R.string.ai_config_test_failed,
                                            error == null ? "" : error.getMessage()),
                                    R.color.status_failed_text);
                        }
                    });
        });

        btnSave.setOnClickListener(v -> {
            String name = trimToEmpty(etName.getText().toString());
            String baseUrl = trimToEmpty(etBaseUrl.getText().toString());
            String model = trimToEmpty(etModel.getText().toString());
            String apiKey = trimToEmpty(etApiKey.getText().toString());
            if (name.isEmpty()) {
                toastStatus(tvTestStatus, getString(R.string.ai_config_add_provider_need_name),
                        R.color.status_failed_text);
                return;
            }
            if (baseUrl.isEmpty()) {
                toastStatus(tvTestStatus, getString(R.string.ai_config_add_provider_need_url),
                        R.color.status_failed_text);
                return;
            }
            if (model.isEmpty()) {
                toastStatus(tvTestStatus, getString(R.string.ai_config_add_provider_need_model),
                        R.color.status_failed_text);
                return;
            }
            if (apiKey.isEmpty() && !(editing && editingProvider.isHasApiKey())) {
                toastStatus(tvTestStatus, getString(R.string.ai_config_add_provider_need_key),
                        R.color.status_failed_text);
                return;
            }
            btnSave.setEnabled(false);
            ApiCallback<AiConfigData> callback = new ApiCallback<AiConfigData>() {
                @Override
                public void onSuccess(AiConfigData data) {
                    btnSave.setEnabled(true);
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    dialog.dismiss();
                    //保存后保持在「自定义 API Key」这边，并选中刚保存的这条
                    AiConfigData.ProviderView saved = null;
                    if (data != null && data.getProviders() != null) {
                        for (AiConfigData.ProviderView pv : data.getProviders()) {
                            boolean match = editing
                                    ? trimToEmpty(editingProvider.getId()).equals(pv.getId())
                                    : (trimToEmpty(name).equals(trimToEmpty(pv.getName()))
                                    && trimToEmpty(baseUrl).equals(trimToEmpty(pv.getBaseUrl())));
                            if (match) {
                                saved = pv;
                                break;
                            }
                        }
                    }
                    if (data != null) {
                        currentConfig = data;
                        applyConfig(data);
                    }
                    chooseMode(MODE_CUSTOM);
                    if (saved != null) {
                        selectCustomProvider(saved);
                    } else {
                        //兜底：用刚填写的值回填表单与密钥回显
                        selectedCustomProviderId = null;
                        selectedProvider = "custom";
                        previousProvider = "custom";
                        bindProviderPicker();
                        etAiBaseUrl.setText(baseUrl);
                        etAiModel.setText(model);
                        String last4 = apiKey.length() <= 4 ? apiKey : apiKey.substring(apiKey.length() - 4);
                        setAiApiKeyValue(true, "****" + last4);
                    }
                    Toast.makeText(AiConfigActivity.this,
                            editing ? R.string.ai_config_add_provider_updated
                                    : R.string.ai_config_add_provider_saved,
                            Toast.LENGTH_SHORT).show();
                }

                @Override
                public void onError(ApiException error) {
                    btnSave.setEnabled(true);
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    toastStatus(tvTestStatus, getString(R.string.ai_config_save_failed,
                                    error == null ? "" : error.getMessage()),
                            R.color.status_failed_text);
                }
            };
            if (editing) {
                apiClient.updateAiProvider(editingProvider.getId(), name, "custom", baseUrl,
                        model, apiKey, null, null, callback);
            } else {
                apiClient.createAiProvider(name, "custom", baseUrl, model, apiKey,
                        null, null, callback);
            }
        });

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    private void toastStatus(TextView tv, String message, int colorRes) {
        if (tv == null) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            return;
        }
        tv.setText(message);
        tv.setTextColor(getColor(colorRes));
        tv.setVisibility(View.VISIBLE);
    }

    /** 长按某个自定义服务商：弹出紧凑样式的编辑 / 删除弹窗。 */
    private void showProviderActions(AiConfigData.ProviderView pv) {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_provider_actions, null);
        TextView tvTitle = content.findViewById(R.id.tvActionTitle);
        TextView tvSubtitle = content.findViewById(R.id.tvActionSubtitle);
        tvTitle.setText(trimToEmpty(pv.getName()));
        String sub = trimToEmpty(pv.getModel());
        if (!sub.isEmpty()) {
            tvSubtitle.setText(getString(R.string.ai_config_provider_menu_subtitle, sub));
            tvSubtitle.setVisibility(View.VISIBLE);
        }

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        content.findViewById(R.id.rowActionEdit).setOnClickListener(v -> {
            dialog.dismiss();
            showAddProviderDialog(pv);
        });
        content.findViewById(R.id.rowActionDelete).setOnClickListener(v -> {
            dialog.dismiss();
            confirmDeleteProvider(pv);
        });
        content.findViewById(R.id.tvActionCancel).setOnClickListener(v -> dialog.dismiss());

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.62f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    private void confirmDeleteProvider(AiConfigData.ProviderView pv) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ai_config_delete_provider_title)
                .setMessage(getString(R.string.ai_config_delete_provider_message,
                        trimToEmpty(pv.getName())))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_confirm, (dialog, which) -> deleteProvider(pv))
                .show();
    }

    private void deleteProvider(AiConfigData.ProviderView pv) {
        if (requestInFlight) {
            return;
        }
        setRequestBusy(true);
        apiClient.deleteAiProvider(pv.getId(), new ApiCallback<AiConfigData>() {
            @Override
            public void onSuccess(AiConfigData data) {
                setRequestBusy(false);
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                boolean deletedSelected = pv.getId() != null
                        && pv.getId().equals(selectedCustomProviderId);
                if (data != null) {
                    currentConfig = data;
                    // 只刷新服务商列表，不整体 applyConfig，避免把界面切回系统默认
                    customProviders.clear();
                    if (data.getProviders() != null) {
                        customProviders.addAll(data.getProviders());
                    }
                }
                if (deletedSelected) {
                    // 删掉的是当前选中的那条：恢复为未选择状态，不显示内部 id，也不再沿用它的 URL/模型/密钥
                    selectedCustomProviderId = null;
                    selectedProvider = "";
                    previousProvider = "";
                    bindProviderPicker();
                    etAiBaseUrl.setText("");
                    etAiModel.setText("");
                    setAiApiKeyValue(false, null);
                }
                chooseMode(MODE_CUSTOM);
                hideTestStatus();
                Toast.makeText(AiConfigActivity.this,
                        R.string.ai_config_add_provider_deleted, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(ApiException error) {
                setRequestBusy(false);
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                Toast.makeText(AiConfigActivity.this,
                        getString(R.string.ai_config_save_failed,
                                error == null ? "" : error.getMessage()),
                        Toast.LENGTH_LONG).show();
            }
        });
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
