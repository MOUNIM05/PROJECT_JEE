package com.mounim.ebank.dto;
import com.mounim.ebank.entity.*;
import java.math.BigDecimal;
import java.time.Instant;

public record AccountResponse(String id, BigDecimal balance, Instant createdAt, AccountType type, Long customerId, Instant closedAt, String closedBy) {
    public static AccountResponse from(BankAccount account) {
        return new AccountResponse(account.getId(), account.getBalance(), account.getCreatedAt(), account.getType(), account.getCustomerId(), account.getClosedAt(), account.getClosedBy());
    }
}
