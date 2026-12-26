package com.mounim.credit.dto;

import com.mounim.credit.entity.CreditRequest;
import com.mounim.credit.enums.CreditChannel;
import com.mounim.credit.enums.CreditStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** Contrat JSON du topic credit-events. Toute évolution incompatible doit incrémenter version. */
public record CreditDecidedEvent(String eventId, String type, int version, String reference, Long customerId,
                                 BigDecimal amount, int durationMonths, CreditChannel channel, CreditStatus status,
                                 String reason, Instant submittedAt, Instant decidedAt) {
    public static CreditDecidedEvent from(String eventId, CreditRequest request) {
        return new CreditDecidedEvent(eventId, "CreditDecided", 1, request.getReference(), request.getCustomerId(),
                request.getAmount(), request.getDurationMonths(), request.getChannel(), request.getStatus(),
                request.getDecisionReason(), request.getSubmittedAt(), request.getDecidedAt());
    }
}
