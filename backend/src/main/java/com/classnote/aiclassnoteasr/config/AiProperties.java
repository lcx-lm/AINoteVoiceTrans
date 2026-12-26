package com.classnote.aiclassnoteasr.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    private String configSecret = "";
    private Asr asr = new Asr();
    private Llm llm = new Llm();
    private Worker worker = new Worker();

    public String getConfigSecret() { return configSecret; }
    public void setConfigSecret(String configSecret) { this.configSecret = configSecret; }

    public Asr getAsr() { return asr; }
    public void setAsr(Asr asr) { this.asr = asr; }

    public Llm getLlm() { return llm; }
    public void setLlm(Llm llm) { this.llm = llm; }

    public Worker getWorker() { return worker; }
    public void setWorker(Worker worker) { this.worker = worker; }

    public static class Asr {
        private String endpoint = "https://api.siliconflow.cn/v1/audio/transcriptions";
        private String apiKey = "";
        private String provider = "siliconflow";
        private String model = "FunAudioLLM/SenseVoiceSmall";
        private String language = "zh";
        private boolean plainMode = true;
        private int timeoutSeconds = 180;
        private String streamProvider = "aliyun";
        private String streamEndpoint = "wss://dashscope.aliyuncs.com/api-ws/v1/inference";
        private String streamApiKey = "";
        private String streamModel = "paraformer-realtime-v2";

        public String getStreamProvider() { return streamProvider; }
        public void setStreamProvider(String streamProvider) { this.streamProvider = streamProvider; }
        public String getStreamEndpoint() { return streamEndpoint; }
        public void setStreamEndpoint(String streamEndpoint) { this.streamEndpoint = streamEndpoint; }
        public String getStreamApiKey() { return streamApiKey; }
        public void setStreamApiKey(String streamApiKey) { this.streamApiKey = streamApiKey; }
        public String getStreamModel() { return streamModel; }
        public void setStreamModel(String streamModel) { this.streamModel = streamModel; }

        public String getEndpoint() { return endpoint; }
        public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public String getLanguage() { return language; }
        public void setLanguage(String language) { this.language = language; }
        public boolean isPlainMode() { return plainMode; }
        public void setPlainMode(boolean plainMode) { this.plainMode = plainMode; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    }

    public static class Llm {
        private String endpoint = "https://api.deepseek.com/chat/completions";
        private String apiKey = "";
        private String provider = "deepseek";
        private String model = "deepseek-flash";
        private int temperatureMilli = 200;
        private int maxOutputTokens = 4096;
        private int timeoutSeconds = 120;
        private List<String> allowedModels = new ArrayList<>(List.of("deepseek-chat", "deepseek-reasoner"));

        public List<String> getAllowedModels() { return allowedModels; }
        public void setAllowedModels(List<String> allowedModels) { this.allowedModels = allowedModels; }

        public String getEndpoint() { return endpoint; }
        public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public int getTemperatureMilli() { return temperatureMilli; }
        public void setTemperatureMilli(int temperatureMilli) { this.temperatureMilli = temperatureMilli; }
        public int getMaxOutputTokens() { return maxOutputTokens; }
        public void setMaxOutputTokens(int maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    }

    public static class Worker {
        private boolean enabled = true;
        private int leaseSeconds = 60;
        private int heartbeatIntervalMs = 10000;
        private int pollIntervalMs = 2000;
        private int chunkChars = 6000;
        private int maxChunkChars = 12000;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getLeaseSeconds() { return leaseSeconds; }
        public void setLeaseSeconds(int leaseSeconds) { this.leaseSeconds = leaseSeconds; }
        public int getHeartbeatIntervalMs() { return heartbeatIntervalMs; }
        public void setHeartbeatIntervalMs(int heartbeatIntervalMs) { this.heartbeatIntervalMs = heartbeatIntervalMs; }
        public int getPollIntervalMs() { return pollIntervalMs; }
        public void setPollIntervalMs(int pollIntervalMs) { this.pollIntervalMs = pollIntervalMs; }
        public int getChunkChars() { return chunkChars; }
        public void setChunkChars(int chunkChars) { this.chunkChars = chunkChars; }
        public int getMaxChunkChars() { return maxChunkChars; }
        public void setMaxChunkChars(int maxChunkChars) { this.maxChunkChars = maxChunkChars; }
    }
}
