package com.iflytek.skillhub.dto;

import java.time.Instant;

public record WebhookEndpointResponse(
        Long id,
        String url,
        String secret,
        boolean active,
        String events,
        String scope,
        Long namespaceId,
        String creatorId,
        Instant createdAt,
        Instant updatedAt
) {}
