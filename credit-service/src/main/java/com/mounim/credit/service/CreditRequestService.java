package com.mounim.credit.service;

import com.mounim.credit.client.CustomerClient;
import com.mounim.credit.dto.CreateCreditRequest;
import com.mounim.credit.dto.CreditDashboardResponse;
import com.mounim.credit.dto.CreditDecisionRequest;
import com.mounim.credit.dto.CreditRequestResponse;
import com.mounim.credit.entity.CreditRequest;
import com.mounim.credit.enums.CreditChannel;
import com.mounim.credit.enums.CreditStatus;
import com.mounim.credit.exception.CreditException;
import com.mounim.credit.repository.CreditRequestRepository;
import feign.FeignException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreditRequestService {
    private final CreditRequestRepository credits;
    private final CustomerClient customers;
    private final Clock clock;

    public CreditRequestService(CreditRequestRepository credits, CustomerClient customers, Clock clock) {
        this.credits = credits;
        this.customers = customers;
        this.clock = clock;
    }

    public CreditRequestResponse create(Long customerId, CreateCreditRequest input, CreditChannel channel) {
        verifyCustomer(customerId);
        var request = new CreditRequest("CR-" + UUID.randomUUID(), customerId, input.amount().setScale(2),
                input.durationMonths(), channel, clock.instant());
        return CreditRequestResponse.from(credits.save(request));
    }

    @Transactional(readOnly = true)
    public Page<CreditRequestResponse> listForCustomer(Long customerId, Pageable page) {
        return credits.findAllByCustomerId(customerId, page).map(CreditRequestResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<CreditRequestResponse> list(Pageable page) {
        return credits.findAll(page).map(CreditRequestResponse::from);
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
        return CreditRequestResponse.from(request);
    }

    @Transactional(readOnly = true)
    public CreditDashboardResponse dashboard(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new CreditException(HttpStatus.BAD_REQUEST, "La date de début doit précéder ou égaler la date de fin.");
        }
        Instant start = from == null ? null : from.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = to == null || to.equals(LocalDate.MAX) ? null : to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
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
