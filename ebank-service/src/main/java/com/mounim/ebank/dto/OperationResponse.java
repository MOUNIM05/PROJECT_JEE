package com.mounim.ebank.dto;
import com.mounim.ebank.entity.*;
import java.math.BigDecimal;
import java.time.Instant;

public record OperationResponse(Long id, Instant operationDate, BigDecimal amount, OperationType type, String bankAccountId) {
    public static OperationResponse from(BankOperation operation) {
        return new OperationResponse(operation.getId(), operation.getOperationDate(), operation.getAmount(), operation.getType(), operation.getBankAccount().getId());
    }
}
