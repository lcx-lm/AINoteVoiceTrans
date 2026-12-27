package com.classnote.app.model;

import java.util.ArrayList;
import java.util.List;

public class AiConfigData {

    private String mode;
    private String provider;
    private String baseUrl;
    private String model;
    private boolean hasApiKey;
    private String apiKeyMasked;
    private Integer temperatureMilli;
    private Integer maxOutputTokens;
    private String defaultProvider;
    private String defaultBaseUrl;
    private String defaultModel;
    private List<String> allowedModels = new ArrayList<>();
    private boolean defaultConfigured;
    /** 已保存的自定义服务商列表（不含明文 Key）。 */
    private List<ProviderView> providers = new ArrayList<>();
    /** 当前引用的自定义服务商 id，可空。 */
    private String providerId;

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public boolean isHasApiKey() { return hasApiKey; }
    public void setHasApiKey(boolean hasApiKey) { this.hasApiKey = hasApiKey; }

    public String getApiKeyMasked() { return apiKeyMasked; }
    public void setApiKeyMasked(String apiKeyMasked) { this.apiKeyMasked = apiKeyMasked; }

    public Integer getTemperatureMilli() { return temperatureMilli; }
    public void setTemperatureMilli(Integer temperatureMilli) { this.temperatureMilli = temperatureMilli; }

    public Integer getMaxOutputTokens() { return maxOutputTokens; }
    public void setMaxOutputTokens(Integer maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }

    public String getDefaultProvider() { return defaultProvider; }
    public void setDefaultProvider(String defaultProvider) { this.defaultProvider = defaultProvider; }

    public String getDefaultBaseUrl() { return defaultBaseUrl; }
    public void setDefaultBaseUrl(String defaultBaseUrl) { this.defaultBaseUrl = defaultBaseUrl; }

    public String getDefaultModel() { return defaultModel; }
    public void setDefaultModel(String defaultModel) { this.defaultModel = defaultModel; }

    public List<String> getAllowedModels() { return allowedModels; }
    public void setAllowedModels(List<String> allowedModels) { this.allowedModels = allowedModels; }

    public boolean isDefaultConfigured() { return defaultConfigured; }
    public void setDefaultConfigured(boolean defaultConfigured) { this.defaultConfigured = defaultConfigured; }

    public List<ProviderView> getProviders() { return providers; }
    public void setProviders(List<ProviderView> providers) {
        this.providers = providers == null ? new ArrayList<>() : providers;
    }

    public String getProviderId() { return providerId; }
    public void setProviderId(String providerId) { this.providerId = providerId; }

    /** 单条自定义服务商的公开视图。 */
    public static class ProviderView {
        private String id;
        private String name;
        private String provider;
        private String baseUrl;
        private String model;
        private boolean hasApiKey;
        private String apiKeyMasked;

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }

        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }

        public boolean isHasApiKey() { return hasApiKey; }
        public void setHasApiKey(boolean hasApiKey) { this.hasApiKey = hasApiKey; }

        public String getApiKeyMasked() { return apiKeyMasked; }
        public void setApiKeyMasked(String apiKeyMasked) { this.apiKeyMasked = apiKeyMasked; }
    }
}
