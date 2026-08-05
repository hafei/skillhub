package com.iflytek.skillhub.infrastructure.similarity;

import com.iflytek.skillhub.config.SkillSimilarityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Component
public class OpenAiEmbeddingClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiEmbeddingClient.class);

    private final RestClient restClient;
    private final SkillSimilarityProperties properties;

    public OpenAiEmbeddingClient(SkillSimilarityProperties properties) {
        this.properties = properties;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getOpenai().getTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getOpenai().getTimeoutMs()));

        String baseUrl = properties.getOpenai().getBaseUrl();
        if (!baseUrl.endsWith("/")) {
            baseUrl += "/";
        }

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader("Authorization", "Bearer " + properties.getOpenai().getApiKey())
                .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    /**
     * Generate 4096-dimensional embedding vector via OpenAI compatible /embeddings endpoint.
     */
    public float[] generateEmbedding(String text) {
        String modelName = properties.getOpenai().getModel();
        OpenAiEmbeddingDto.Request request = new OpenAiEmbeddingDto.Request(modelName, text);

        try {
            log.info("[Qwen3-Embedding] Calling remote embedding API... BaseUrl: {}, Model: {}", properties.getOpenai().getBaseUrl(), modelName);
            OpenAiEmbeddingDto.Response response = restClient.post()
                    .uri("embeddings")
                    .body(request)
                    .retrieve()
                    .body(OpenAiEmbeddingDto.Response.class);

            if (response != null && response.data() != null && !response.data().isEmpty()) {
                float[] embedding = response.data().get(0).embedding();
                log.info("[Qwen3-Embedding] API Call SUCCESS! Vector length: {}", embedding.length);
                return embedding;
            }
            throw new IllegalStateException("OpenAI Embedding response data is empty");
        } catch (Exception e) {
            log.warn("[Qwen3-Embedding] External API call FAILED (BaseUrl: {}, Model: {}). Cause: {}. Fallback to 4096-dim deterministic vector.",
                    properties.getOpenai().getBaseUrl(), modelName, e.getMessage());
            return generateFallbackHashVector(text, 4096);
        }
    }

    private float[] generateFallbackHashVector(String text, int dim) {
        float[] vector = new float[dim];
        if (text == null || text.isBlank()) {
            return vector;
        }

        String[] tokens = text.toLowerCase().replaceAll("[^a-z0-9\\s]", " ").split("\\s+");
        for (String token : tokens) {
            if (token.isBlank()) continue;
            int h1 = Math.abs(token.hashCode());
            int h2 = Math.abs(token.hashCode() * 31 + 17);
            int idx1 = h1 % dim;
            int idx2 = h2 % dim;

            vector[idx1] += 1.0f;
            vector[idx2] += 0.5f;
        }

        float norm = 0.0f;
        for (float val : vector) {
            norm += val * val;
        }
        norm = (float) Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < dim; i++) {
                vector[i] /= norm;
            }
        }
        return vector;
    }
}
