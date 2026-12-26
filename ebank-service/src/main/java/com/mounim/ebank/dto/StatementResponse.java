package com.mounim.ebank.dto;

import com.mounim.ebank.entity.BankOperation;
import com.mounim.ebank.entity.OperationType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Relevé mensuel d'un compte, recalculé à partir du journal des écritures. */
public record StatementResponse(String accountId, String accountType, String month, String currency, BigDecimal openingBalance,
                                BigDecimal totalCredits, BigDecimal totalDebits, BigDecimal closingBalance,
                                List<Line> operations) {
    /** L'auteur interne de l'ecriture n'est pas communique au client. */
    public record Line(Instant date, OperationType type, BigDecimal amount, String reference, String description) {
        public static Line from(BankOperation operation) {
            return new Line(operation.getOperationDate(), operation.getType(), operation.getAmount(),
                    operation.getReference(), operation.getDescription());
        }
    }
}
