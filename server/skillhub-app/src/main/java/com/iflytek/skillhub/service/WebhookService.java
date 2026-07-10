package com.iflytek.skillhub.service;

import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;
import com.iflytek.skillhub.domain.shared.exception.DomainNotFoundException;
import com.iflytek.skillhub.domain.webhook.WebhookDeliveryLog;
import com.iflytek.skillhub.domain.webhook.WebhookDeliveryLogRepository;
import com.iflytek.skillhub.domain.webhook.WebhookEndpoint;
import com.iflytek.skillhub.domain.webhook.WebhookEndpointRepository;
import com.iflytek.skillhub.domain.webhook.WebhookScope;
import com.iflytek.skillhub.dto.WebhookDeliveryLogResponse;
import com.iflytek.skillhub.dto.WebhookEndpointRequest;
import com.iflytek.skillhub.dto.WebhookEndpointResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);
    private static final int MAX_RETRIES = 3;
    private static final long[] RETRY_BACKOFF_MS = {1000L, 3000L, 10000L};

    private final WebhookEndpointRepository webhookEndpointRepository;
    private final WebhookDeliveryLogRepository webhookDeliveryLogRepository;
    private final HttpClient httpClient;

    public WebhookService(WebhookEndpointRepository webhookEndpointRepository,
                          WebhookDeliveryLogRepository webhookDeliveryLogRepository) {
        this.webhookEndpointRepository = webhookEndpointRepository;
        this.webhookDeliveryLogRepository = webhookDeliveryLogRepository;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @Transactional
    public WebhookEndpointResponse createEndpoint(WebhookEndpointRequest request, String creatorId, WebhookScope scope, Long namespaceId) {
        validateUrl(request.url());
        String secret = (request.secret() == null || request.secret().isBlank())
                ? UUID.randomUUID().toString().replace("-", "")
                : request.secret();

        Instant now = Instant.now();
        WebhookEndpoint endpoint = new WebhookEndpoint(
                request.url(),
                secret,
                request.active(),
                request.events(),
                scope,
                namespaceId,
                creatorId,
                now,
                now
        );
        WebhookEndpoint saved = webhookEndpointRepository.save(endpoint);
        // 创建时返回明文 secret 仅此一次
        return toResponse(saved, saved.getSecret());
    }

    @Transactional
    public WebhookEndpointResponse updateEndpoint(Long id, WebhookEndpointRequest request, WebhookScope scope, Long namespaceId) {
        WebhookEndpoint endpoint = getEndpointOrThrow(id, scope, namespaceId);
        validateUrl(request.url());

        endpoint.update(
                request.url(),
                request.secret(),
                request.events(),
                request.active(),
                Instant.now()
        );
        WebhookEndpoint saved = webhookEndpointRepository.save(endpoint);
        return toResponse(saved, null); // 更新时不返回 secret
    }

    @Transactional
    public void deleteEndpoint(Long id, WebhookScope scope, Long namespaceId) {
        WebhookEndpoint endpoint = getEndpointOrThrow(id, scope, namespaceId);
        webhookEndpointRepository.delete(endpoint);
    }

    @Transactional(readOnly = true)
    public WebhookEndpointResponse getEndpoint(Long id, WebhookScope scope, Long namespaceId) {
        WebhookEndpoint endpoint = getEndpointOrThrow(id, scope, namespaceId);
        return toResponse(endpoint, null);
    }

    @Transactional(readOnly = true)
    public List<WebhookEndpointResponse> listEndpoints(WebhookScope scope, Long namespaceId) {
        List<WebhookEndpoint> endpoints = (scope == WebhookScope.GLOBAL)
                ? webhookEndpointRepository.findGlobalEndpoints()
                : webhookEndpointRepository.findNamespaceEndpoints(namespaceId);
        return endpoints.stream()
                .map(e -> toResponse(e, null))
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<WebhookDeliveryLogResponse> listLogs(Long endpointId, WebhookScope scope, Long namespaceId, Pageable pageable) {
        getEndpointOrThrow(endpointId, scope, namespaceId); // 权限与存在性校验
        Page<WebhookDeliveryLog> logs = webhookDeliveryLogRepository.findByEndpointId(endpointId, pageable);
        return logs.map(this::toLogResponse);
    }

    @Transactional
    public void sendTestWebhook(Long id, WebhookScope scope, Long namespaceId, String operatorId) {
        WebhookEndpoint endpoint = getEndpointOrThrow(id, scope, namespaceId);
        String eventId = UUID.randomUUID().toString();
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String payload = String.format("""
                {
                  "eventId": "%s",
                  "eventType": "test.ping",
                  "timestamp": "%s",
                  "operatorId": "%s",
                  "data": {
                    "message": "Hello from SkillHub Webhook Test!"
                  }
                }
                """, eventId, Instant.now().toString(), operatorId);

        deliverAsync(endpoint.getId(), "test.ping", eventId, payload);
    }

    @Async("skillhubEventExecutor")
    public void deliverAsync(Long endpointId, String eventType, String eventId, String payload) {
        WebhookEndpoint endpoint = webhookEndpointRepository.findById(endpointId).orElse(null);
        if (endpoint == null || !endpoint.isActive()) {
            return;
        }

        int attempt = 0;
        boolean success = false;
        long durationMs = 0;
        Integer responseStatus = null;
        String responseBody = null;
        String requestHeaders = null;

        while (attempt <= MAX_RETRIES && !success) {
            if (attempt > 0) {
                try {
                    Thread.sleep(RETRY_BACKOFF_MS[attempt - 1]);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.warn("Webhook delivery retry backoff interrupted", e);
                    break;
                }
            }

            attempt++;
            long start = System.currentTimeMillis();
            try {
                String timestamp = String.valueOf(Instant.now().getEpochSecond());
                String signature = calculateSignature(endpoint.getSecret(), timestamp, payload);

                HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint.getUrl()))
                        .timeout(Duration.ofSeconds(5))
                        .header("Content-Type", "application/json")
                        .header("X-Hub-Signature-256", "sha256=" + signature)
                        .header("X-Hub-Timestamp", timestamp)
                        .header("User-Agent", "SkillHub-Webhook-Dispatcher/1.0")
                        .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));

                HttpRequest request = reqBuilder.build();

                // 打印请求头部记录
                requestHeaders = String.format("POST %s\nContent-Type: application/json\nX-Hub-Signature-256: sha256=%s\nX-Hub-Timestamp: %s",
                        endpoint.getUrl(), signature, timestamp);

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                durationMs = System.currentTimeMillis() - start;
                responseStatus = response.statusCode();
                responseBody = truncate(response.body(), 2000);

                if (responseStatus >= 200 && responseStatus < 300) {
                    success = true;
                } else {
                    log.warn("Webhook delivery failed with status code: {}, endpoint: {}, attempt: {}",
                            responseStatus, endpoint.getUrl(), attempt);
                    // 4xx (except 408) is not retried
                    if (responseStatus >= 400 && responseStatus < 500 && responseStatus != 408) {
                        break;
                    }
                }
            } catch (Exception e) {
                durationMs = System.currentTimeMillis() - start;
                responseStatus = null;
                responseBody = truncate(e.getMessage() != null ? e.getMessage() : e.getClass().getName(), 2000);
                log.warn("Webhook delivery failed with exception: {}, endpoint: {}, attempt: {}",
                        e.getMessage(), endpoint.getUrl(), attempt);
            }
        }

        // 保存投递日志
        WebhookDeliveryLog deliveryLog = new WebhookDeliveryLog(
                endpointId,
                eventId,
                eventType,
                payload,
                requestHeaders,
                responseStatus,
                responseBody,
                durationMs,
                Instant.now(),
                success
        );
        try {
            webhookDeliveryLogRepository.save(deliveryLog);
        } catch (Exception e) {
            log.error("Failed to save webhook delivery log", e);
        }
    }

    private WebhookEndpoint getEndpointOrThrow(Long id, WebhookScope scope, Long namespaceId) {
        WebhookEndpoint endpoint = webhookEndpointRepository.findById(id)
                .orElseThrow(() -> new DomainNotFoundException("error.webhook.endpoint.notFound"));
        if (endpoint.getScope() != scope) {
            throw new DomainBadRequestException("error.webhook.endpoint.scopeMismatch");
        }
        if (scope == WebhookScope.NAMESPACE && !Objects.equals(endpoint.getNamespaceId(), namespaceId)) {
            throw new com.iflytek.skillhub.domain.shared.exception.DomainForbiddenException("error.webhook.endpoint.namespaceMismatch");
        }
        return endpoint;
    }

    private void validateUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new DomainBadRequestException("error.webhook.url.blank");
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new DomainBadRequestException("error.webhook.url.invalidScheme");
        }
        try {
            URI.create(url);
        } catch (Exception e) {
            throw new DomainBadRequestException("error.webhook.url.malformed");
        }
    }

    private String calculateSignature(String secret, String timestamp, String payload) {
        try {
            String algorithm = "HmacSHA256";
            SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), algorithm);
            Mac mac = Mac.getInstance(algorithm);
            mac.init(keySpec);
            String signPayload = timestamp + "." + payload;
            byte[] rawHmac = mac.doFinal(signPayload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(rawHmac);
        } catch (Exception e) {
            log.error("Failed to calculate hmac signature", e);
            return "";
        }
    }

    private String truncate(String text, int maxLength) {
        if (text == null) return null;
        return text.length() <= maxLength ? text : text.substring(0, maxLength) + "...[truncated]";
    }

    private WebhookEndpointResponse toResponse(WebhookEndpoint endpoint, String plainSecret) {
        String secretToShow = (plainSecret != null) ? plainSecret : "********";
        return new WebhookEndpointResponse(
                endpoint.getId(),
                endpoint.getUrl(),
                secretToShow,
                endpoint.isActive(),
                endpoint.getEvents(),
                endpoint.getScope().name(),
                endpoint.getNamespaceId(),
                endpoint.getCreatorId(),
                endpoint.getCreatedAt(),
                endpoint.getUpdatedAt()
        );
    }

    private WebhookDeliveryLogResponse toLogResponse(WebhookDeliveryLog log) {
        return new WebhookDeliveryLogResponse(
                log.getId(),
                log.getEndpointId(),
                log.getEventId(),
                log.getEventType(),
                log.getPayload(),
                log.getRequestHeaders(),
                log.getResponseStatus(),
                log.getResponseBody(),
                log.getDurationMs(),
                log.getDeliveredAt(),
                log.isSuccess()
        );
    }
}
