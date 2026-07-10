package com.iflytek.skillhub.infra.jpa;

import com.iflytek.skillhub.domain.webhook.WebhookDeliveryLog;
import com.iflytek.skillhub.domain.webhook.WebhookDeliveryLogRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface WebhookDeliveryLogJpaRepository extends JpaRepository<WebhookDeliveryLog, Long>, WebhookDeliveryLogRepository {

    @Override
    Page<WebhookDeliveryLog> findByEndpointId(Long endpointId, Pageable pageable);
}
