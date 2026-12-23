package com.mounim.ebank.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "bank_accounts")
@Getter @Setter @NoArgsConstructor
public class BankAccount {
    @Id @Column(length = 36)
    private String id;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private AccountType type;
    // Identifiant distant : aucune relation JPA avec customer-service.
    @Column(nullable = false)
    private Long customerId;
    private Instant closedAt;
    @Column(length = 254)
    private String closedBy;

    public BankAccount(String id, AccountType type, Long customerId) {
        this.id = id;
        this.type = type;
        this.customerId = customerId;
        this.balance = new BigDecimal("0.00");
        this.createdAt = Instant.now();
    }
}
