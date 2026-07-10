package com.iflytek.skillhub.domain.webhook;

/**
 * The scope of a Webhook endpoint subscription.
 */
public enum WebhookScope {
    /**
     * Platform-wide global webhook, receives all events across all namespaces.
     */
    GLOBAL,

    /**
     * Namespace-specific webhook, only receives events originating from that namespace.
     */
    NAMESPACE
}
