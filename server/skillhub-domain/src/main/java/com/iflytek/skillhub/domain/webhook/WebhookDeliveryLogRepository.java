package com.iflytek.skillhub.domain.webhook;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface WebhookDeliveryLogRepository {
    WebhookDeliveryLog save(WebhookDeliveryLog log);
    Page<WebhookDeliveryLog> findByEndpointId(Long endpointId, Pageable pageable);
    void deleteBySuccessAndDeliveredAtBefore(boolean success, java.time.Instant time);
}
