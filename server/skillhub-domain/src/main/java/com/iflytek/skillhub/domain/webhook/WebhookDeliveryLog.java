package com.iflytek.skillhub.domain.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "webhook_delivery_log")
public class WebhookDeliveryLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "endpoint_id", nullable = false)
    private Long endpointId;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "delivery_id", nullable = false, length = 64)
    private String deliveryId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "request_headers", columnDefinition = "TEXT")
    private String requestHeaders;

    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "response_body", columnDefinition = "TEXT")
    private String responseBody;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "delivered_at", nullable = false)
    private Instant deliveredAt;

    @Column(nullable = false)
    private boolean success;

    protected WebhookDeliveryLog() {}

    public WebhookDeliveryLog(Long endpointId,
                              String eventId,
                              String deliveryId,
                              String eventType,
                              String payload,
                              String requestHeaders,
                              Integer responseStatus,
                              String responseBody,
                              Long durationMs,
                              Instant deliveredAt,
                              boolean success) {
        this.endpointId = endpointId;
        this.eventId = eventId;
        this.deliveryId = deliveryId;
        this.eventType = eventType;
        this.payload = payload;
        this.requestHeaders = requestHeaders;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
        this.durationMs = durationMs;
        this.deliveredAt = deliveredAt;
        this.success = success;
    }

    public Long getId() { return id; }
    public Long getEndpointId() { return endpointId; }
    public String getEventId() { return eventId; }
    public String getDeliveryId() { return deliveryId; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public String getRequestHeaders() { return requestHeaders; }
    public Integer getResponseStatus() { return responseStatus; }
    public String getResponseBody() { return responseBody; }
    public Long getDurationMs() { return durationMs; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public boolean isSuccess() { return success; }
}
