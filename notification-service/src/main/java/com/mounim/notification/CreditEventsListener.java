package com.mounim.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.stereotype.Component;
import org.springframework.util.backoff.FixedBackOff;

@Component
class CreditEventsListener {
    private static final Logger log = LoggerFactory.getLogger(CreditEventsListener.class);
    private final NotificationRepository notifications;
    private final ObjectMapper json;

    CreditEventsListener(NotificationRepository notifications, ObjectMapper json) {
        this.notifications = notifications;
        this.json = json;
    }

    @KafkaListener(topics = "${app.events.topic}")
    void onCreditEvent(String payload) {
        CreditDecided event;
        try {
            event = json.readValue(payload, CreditDecided.class);
        } catch (JsonProcessingException unreadable) {
            log.error("Événement de crédit illisible ignoré.");
            return;
        }
        if (event == null || !event.isDecision()) return;
        if (!event.isComplete()) {
            log.error("Événement CreditDecided incomplet ignoré : {}", event.eventId());
            return;
        }
        if (notifications.existsByEventId(event.eventId())) return;
        try {
            notifications.save(new Notification(event));
        } catch (DataIntegrityViolationException failure) {
            // Consommation concurrente du même événement. Toute autre violation est rejouée par Kafka.
            if (!notifications.existsByEventId(event.eventId())) throw failure;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Settings {
        @Bean NewTopic creditEvents(@Value("${app.events.topic}") String name) {
            return TopicBuilder.name(name).partitions(3).replicas(1).build();
        }

        /** Une base indisponible ne doit pas faire perdre une décision : nouvelle tentative sans limite. */
        @Bean DefaultErrorHandler retryUntilStored() {
            return new DefaultErrorHandler(new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
        }
    }
}
