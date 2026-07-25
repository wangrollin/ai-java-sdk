package io.wangrollin.ai.event;

/**
 * Source used to calculate a scheduled retry delay.
 */
public enum RetryDelaySource {
    /** Local exponential backoff, optionally reduced by configured jitter. */
    EXPONENTIAL_BACKOFF,

    /** Standard HTTP {@code Retry-After} guidance from a provider response. */
    RETRY_AFTER
}
