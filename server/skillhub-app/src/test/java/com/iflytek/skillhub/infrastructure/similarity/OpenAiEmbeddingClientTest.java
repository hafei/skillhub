package com.iflytek.skillhub.infrastructure.similarity;

import com.iflytek.skillhub.config.SkillSimilarityProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiEmbeddingClientTest {

    private SkillSimilarityProperties properties;

    @BeforeEach
    void setUp() {
        properties = new SkillSimilarityProperties();
        properties.getOpenai().setBaseUrl("http://localhost:8000/v1");
        properties.getOpenai().setModel("Qwen3-Embedding-8B");
        properties.getOpenai().setTimeoutMs(500);
    }

    @Test
    void testClientInitialization() {
        OpenAiEmbeddingClient client = new OpenAiEmbeddingClient(properties);
        assertNotNull(client);
    }

    @Test
    void testGenerateEmbeddingHandlesFailureGracefully() {
        OpenAiEmbeddingClient client = new OpenAiEmbeddingClient(properties);
        // Connect to a non-existent port to trigger Exception and fallback
        float[] vector = client.generateEmbedding("Sample test text");
        assertNotNull(vector);
        assertEquals(4096, vector.length);
    }
}
