package com.redhat.cloud.notifications.events;

/**
 * Thrown when an incoming message is rejected because it can never be processed
 * successfully (e.g. an unparseable payload or an unknown event type).
 *
 * <p>Such a message is acked and must NOT be routed to the dead letter queue:
 * reprocessing it would always fail the same way. Only unexpected, potentially
 * transient failures are routed to the DLQ.
 */
public class RejectedMessageException extends RuntimeException {

    public RejectedMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
