package com.mounim.credit.messaging;

import com.mounim.credit.repository.OutboxRepository;
import java.time.Clock;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Publie les décisions validées vers Kafka. En cas de panne, l'événement reste dans la base et repart avec le
 * même eventId : la livraison est « au moins une fois » et le consommateur élimine les doublons.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "app.events.enabled", havingValue = "true")
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final Clock clock;
    private final String topic;

    public OutboxPublisher(OutboxRepository outbox, KafkaTemplate<String, String> kafka, Clock clock,
                           @Value("${app.events.topic}") String topic) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.clock = clock;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${app.events.poll-interval:1000}")
    public void publishPending() {
        for (var event : outbox.findTop50ByPublishedAtIsNullOrderById()) {
            try {
                kafka.send(topic, event.getReference(), event.getPayload()).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException stopping) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception unavailable) {
                log.warn("Kafka indisponible : l'événement {} reste dans l'outbox.", event.getEventId());
                return;
            }
            event.published(clock.instant());
            outbox.save(event);
        }
    }
}
