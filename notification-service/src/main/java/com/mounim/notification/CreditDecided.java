package com.mounim.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

/** Copie locale du contrat publié par credit-service (topic credit-events). */
@JsonIgnoreProperties(ignoreUnknown = true)
record CreditDecided(String eventId, String type, String reference, Long customerId, BigDecimal amount,
                     int durationMonths, String status, String reason, Instant decidedAt) {
    boolean isDecision() { return "CreditDecided".equals(type); }

    boolean isComplete() {
        return eventId != null && reference != null && customerId != null && amount != null && decidedAt != null
                && status != null && Set.of("ACCEPTEE", "REFUSEE").contains(status);
    }
}
