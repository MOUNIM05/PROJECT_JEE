package com.mounim.credit.service;

import com.mounim.credit.client.CustomerClient;
import com.mounim.credit.dto.CreateCreditRequest;
import com.mounim.credit.dto.CreditDashboardResponse;
import com.mounim.credit.dto.CreditDecisionRequest;
import com.mounim.credit.dto.CreditRequestResponse;
import com.mounim.credit.entity.CreditRequest;
import com.mounim.credit.entity.OutboxEvent;
import com.mounim.credit.enums.CreditChannel;
import com.mounim.credit.enums.CreditStatus;
import com.mounim.credit.exception.CreditException;
import com.mounim.credit.repository.CreditRequestRepository;
import com.mounim.credit.repository.OutboxRepository;
import feign.FeignException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreditRequestService {
    private final CreditRequestRepository credits;
    private final CustomerClient customers;
    private final OutboxRepository outbox;
    private final Clock clock;

    public CreditRequestService(CreditRequestRepository credits, OutboxRepository outbox, CustomerClient customers, Clock clock) {
        this.credits = credits;
        this.customers = customers;
        this.outbox = outbox;
        this.clock = clock;
    }

    public CreditRequestResponse create(Long customerId, CreateCreditRequest input, CreditChannel channel) {
        return create(customerId, input, channel, null);
    }

    /** Une clé déjà utilisée par ce client renvoie la demande d'origine au lieu d'en créer une seconde. */
    public CreditRequestResponse create(Long customerId, CreateCreditRequest input, CreditChannel channel, String key) {
        if (key != null && !key.matches("[A-Za-z0-9_-]{16,80}")) {
            throw new CreditException(HttpStatus.BAD_REQUEST, "Idempotency-Key doit contenir 16 à 80 caractères.");
        }
        String requestKey = key == null ? null : customerId + ":" + key;
        if (requestKey != null) {
            var previous = credits.findByRequestKey(requestKey);
            if (previous.isPresent()) {
                return replay(previous.get(), input, channel);
            }
        }
        verifyCustomer(customerId);
        var request = new CreditRequest("CR-" + UUID.randomUUID(), customerId, input.amount().setScale(2),
                input.durationMonths(), channel, clock.instant()).withRequestKey(requestKey);
        try {
            return CreditRequestResponse.from(credits.save(request));
        } catch (DataIntegrityViolationException concurrent) {
            // Deux envois simultanés de la même clé : la contrainte unique ne garde que le premier.
            return replay(credits.findByRequestKey(requestKey).orElseThrow(() -> concurrent), input, channel);
        }
    }

    private static CreditRequestResponse replay(CreditRequest saved, CreateCreditRequest input, CreditChannel channel) {
        if (saved.getAmount().compareTo(input.amount()) != 0 || saved.getDurationMonths() != input.durationMonths()
                || saved.getChannel() != channel) {
            throw new CreditException(HttpStatus.CONFLICT, "Cette clé a déjà servi pour une autre demande.");
        }
        return CreditRequestResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public Page<CreditRequestResponse> listForCustomer(Long customerId, Pageable page) {
        return credits.findAllByCustomerId(customerId, page).map(CreditRequestResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<CreditRequestResponse> list(CreditStatus status, LocalDate from, LocalDate to, Pageable page) {
        verifyPeriod(from, to);
        return credits.search(status, startOf(from), endOf(to), page).map(CreditRequestResponse::from);
    }

    @Transactional(readOnly = true)
    public CreditRequestResponse find(String reference, Long customerId) {
        var request = customerId == null ? credits.findByReference(reference)
                : credits.findByReferenceAndCustomerId(reference, customerId);
        return request.map(CreditRequestResponse::from).orElseThrow(CreditRequestService::notFound);
    }

    @Transactional
    public CreditRequestResponse decide(String reference, CreditStatus decision, CreditDecisionRequest input,
                                        String advisorId) {
        var request = credits.findForDecision(reference).orElseThrow(CreditRequestService::notFound);
        if (request.getStatus() != CreditStatus.EN_ATTENTE) {
            throw new CreditException(HttpStatus.CONFLICT, "Cette demande a déjà été traitée.");
        }
        Instant now = clock.instant();
        request.decide(decision, input.reason().strip(), advisorId,
                now.isBefore(request.getSubmittedAt()) ? request.getSubmittedAt() : now);
        // Même transaction que la décision : l'événement n'existe que si la décision est validée.
        outbox.save(OutboxEvent.decided(request));
        return CreditRequestResponse.from(request);
    }

    @Transactional(readOnly = true)
    public CreditDashboardResponse dashboard(LocalDate from, LocalDate to) {
        verifyPeriod(from, to);
        Instant start = startOf(from);
        Instant end = endOf(to);
        var counts = new EnumMap<CreditStatus, Long>(CreditStatus.class);
        long decided = 0;
        double totalNanoseconds = 0;
        for (var row : credits.metrics(start, end)) {
            counts.put(row.getStatus(), row.getTotal());
            if (row.getAverageNanoseconds() != null) {
                decided += row.getTotal();
                totalNanoseconds += row.getAverageNanoseconds() * row.getTotal();
            }
        }
        BigDecimal average = decided == 0 ? null : BigDecimal.valueOf(totalNanoseconds / decided)
                .movePointLeft(9).setScale(3, RoundingMode.HALF_UP);
        return new CreditDashboardResponse(counts.getOrDefault(CreditStatus.EN_ATTENTE, 0L),
                counts.getOrDefault(CreditStatus.ACCEPTEE, 0L), counts.getOrDefault(CreditStatus.REFUSEE, 0L), average);
    }

    private static void verifyPeriod(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new CreditException(HttpStatus.BAD_REQUEST, "La date de début doit précéder ou égaler la date de fin.");
        }
    }

    private static Instant startOf(LocalDate from) {
        return from == null ? null : from.atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    private static Instant endOf(LocalDate to) {
        return to == null || to.equals(LocalDate.MAX) ? null : to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    private void verifyCustomer(Long id) {
        try {
            var customer = customers.findById(id);
            if (customer != null && id.equals(customer.id())) {
                return;
            }
        } catch (FeignException.NotFound absent) {
            throw new CreditException(HttpStatus.NOT_FOUND, "Client introuvable ou archivé.");
        } catch (FeignException unavailable) {
            throw new CreditException(HttpStatus.SERVICE_UNAVAILABLE, "Customer-Service est indisponible.");
        }
        throw new CreditException(HttpStatus.SERVICE_UNAVAILABLE, "Réponse invalide de Customer-Service.");
    }

    private static CreditException notFound() {
        return new CreditException(HttpStatus.NOT_FOUND, "Demande de crédit introuvable.");
    }
}
