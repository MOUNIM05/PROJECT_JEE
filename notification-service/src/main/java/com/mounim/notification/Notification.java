package com.mounim.notification;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "notifications", indexes = @Index(name = "notification_customer_idx", columnList = "customer_id, created_at"))
public class Notification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** La contrainte unique garantit qu'un événement rejoué ne crée jamais une seconde notification. */
    @Column(name = "event_id", nullable = false, unique = true, updatable = false, length = 36)
    private String eventId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Column(nullable = false, updatable = false, length = 40)
    private String reference;

    @Column(nullable = false, updatable = false, length = 12)
    private String status;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false)
    private int durationMonths;

    @Column(updatable = false, length = 1000)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private Instant readAt;

    protected Notification() { }

    Notification(CreditDecided event) {
        eventId = event.eventId();
        customerId = event.customerId();
        reference = event.reference();
        status = event.status();
        amount = event.amount();
        durationMonths = event.durationMonths();
        reason = event.reason();
        createdAt = event.decidedAt();
    }

    public record View(Long id, String reference, String status, BigDecimal amount, int durationMonths, String reason,
                       Instant createdAt, Instant readAt, boolean read) { }

    View view() { return new View(id, reference, status, amount, durationMonths, reason, createdAt, readAt, readAt != null); }

    void markRead(Instant time) { if (readAt == null) readAt = time; }
}
