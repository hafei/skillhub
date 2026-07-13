package com.iflytek.skillhub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;
import com.iflytek.skillhub.domain.webhook.*;
import com.iflytek.skillhub.dto.WebhookEndpointRequest;
import com.iflytek.skillhub.dto.WebhookEndpointResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WebhookServiceTest {

    @Mock
    private WebhookEndpointRepository webhookEndpointRepository;

    @Mock
    private WebhookDeliveryLogRepository webhookDeliveryLogRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ObjectMapper objectMapper;

    private WebhookService webhookService;

    @BeforeEach
    void setUp() {
        webhookService = new WebhookService(webhookEndpointRepository, webhookDeliveryLogRepository, redisTemplate, objectMapper);
    }

    @Test
    void createEndpoint_success() {
        WebhookEndpointRequest request = new WebhookEndpointRequest(
                "My Webhook", "https://my-webhook.com/api", "skill.published", true
        );
        when(webhookEndpointRepository.save(any(WebhookEndpoint.class))).thenAnswer(invocation -> invocation.getArgument(0));

        WebhookEndpointResponse response = webhookService.createEndpoint(request, "user1", WebhookScope.GLOBAL, null);

        assertNotNull(response);
        assertEquals("My Webhook", response.name());
        assertEquals("https://my-webhook.com/api", response.url());
        assertEquals("GLOBAL", response.scope());
        verify(webhookEndpointRepository).save(any(WebhookEndpoint.class));
    }

    @Test
    void createEndpoint_invalidUrlScheme_throwsException() {
        WebhookEndpointRequest request = new WebhookEndpointRequest(
                "My Webhook", "ftp://my-webhook.com/api", "skill.published", true
        );
        assertThrows(DomainBadRequestException.class, () ->
                webhookService.createEndpoint(request, "user1", WebhookScope.GLOBAL, null));
    }

    @Test
    void deleteEndpoint_success() {
        WebhookEndpoint endpoint = mock(WebhookEndpoint.class);
        when(endpoint.getScope()).thenReturn(WebhookScope.GLOBAL);
        when(webhookEndpointRepository.findById(1L)).thenReturn(Optional.of(endpoint));

        webhookService.deleteEndpoint(1L, WebhookScope.GLOBAL, null);

        verify(webhookEndpointRepository).delete(endpoint);
    }
}

