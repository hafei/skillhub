package com.iflytek.skillhub.domain.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.stream.Collectors;

@Entity
@Table(name = "webhook_endpoint")
public class WebhookEndpoint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String name = "";

    @Column(nullable = false, length = 1024)
    private String url;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false, length = 1024)
    private String events; // Comma separated event types, e.g., "skill.published,skill.yanked" or "*"

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WebhookScope scope;

    @Column(name = "namespace_id")
    private Long namespaceId;

    @Column(name = "creator_id", nullable = false, length = 128)
    private String creatorId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WebhookEndpoint() {}

    public WebhookEndpoint(String name,
                           String url,
                           boolean active,
                           String events,
                           WebhookScope scope,
                           Long namespaceId,
                           String creatorId,
                           Instant createdAt,
                           Instant updatedAt) {
        this.name = name;
        this.url = url;
        this.active = active;
        this.events = events;
        this.scope = scope;
        this.namespaceId = namespaceId;
        this.creatorId = creatorId;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public void update(String name, String url, String events, boolean active, Instant updatedAt) {
        this.name = name;
        this.url = url;
        this.events = events;
        this.active = active;
        this.updatedAt = updatedAt;
    }

    public void setActive(boolean active) {
        this.active = active;
        this.updatedAt = Instant.now();
    }

    public boolean isSubscribedTo(String eventType) {
        if (!active) {
            return false;
        }
        if ("*".equals(events)) {
            return true;
        }
        Set<String> subscribedEvents = getSubscribedEvents();
        return subscribedEvents.contains(eventType);
    }

    public Set<String> getSubscribedEvents() {
        if (events == null || events.isBlank()) {
            return Collections.emptySet();
        }
        return Arrays.stream(events.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getUrl() { return url; }
    public boolean isActive() { return active; }
    public String getEvents() { return events; }
    public WebhookScope getScope() { return scope; }
    public Long getNamespaceId() { return namespaceId; }
    public String getCreatorId() { return creatorId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
