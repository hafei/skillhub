package com.iflytek.skillhub.domain.webhook;

import java.util.List;
import java.util.Optional;

public interface WebhookEndpointRepository {
    WebhookEndpoint save(WebhookEndpoint endpoint);
    Optional<WebhookEndpoint> findById(Long id);
    List<WebhookEndpoint> findGlobalEndpoints();
    List<WebhookEndpoint> findNamespaceEndpoints(Long namespaceId);
    void delete(WebhookEndpoint endpoint);
}
