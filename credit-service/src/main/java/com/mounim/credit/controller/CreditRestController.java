package com.mounim.credit.controller;

import com.mounim.credit.dto.CreateCreditRequest;
import com.mounim.credit.dto.CreditDashboardResponse;
import com.mounim.credit.dto.CreditDecisionRequest;
import com.mounim.credit.dto.CreditRequestResponse;
import com.mounim.credit.enums.CreditStatus;
import com.mounim.credit.security.CreditIdentity;
import com.mounim.credit.service.CreditRequestService;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/credits")
public class CreditRestController {
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "submittedAt", "id");
    private final CreditRequestService service;

    public CreditRestController(CreditRequestService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<CreditRequestResponse> create(@AuthenticationPrincipal Jwt token,
                                                        @Valid @RequestBody CreateCreditRequest input,
                                                        @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        var result = service.create(CreditIdentity.customerId(token), input, CreditIdentity.channel(token, input.channel()), key);
        return ResponseEntity.created(URI.create("/credits/" + result.reference())).body(result);
    }

    @GetMapping("/my-requests")
    public PagedModel<CreditRequestResponse> mine(@AuthenticationPrincipal Jwt token, Pageable page) {
        return new PagedModel<>(service.listForCustomer(CreditIdentity.customerId(token), ordered(page)));
    }

    @GetMapping("/{reference}")
    public CreditRequestResponse byReference(@PathVariable String reference, @AuthenticationPrincipal Jwt token,
                                             Authentication authentication) {
        boolean advisor = authentication.getAuthorities().stream().anyMatch(role -> "ROLE_CONSEILLER".equals(role.getAuthority()));
        return service.find(reference, advisor ? null : CreditIdentity.customerId(token));
    }

    @GetMapping
    public PagedModel<CreditRequestResponse> list(
            @RequestParam(required = false) CreditStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Pageable page) {
        return new PagedModel<>(service.list(status, from, to, ordered(page)));
    }

    @PatchMapping("/{reference}/accept")
    public CreditRequestResponse accept(@PathVariable String reference, @AuthenticationPrincipal Jwt token,
                                         @Valid @RequestBody CreditDecisionRequest decision) {
        return service.decide(reference, CreditStatus.ACCEPTEE, decision, CreditIdentity.advisorId(token));
    }

    @PatchMapping("/{reference}/reject")
    public CreditRequestResponse reject(@PathVariable String reference, @AuthenticationPrincipal Jwt token,
                                         @Valid @RequestBody CreditDecisionRequest decision) {
        return service.decide(reference, CreditStatus.REFUSEE, decision, CreditIdentity.advisorId(token));
    }

    @GetMapping("/dashboard")
    public CreditDashboardResponse dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.dashboard(from, to);
    }

    private static Pageable ordered(Pageable page) {
        return PageRequest.of(page.getPageNumber(), Math.min(page.getPageSize(), 100), NEWEST_FIRST);
    }
}
