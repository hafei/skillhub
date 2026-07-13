package com.iflytek.skillhub.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WebhookEndpointRequest(
        @NotBlank(message = "{validation.webhook.name.notBlank}")
        @Size(max = 64, message = "{validation.webhook.name.size}")
        String name,

        @NotBlank(message = "{validation.webhook.url.notBlank}")
        @Size(max = 1024, message = "{validation.webhook.url.size}")
        String url,

        @NotBlank(message = "{validation.webhook.events.notBlank}")
        @Size(max = 1024, message = "{validation.webhook.events.size}")
        String events,

        boolean active
) {}
