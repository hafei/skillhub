package com.iflytek.skillhub.infra.jpa;

import com.iflytek.skillhub.domain.webhook.WebhookEndpoint;
import com.iflytek.skillhub.domain.webhook.WebhookEndpointRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface WebhookEndpointJpaRepository extends JpaRepository<WebhookEndpoint, Long>, WebhookEndpointRepository {

    @Override
    @Query("select w from WebhookEndpoint w where w.scope = 'GLOBAL'")
    List<WebhookEndpoint> findGlobalEndpoints();

    @Override
    @Query("select w from WebhookEndpoint w where w.scope = 'NAMESPACE' and w.namespaceId = :namespaceId")
    List<WebhookEndpoint> findNamespaceEndpoints(@Param("namespaceId") Long namespaceId);
}
