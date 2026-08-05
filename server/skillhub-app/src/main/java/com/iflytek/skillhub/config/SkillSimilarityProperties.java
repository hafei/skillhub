package com.iflytek.skillhub.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "skillhub.similarity")
public class SkillSimilarityProperties {

    private boolean enabled = true;
    private SimilarityMode mode = SimilarityMode.ENFORCE;
    private double threshold = 0.88;
    private int topK = 5;
    private OpenAiProperties openai = new OpenAiProperties();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public SimilarityMode getMode() {
        return mode;
    }

    public void setMode(SimilarityMode mode) {
        this.mode = mode;
    }

    public double getThreshold() {
        return threshold;
    }

    public void setThreshold(double threshold) {
        this.threshold = threshold;
    }

    public int getTopK() {
        return topK;
    }

    public void setTopK(int topK) {
        this.topK = topK;
    }

    public OpenAiProperties getOpenai() {
        return openai;
    }

    public void setOpenai(OpenAiProperties openai) {
        this.openai = openai;
    }

    public static class OpenAiProperties {
        private String baseUrl = "http://localhost:8000/v1";
        private String model = "Qwen3-Embedding-8B";
        private String apiKey = "EMPTY";
        private int timeoutMs = 3000;

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public int getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(int timeoutMs) {
            this.timeoutMs = timeoutMs;
        }
    }

    public enum SimilarityMode {
        OFF, DRY_RUN, ENFORCE
    }
}
