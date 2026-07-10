package com.iflytek.skillhub.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iflytek.skillhub.domain.event.*;
import com.iflytek.skillhub.domain.namespace.NamespaceRepository;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillRepository;
import com.iflytek.skillhub.domain.webhook.WebhookEndpoint;
import com.iflytek.skillhub.domain.webhook.WebhookEndpointRepository;
import com.iflytek.skillhub.service.WebhookService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Instant;
import java.util.*;

@Component
public class WebhookEventListener {

    private static final Logger log = LoggerFactory.getLogger(WebhookEventListener.class);

    private final WebhookEndpointRepository webhookEndpointRepository;
    private final WebhookService webhookService;
    private final SkillRepository skillRepository;
    private final NamespaceRepository namespaceRepository;
    private final ObjectMapper objectMapper;

    public WebhookEventListener(WebhookEndpointRepository webhookEndpointRepository,
                                  WebhookService webhookService,
                                  SkillRepository skillRepository,
                                  NamespaceRepository namespaceRepository,
                                  ObjectMapper objectMapper) {
        this.webhookEndpointRepository = webhookEndpointRepository;
        this.webhookService = webhookService;
        this.skillRepository = skillRepository;
        this.namespaceRepository = namespaceRepository;
        this.objectMapper = objectMapper;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSkillPublished(SkillPublishedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("versionId", event.versionId());
            data.put("publisherId", event.publisherId());
            dispatch("skill.published", skill.getNamespaceId(), event.publisherId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSkillVersionYanked(SkillVersionYankedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("versionId", event.versionId());
            data.put("actorUserId", event.actorUserId());
            dispatch("skill.yanked", skill.getNamespaceId(), event.actorUserId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSkillStatusChanged(SkillStatusChangedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("oldStatus", event.oldStatus().name());
            data.put("newStatus", event.newStatus().name());
            dispatch("skill.status_changed", skill.getNamespaceId(), "system", data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReviewSubmitted(ReviewSubmittedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("reviewId", event.reviewId());
            data.put("submitterId", event.submitterId());
            data.put("versionId", event.versionId());
            dispatch("review.submitted", event.namespaceId(), event.submitterId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReviewApproved(ReviewApprovedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("reviewId", event.reviewId());
            data.put("reviewerId", event.reviewerId());
            data.put("submitterId", event.submitterId());
            data.put("versionId", event.versionId());
            dispatch("review.approved", skill.getNamespaceId(), event.reviewerId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReviewRejected(ReviewRejectedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("reviewId", event.reviewId());
            data.put("reviewerId", event.reviewerId());
            data.put("submitterId", event.submitterId());
            data.put("versionId", event.versionId());
            data.put("reason", event.reason());
            dispatch("review.rejected", skill.getNamespaceId(), event.reviewerId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPromotionSubmitted(PromotionSubmittedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("promotionId", event.promotionId());
            data.put("submitterId", event.submitterId());
            data.put("versionId", event.versionId());
            dispatch("promotion.submitted", skill.getNamespaceId(), event.submitterId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPromotionApproved(PromotionApprovedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("promotionId", event.promotionId());
            data.put("reviewerId", event.reviewerId());
            data.put("submitterId", event.submitterId());
            dispatch("promotion.approved", skill.getNamespaceId(), event.reviewerId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPromotionRejected(PromotionRejectedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("promotionId", event.promotionId());
            data.put("reviewerId", event.reviewerId());
            data.put("submitterId", event.submitterId());
            data.put("reason", event.reason());
            dispatch("promotion.rejected", skill.getNamespaceId(), event.reviewerId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReportSubmitted(ReportSubmittedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("reportId", event.reportId());
            data.put("reporterId", event.reporterId());
            dispatch("report.submitted", skill.getNamespaceId(), event.reporterId(), data);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReportResolved(ReportResolvedEvent event) {
        skillRepository.findById(event.skillId()).ifPresent(skill -> {
            Map<String, Object> data = bodyWithSkill(skill);
            data.put("reportId", event.reportId());
            data.put("handlerId", event.handlerId());
            data.put("action", event.action());
            dispatch("report.resolved", skill.getNamespaceId(), event.handlerId(), data);
        });
    }

    // --- Helpers ---

    private void dispatch(String eventType, Long namespaceId, String operatorId, Map<String, Object> data) {
        List<WebhookEndpoint> endpoints = findMatchingEndpoints(namespaceId, eventType);
        if (endpoints.isEmpty()) {
            return;
        }

        String eventId = UUID.randomUUID().toString();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", eventType);
        envelope.put("timestamp", Instant.now().toString());
        envelope.put("operatorId", operatorId);
        envelope.put("data", data);

        String payload;
        try {
            payload = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize webhook event payload for type: {}", eventType, e);
            return;
        }

        for (WebhookEndpoint endpoint : endpoints) {
            try {
                webhookService.deliverAsync(endpoint.getId(), eventType, eventId, payload);
            } catch (Exception e) {
                log.error("Failed to enqueue webhook delivery for endpoint: {}", endpoint.getUrl(), e);
            }
        }
    }

    private List<WebhookEndpoint> findMatchingEndpoints(Long namespaceId, String eventType) {
        List<WebhookEndpoint> matched = new ArrayList<>();
        try {
            matched.addAll(webhookEndpointRepository.findGlobalEndpoints());
            if (namespaceId != null) {
                matched.addAll(webhookEndpointRepository.findNamespaceEndpoints(namespaceId));
            }
        } catch (Exception e) {
            log.error("Error querying webhook endpoints for event: {}", eventType, e);
        }
        return matched.stream()
                .filter(e -> e.isSubscribedTo(eventType))
                .toList();
    }

    private Map<String, Object> bodyWithSkill(Skill skill) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("skillId", skill.getId());
        map.put("skillName", skill.getDisplayName() != null ? skill.getDisplayName() : skill.getSlug());
        map.put("slug", skill.getSlug());
        namespaceRepository.findById(skill.getNamespaceId())
                .ifPresent(namespace -> map.put("namespace", namespace.getSlug()));
        return map;
    }
}
