package com.mounim.ebank.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;

@Entity
@Table(name = "bank_operations", indexes = @Index(name = "idx_operation_account_date", columnList = "bank_account_id,operationDate"))
@Getter @NoArgsConstructor
public class BankOperation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Instant operationDate;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private OperationType type;
    @Column(length=36, nullable=false)
    private String reference;
    @Column(length=120, unique=true)
    private String requestKey;
    @Column(length=254, nullable=false)
    private String actor;
    @Column(length=200)
    private String description;
    @Column(length=36)
    private String counterpartyAccountId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bank_account_id", nullable = false)
    private BankAccount bankAccount;

    public BankOperation(BankAccount bankAccount, BigDecimal amount, OperationType type) {
        this(bankAccount, amount, type, UUID.randomUUID().toString(), null, null, null);
    }
    public BankOperation(BankAccount bankAccount, BigDecimal amount, OperationType type, String reference, String requestKey, String description, String counterpartyAccountId) {
        this.bankAccount = bankAccount;
        this.amount = amount;
        this.type = type;
        this.operationDate = Instant.now();
        this.reference = reference; this.requestKey = requestKey; this.description = description; this.counterpartyAccountId = counterpartyAccountId;
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        this.actor = authentication == null ? "system" : authentication.getName();
    }
}
