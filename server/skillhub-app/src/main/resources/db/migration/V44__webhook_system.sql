-- V44: Webhook system schema initialization
CREATE TABLE webhook_endpoint (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(64) NOT NULL DEFAULT '',
    url VARCHAR(1024) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    events VARCHAR(1024) NOT NULL,
    scope VARCHAR(32) NOT NULL,
    namespace_id BIGINT,
    creator_id VARCHAR(128) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE webhook_delivery_log (
    id BIGSERIAL PRIMARY KEY,
    endpoint_id BIGINT NOT NULL REFERENCES webhook_endpoint(id) ON DELETE CASCADE,
    event_id VARCHAR(64) NOT NULL,
    delivery_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload TEXT NOT NULL,
    request_headers TEXT,
    response_status INT,
    response_body TEXT,
    duration_ms BIGINT,
    delivered_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    success BOOLEAN NOT NULL
);

CREATE INDEX idx_webhook_endpoint_namespace ON webhook_endpoint(namespace_id) WHERE scope = 'NAMESPACE';
CREATE INDEX idx_webhook_delivery_log_endpoint ON webhook_delivery_log(endpoint_id);
CREATE INDEX idx_webhook_delivery_log_delivery ON webhook_delivery_log(delivery_id);
