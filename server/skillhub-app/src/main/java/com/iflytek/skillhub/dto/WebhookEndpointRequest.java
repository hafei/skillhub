package com.iflytek.skillhub.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WebhookEndpointRequest(
        @NotBlank(message = "{validation.webhook.url.notBlank}")
        @Size(max = 1024, message = "{validation.webhook.url.size}")
        String url,

        @Size(max = 256, message = "{validation.webhook.secret.size}")
        String secret,

        @NotBlank(message = "{validation.webhook.events.notBlank}")
        @Size(max = 1024, message = "{validation.webhook.events.size}")
        String events,

        boolean active
) {}
