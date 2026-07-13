package com.iflytek.skillhub.task;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.service.WebhookService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Component
public class WebhookQueueConsumer implements InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(WebhookQueueConsumer.class);
    private static final String QUEUE_KEY = "skillhub:webhook:queue";

    private final StringRedisTemplate redisTemplate;
    private final WebhookService webhookService;
    private final ObjectMapper objectMapper;
    private ExecutorService executorService;
    private volatile boolean running = true;

    public WebhookQueueConsumer(StringRedisTemplate redisTemplate,
                                WebhookService webhookService,
                                ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.webhookService = webhookService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterPropertiesSet() {
        if (redisTemplate == null) {
            log.warn("StringRedisTemplate is null, WebhookQueueConsumer will not start.");
            return;
        }
        try {
            if (redisTemplate.opsForList() == null) {
                log.warn("redisTemplate.opsForList() is null (possibly mock in tests), WebhookQueueConsumer will not start.");
                return;
            }
        } catch (Exception e) {
            log.warn("Failed to access redisTemplate.opsForList() (possibly mock in tests): {}. WebhookQueueConsumer will not start.", e.getMessage());
            return;
        }
        this.executorService = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "webhook-queue-consumer");
            thread.setDaemon(true);
            return thread;
        });
        this.executorService.submit(this::consumeQueue);
    }

    private void consumeQueue() {
        while (running) {
            try {
                if (redisTemplate.opsForList() == null) {
                    log.warn("redisTemplate.opsForList() is null, WebhookQueueConsumer thread will exit.");
                    break;
                }
                String taskJson = redisTemplate.opsForList().rightPop(QUEUE_KEY, 5, TimeUnit.SECONDS);
                if (taskJson == null || taskJson.isBlank()) {
                    continue;
                }

                try {
                    JsonNode node = objectMapper.readTree(taskJson);
                    Long endpointId = node.get("endpointId").asLong();
                    String eventType = node.get("eventType").asText();
                    String eventId = node.get("eventId").asText();
                    String payload = node.get("payload").asText();
                    int attempt = node.has("attempt") ? node.get("attempt").asInt() : 0;

                    webhookService.deliverSync(endpointId, eventType, eventId, payload, attempt);
                } catch (Exception e) {
                    log.error("Failed to parse and process webhook queue task: {}", taskJson, e);
                }
            } catch (Exception e) {
                log.error("Error occurred while polling webhook queue from Redis", e);
                try {
                    Thread.sleep(1000); // 避免 Redis 连接等异常导致高频空转
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 5000)
    public void pollDelayedQueue() {
        if (redisTemplate == null) return;
        try {
            if (redisTemplate.opsForZSet() == null) {
                return;
            }
            String delayedKey = "skillhub:webhook:delayed_queue";
            long now = System.currentTimeMillis();
            java.util.Set<String> expiredTasks = redisTemplate.opsForZSet().rangeByScore(delayedKey, 0, now);
            if (expiredTasks != null && !expiredTasks.isEmpty()) {
                for (String taskJson : expiredTasks) {
                    Long removed = redisTemplate.opsForZSet().remove(delayedKey, taskJson);
                    if (removed != null && removed > 0) {
                        redisTemplate.opsForList().leftPush(QUEUE_KEY, taskJson);
                    }
                }
            }
        } catch (Exception e) {
            log.error("Error occurred while polling webhook delayed queue from Redis", e);
        }
    }

    @Override
    public void destroy() {
        this.running = false;
        if (this.executorService != null) {
            this.executorService.shutdown();
            try {
                if (!this.executorService.awaitTermination(5, TimeUnit.SECONDS)) {
                    this.executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                this.executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}
