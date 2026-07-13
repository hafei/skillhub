package com.iflytek.skillhub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.data.redis.core.StringRedisTemplate;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);
    private static final int MAX_RETRIES = 5;
    private static final long[] RETRY_BACKOFF_MS = {1000L, 5000L, 15000L, 30000L, 60000L};
    private static final String AES_KEY = "SkillHubWebHookK"; // 16 bytes for AES-128

    private final WebhookEndpointRepository webhookEndpointRepository;
    private final WebhookDeliveryLogRepository webhookDeliveryLogRepository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private io.micrometer.core.instrument.MeterRegistry meterRegistry;

    public WebhookService(WebhookEndpointRepository webhookEndpointRepository,
                          WebhookDeliveryLogRepository webhookDeliveryLogRepository,
                          StringRedisTemplate redisTemplate,
                          ObjectMapper objectMapper) {
        this.webhookEndpointRepository = webhookEndpointRepository;
        this.webhookDeliveryLogRepository = webhookDeliveryLogRepository;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @Transactional
    public WebhookEndpointResponse createEndpoint(WebhookEndpointRequest request, String creatorId, WebhookScope scope, Long namespaceId) {
        validateUrl(request.url());
        Instant now = Instant.now();
        WebhookEndpoint endpoint = new WebhookEndpoint(
                request.name(),
                request.url(),
                request.active(),
                request.events(),
                scope,
                namespaceId,
                creatorId,
                now,
                now
        );
        WebhookEndpoint saved = webhookEndpointRepository.save(endpoint);
        return toResponse(saved);
    }

    @Transactional
    public WebhookEndpointResponse updateEndpoint(Long id, WebhookEndpointRequest request, WebhookScope scope, Long namespaceId) {
        WebhookEndpoint endpoint = getEndpointOrThrow(id, scope, namespaceId);
        validateUrl(request.url());

        endpoint.update(
                request.name(),
                request.url(),
                request.events(),
                request.active(),
                Instant.now()
        );
        WebhookEndpoint saved = webhookEndpointRepository.save(endpoint);
        return toResponse(saved);
    }

    @Transactional
    public void deleteEndpoint(Long id, WebhookScope scope, Long namespaceId) {
        WebhookEndpoint endpoint = getEndpointOrThrow(id, scope, namespaceId);
        webhookEndpointRepository.delete(endpoint);
    }

    @Transactional(readOnly = true)
    public WebhookEndpointResponse getEndpoint(Long id, WebhookScope scope, Long namespaceId) {
        WebhookEndpoint endpoint = getEndpointOrThrow(id, scope, namespaceId);
        return toResponse(endpoint);
    }

    @Transactional(readOnly = true)
    public List<WebhookEndpointResponse> listEndpoints(WebhookScope scope, Long namespaceId) {
        List<WebhookEndpoint> endpoints = (scope == WebhookScope.GLOBAL)
                ? webhookEndpointRepository.findGlobalEndpoints()
                : webhookEndpointRepository.findNamespaceEndpoints(namespaceId);
        return endpoints.stream()
                .map(e -> toResponse(e))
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

    public void deliverAsync(Long endpointId, String eventType, String eventId, String payload) {
        try {
            Map<String, Object> taskMap = new LinkedHashMap<>();
            taskMap.put("endpointId", endpointId);
            taskMap.put("eventType", eventType);
            taskMap.put("eventId", eventId);
            taskMap.put("payload", payload);
            String taskJson = objectMapper.writeValueAsString(taskMap);
            redisTemplate.opsForList().leftPush("skillhub:webhook:queue", taskJson);
        } catch (Exception e) {
            log.error("Failed to enqueue webhook delivery task to Redis, endpointId: {}", endpointId, e);
        }
    }

    @Transactional
    public void deliverSync(Long endpointId, String eventType, String eventId, String payload, int currentAttempt) {
        WebhookEndpoint endpoint = webhookEndpointRepository.findById(endpointId).orElse(null);
        if (endpoint == null || !endpoint.isActive()) {
            return;
        }

        int attempt = currentAttempt + 1;
        boolean success = false;
        long durationMs = 0;
        Integer responseStatus = null;
        String responseBody = null;
        String requestHeaders = null;
        String deliveryId = UUID.randomUUID().toString();
        String finalPayload = payload;

        // 按照 System Design 重建标准 Envelope 数据包
        try {
            com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(payload);
            if (root.has("eventId")) {
                String operatorId = root.has("operatorId") ? root.get("operatorId").asText() : "system";
                com.fasterxml.jackson.databind.JsonNode dataNode = root.get("data");
                String eventTimestamp = root.has("timestamp") ? root.get("timestamp").asText() : Instant.now().toString();

                Map<String, Object> envelope = new LinkedHashMap<>();
                envelope.put("id", eventId);
                envelope.put("event", eventType);
                envelope.put("timestamp", eventTimestamp);
                envelope.put("delivery_id", deliveryId);

                Map<String, Object> source = new LinkedHashMap<>();
                source.put("platform", "skillhub");
                source.put("version", "1.0");
                envelope.put("source", source);

                Map<String, Object> actor = new LinkedHashMap<>();
                actor.put("id", operatorId);
                actor.put("type", "system".equalsIgnoreCase(operatorId) || "admin".equalsIgnoreCase(operatorId) ? "system" : "user");
                envelope.put("actor", actor);

                envelope.put("data", dataNode);

                finalPayload = objectMapper.writeValueAsString(envelope);
            }
        } catch (Exception e) {
            log.warn("Failed to parse and rebuild payload to standard envelope, will send original payload", e);
        }

        long start = System.currentTimeMillis();
        try {
            String timestamp = String.valueOf(Instant.now().getEpochSecond());

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint.getUrl()))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("X-SkillHub-Timestamp", timestamp)
                    .header("X-SkillHub-Delivery", deliveryId)
                    .header("X-SkillHub-Event", eventType)
                    .header("User-Agent", "SkillHub-Webhook/1.0")
                    .POST(HttpRequest.BodyPublishers.ofString(finalPayload, StandardCharsets.UTF_8));

            HttpRequest request = reqBuilder.build();

            requestHeaders = String.format("POST %s\nContent-Type: application/json\nX-SkillHub-Timestamp: %s\nX-SkillHub-Delivery: %s\nX-SkillHub-Event: %s",
                    endpoint.getUrl(), timestamp, deliveryId, eventType);

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            durationMs = System.currentTimeMillis() - start;
            responseStatus = response.statusCode();
            responseBody = truncate(response.body(), 2000);

            if (responseStatus >= 200 && responseStatus < 300) {
                success = true;
            } else {
                log.warn("Webhook delivery failed with status code: {}, endpoint: {}, attempt: {}",
                        responseStatus, endpoint.getUrl(), attempt);
            }
        } catch (Exception e) {
            durationMs = System.currentTimeMillis() - start;
            responseStatus = null;
            responseBody = truncate(e.getMessage() != null ? e.getMessage() : e.getClass().getName(), 2000);
            log.warn("Webhook delivery failed with exception: {}, endpoint: {}, attempt: {}",
                    e.getMessage(), endpoint.getUrl(), attempt);
        }

        saveLog(endpointId, eventId, deliveryId, eventType, finalPayload, requestHeaders, responseStatus, responseBody, durationMs, success);

        // 指标上报
        if (meterRegistry != null) {
            try {
                meterRegistry.counter("webhook.deliveries.total", "event_type", eventType, "status", success ? "success" : "fail").increment();
                if (success) {
                    meterRegistry.timer("webhook.deliveries.duration").record(durationMs, java.util.concurrent.TimeUnit.MILLISECONDS);
                }
                if (attempt > 1) {
                    meterRegistry.counter("webhook.retries.total").increment();
                }
            } catch (Exception ex) {
                log.warn("Failed to report micrometer metrics", ex);
            }
        }

        // 第 1 次投递失败时，我们在当前线程内立即重试一次以应对偶发网络抖动
        if (!success && attempt == 1) {
            log.info("Webhook first attempt failed, performing immediate retry in current thread for endpointId: {}", endpointId);
            int nextAttempt = attempt + 1;
            long retryStart = System.currentTimeMillis();
            String retryDeliveryId = UUID.randomUUID().toString();
            try {
                String timestamp = String.valueOf(Instant.now().getEpochSecond());

                String retryPayload = finalPayload;
                try {
                    com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(finalPayload);
                    if (root.isObject() && root.has("delivery_id")) {
                        ((com.fasterxml.jackson.databind.node.ObjectNode) root).put("delivery_id", retryDeliveryId);
                        retryPayload = objectMapper.writeValueAsString(root);
                    }
                } catch (Exception e) {
                    // ignore
                }

                HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint.getUrl()))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .header("X-SkillHub-Timestamp", timestamp)
                        .header("X-SkillHub-Delivery", retryDeliveryId)
                        .header("X-SkillHub-Event", eventType)
                        .header("User-Agent", "SkillHub-Webhook/1.0")
                        .POST(HttpRequest.BodyPublishers.ofString(retryPayload, StandardCharsets.UTF_8));

                HttpRequest request = reqBuilder.build();
                requestHeaders = String.format("POST %s\nContent-Type: application/json\nX-SkillHub-Timestamp: %s\nX-SkillHub-Delivery: %s\nX-SkillHub-Event: %s",
                        endpoint.getUrl(), timestamp, retryDeliveryId, eventType);

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                durationMs = System.currentTimeMillis() - retryStart;
                responseStatus = response.statusCode();
                responseBody = truncate(response.body(), 2000);

                if (responseStatus >= 200 && responseStatus < 300) {
                    success = true;
                } else {
                    log.warn("Webhook delivery failed in immediate retry with status code: {}, endpoint: {}, attempt: {}",
                            responseStatus, endpoint.getUrl(), nextAttempt);
                }
            } catch (Exception e) {
                durationMs = System.currentTimeMillis() - retryStart;
                responseStatus = null;
                responseBody = truncate(e.getMessage() != null ? e.getMessage() : e.getClass().getName(), 2000);
                log.warn("Webhook delivery failed in immediate retry with exception: {}, endpoint: {}, attempt: {}",
                        e.getMessage(), endpoint.getUrl(), nextAttempt);
            }

            saveLog(endpointId, eventId, retryDeliveryId, eventType, finalPayload, requestHeaders, responseStatus, responseBody, durationMs, success);
            attempt = nextAttempt;
        }

        // 重试投递的处理
        if (!success) {
            if (attempt < MAX_RETRIES) {
                long delayMs = getDelayMs(attempt);
                enqueueDelayedRetry(endpointId, eventType, eventId, payload, attempt, delayMs);
            } else {
                try {
                    endpoint.setActive(false);
                    webhookEndpointRepository.save(endpoint);
                    log.warn("Webhook endpoint {} suspended (active=false) after exhausting all {} retries.", endpointId, attempt);
                } catch (Exception e) {
                    log.error("Failed to auto-suspend webhook endpoint {}", endpointId, e);
                }
            }
        }
    }

    private long getDelayMs(int attempt) {
        if (attempt == 2) return 30 * 1000L;
        if (attempt == 3) return 5 * 60 * 1000L;
        if (attempt == 4) return 30 * 60 * 1000L;
        if (attempt == 5) return 2 * 60 * 60 * 1000L;
        return 0L;
    }

    private void enqueueDelayedRetry(Long endpointId, String eventType, String eventId, String payload, int attempt, long delayMs) {
        try {
            Map<String, Object> taskMap = new LinkedHashMap<>();
            taskMap.put("endpointId", endpointId);
            taskMap.put("eventType", eventType);
            taskMap.put("eventId", eventId);
            taskMap.put("payload", payload);
            taskMap.put("attempt", attempt);
            String taskJson = objectMapper.writeValueAsString(taskMap);
            long runTime = System.currentTimeMillis() + delayMs;
            redisTemplate.opsForZSet().add("skillhub:webhook:delayed_queue", taskJson, runTime);
            log.info("Enqueued webhook delayed retry for endpointId: {}, attempt: {}, delay: {}ms", endpointId, attempt, delayMs);
        } catch (Exception e) {
            log.error("Failed to enqueue webhook delayed retry, endpointId: {}", endpointId, e);
        }
    }

    private void saveLog(Long endpointId, String eventId, String deliveryId, String eventType, String payload,
                         String requestHeaders, Integer responseStatus, String responseBody,
                         long durationMs, boolean success) {
        WebhookDeliveryLog deliveryLog = new WebhookDeliveryLog(
                endpointId,
                eventId,
                deliveryId,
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

    @org.springframework.scheduling.annotation.Scheduled(cron = "0 0 2 * * ?")
    @Transactional
    public void cleanupExpiredLogs() {
        log.info("Starting scheduled cleanup of expired webhook delivery logs...");
        try {
            Instant sevenDaysAgo = Instant.now().minus(java.time.Duration.ofDays(7));
            Instant thirtyDaysAgo = Instant.now().minus(java.time.Duration.ofDays(30));

            webhookDeliveryLogRepository.deleteBySuccessAndDeliveredAtBefore(true, sevenDaysAgo);
            webhookDeliveryLogRepository.deleteBySuccessAndDeliveredAtBefore(false, thirtyDaysAgo);

            log.info("Webhook logs cleanup completed successfully.");
        } catch (Exception e) {
            log.error("Failed to perform scheduled webhook logs cleanup", e);
        }
    }

    private String truncate(String text, int maxLength) {
        if (text == null) return null;
        return text.length() <= maxLength ? text : text.substring(0, maxLength) + "...[truncated]";
    }

    private WebhookEndpointResponse toResponse(WebhookEndpoint endpoint) {
        return new WebhookEndpointResponse(
                endpoint.getId(),
                endpoint.getName(),
                endpoint.getUrl(),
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
                log.getDeliveryId(),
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
