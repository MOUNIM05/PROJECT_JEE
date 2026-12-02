package com.mounim.ebank.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.Instant;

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
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bank_account_id", nullable = false)
    private BankAccount bankAccount;

    public BankOperation(BankAccount bankAccount, BigDecimal amount, OperationType type) {
        this.bankAccount = bankAccount;
        this.amount = amount;
        this.type = type;
        this.operationDate = Instant.now();
    }
}
