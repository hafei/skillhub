package com.iflytek.skillhub.infrastructure.similarity;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public class OpenAiEmbeddingDto {

    public record Request(
        @JsonProperty("model") String model,
        @JsonProperty("input") String input,
        @JsonProperty("encoding_format") String encodingFormat
    ) {
        public Request(String model, String input) {
            this(model, input, "float");
        }
    }

    public record Response(
        @JsonProperty("object") String object,
        @JsonProperty("data") List<EmbeddingData> data,
        @JsonProperty("model") String model,
        @JsonProperty("usage") Usage usage
    ) {}

    public record EmbeddingData(
        @JsonProperty("object") String object,
        @JsonProperty("index") int index,
        @JsonProperty("embedding") float[] embedding
    ) {}

    public record Usage(
        @JsonProperty("prompt_tokens") int promptTokens,
        @JsonProperty("total_tokens") int totalTokens
    ) {}
}
