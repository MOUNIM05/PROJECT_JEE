package com.mounim.credit.entity;

import com.mounim.credit.enums.CreditChannel;
import com.mounim.credit.enums.CreditStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "credit_requests", indexes = {
        @Index(name = "credit_customer_submitted_idx", columnList = "customer_id, submitted_at"),
        @Index(name = "credit_submitted_idx", columnList = "submitted_at")
})
public class CreditRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, length = 40)
    private String reference;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false)
    private int durationMonths;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private CreditStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private CreditChannel channel;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    private Instant decidedAt;

    @Column(length = 1000)
    private String decisionReason;

    @Column(length = 255)
    private String advisorId;

    @Column(name = "request_key", unique = true, updatable = false, length = 120)
    private String requestKey;

    protected CreditRequest() { }

    public CreditRequest(String reference, Long customerId, BigDecimal amount, int durationMonths,
                         CreditChannel channel, Instant submittedAt) {
        this.reference = reference;
        this.customerId = customerId;
        this.amount = amount;
        this.durationMonths = durationMonths;
        this.channel = channel;
        this.submittedAt = submittedAt;
        this.status = CreditStatus.EN_ATTENTE;
    }

    public CreditRequest withRequestKey(String key) {
        requestKey = key;
        return this;
    }

    public void decide(CreditStatus decision, String reason, String advisorId, Instant time) {
        status = decision;
        decisionReason = reason;
        this.advisorId = advisorId;
        decidedAt = time;
    }

    public Long getId() { return id; }
    public String getReference() { return reference; }
    public Long getCustomerId() { return customerId; }
    public BigDecimal getAmount() { return amount; }
    public int getDurationMonths() { return durationMonths; }
    public CreditStatus getStatus() { return status; }
    public CreditChannel getChannel() { return channel; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionReason() { return decisionReason; }
    public String getAdvisorId() { return advisorId; }
}
