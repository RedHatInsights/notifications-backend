package com.redhat.cloud.notifications.events;

import com.redhat.cloud.notifications.config.EngineConfig;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.logging.Log;
import io.smallrye.reactive.messaging.annotations.Blocking;
import io.smallrye.reactive.messaging.kafka.api.IncomingKafkaRecordMetadata;
import io.smallrye.reactive.messaging.kafka.api.KafkaMessageMetadata;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.eclipse.microprofile.reactive.messaging.Message;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

@ApplicationScoped
public class ReplayEventConsumer {

    public static final String INGRESS_REPLAY_CHANNEL = "ingressreplay";
    public static final String INGRESS_DEAD_LETTER_QUEUE_CHANNEL = "ingress-dlq";
    public static final String REPLAYED_MESSAGE_COUNTER_NAME = "input.processing.replayed";

    @Inject
    EventConsumer eventConsumer;

    @Inject
    MeterRegistry registry;

    @Inject
    EngineConfig config;

    Instant replayStartTime;
    Instant replayEndTime;

    private Counter replayedMessageCounter;
    final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    @PostConstruct
    public void init() {
        replayedMessageCounter = registry.counter(REPLAYED_MESSAGE_COUNTER_NAME);

        replayStartTime = Instant.parse(config.getReplayStartTime());
        replayEndTime = Instant.parse(config.getReplayEndTime());
    }

    @Incoming(INGRESS_REPLAY_CHANNEL)
    @Blocking
    public CompletionStage<Void> consumeIngressReplay(Message<String> message) {
        Log.trace("Consuming replay event from ingress");
        if (config.isSkipMessageProcessing()) {
            return message.ack();
        }

        Optional<KafkaMessageMetadata> metadata = message.getMetadata(KafkaMessageMetadata.class);
        if (metadata.isPresent()) {
            Instant kafkaTimestamp = metadata.get().getTimestamp();
            if (kafkaTimestamp != null) {
                Log.tracef("Consuming replay event from ingress, timestamp: %s", formatter.format(kafkaTimestamp));
                if (kafkaTimestamp.isAfter(replayStartTime) && kafkaTimestamp.isBefore(replayEndTime)) {
                    Log.trace("Replaying event");
                    try {
                        eventConsumer.process(message);
                    } catch (Exception e) {
                        /*
                         * The replay channel has no dead letter queue, so a failure must not nack the
                         * message (that would block the partition). Replay is best-effort: the failure
                         * is logged and the message is acked below.
                         */
                        Log.errorf(e, "Failed to replay event");
                    }
                    replayedMessageCounter.increment();
                }
            }
        }
        return message.ack();
    }

    @Incoming(INGRESS_DEAD_LETTER_QUEUE_CHANNEL)
    @Blocking
    public CompletionStage<Void> consumeDeadLetterQueue(Message<String> rejected) {
        IncomingKafkaRecordMetadata<String, String> metadata = rejected.getMetadata(IncomingKafkaRecordMetadata.class)
            .orElseThrow(() -> new IllegalArgumentException("Expected a message coming from Kafka"));
        var reasonHeader = metadata.getHeaders().lastHeader("dead-letter-reason");
        String reason = reasonHeader != null && reasonHeader.value() != null ? new String(reasonHeader.value(), StandardCharsets.UTF_8) : "unknown";
        // The payload may contain sensitive data, so it is only logged at DEBUG level.
        Log.infof("A message with key '%s' (partition %d, offset %d) has been rejected and sent to the DLQ. The reason is: '%s'.",
            metadata.getKey(), metadata.getPartition(), metadata.getOffset(), reason);
        Log.debugf("Rejected message payload: %s", rejected.getPayload());

        Log.info("Trying to process it one last time");
        try {
            eventConsumer.process(rejected);
        } catch (Exception e) {
            Log.errorf(e, "Failed to process DLQ message");
        }
        replayedMessageCounter.increment();
        // We always ack messages to avoid pods being kicked off the consumer group.
        // In case of failure, the topic will have to be reprocessed.
        return rejected.ack();
    }
}
