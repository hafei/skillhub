package com.iflytek.skillhub.dto;

import java.time.Instant;

public record WebhookDeliveryLogResponse(
        Long id,
        Long endpointId,
        String eventId,
        String deliveryId,
        String eventType,
        String payload,
        String requestHeaders,
        Integer responseStatus,
        String responseBody,
        Long durationMs,
        Instant deliveredAt,
        boolean success
) {}
