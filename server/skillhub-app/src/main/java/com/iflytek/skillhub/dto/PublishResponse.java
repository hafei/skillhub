package com.iflytek.skillhub.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PublishResponse(
        Long skillId,
        String namespace,
        String slug,
        String version,
        String status,
        int fileCount,
        long totalSize,
        List<PublishResponse> items
) {
    public PublishResponse(Long skillId, String namespace, String slug, String version, String status, int fileCount, long totalSize) {
        this(skillId, namespace, slug, version, status, fileCount, totalSize, null);
    }
}
