package com.mounim.credit.entity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mounim.credit.dto.CreditDecidedEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Événement à publier, écrit dans la même transaction que la décision de crédit. */
@Entity
@Table(name = "credit_outbox")
public class OutboxEvent {
    private static final JsonMapper JSON = JsonMapper.builder().addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, length = 36)
    private String eventId;

    @Column(nullable = false, updatable = false, length = 40)
    private String reference;

    @Column(nullable = false, updatable = false, length = 8000)
    private String payload;

    private Instant publishedAt;

    protected OutboxEvent() { }

    public static OutboxEvent decided(CreditRequest request) {
        var event = new OutboxEvent();
        event.eventId = UUID.randomUUID().toString();
        event.reference = request.getReference();
        try {
            event.payload = JSON.writeValueAsString(CreditDecidedEvent.from(event.eventId, request));
        } catch (JsonProcessingException impossible) {
            throw new IllegalStateException("Événement de crédit non sérialisable.", impossible);
        }
        return event;
    }

    public void published(Instant time) { publishedAt = time; }

    public String getEventId() { return eventId; }
    public String getReference() { return reference; }
    public String getPayload() { return payload; }
    public Instant getPublishedAt() { return publishedAt; }
}
