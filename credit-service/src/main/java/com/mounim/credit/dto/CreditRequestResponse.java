package com.mounim.credit.dto;

import com.mounim.credit.entity.CreditRequest;
import com.mounim.credit.enums.CreditChannel;
import com.mounim.credit.enums.CreditStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record CreditRequestResponse(Long id, String reference, Long customerId, BigDecimal amount,
                                    int durationMonths, CreditStatus status, CreditChannel channel,
                                    Instant submittedAt, Instant decidedAt, String decisionReason, String advisorId) {
    public static CreditRequestResponse from(CreditRequest request) {
        return new CreditRequestResponse(request.getId(), request.getReference(), request.getCustomerId(),
                request.getAmount(), request.getDurationMonths(), request.getStatus(), request.getChannel(),
                request.getSubmittedAt(), request.getDecidedAt(), request.getDecisionReason(), request.getAdvisorId());
    }
}
