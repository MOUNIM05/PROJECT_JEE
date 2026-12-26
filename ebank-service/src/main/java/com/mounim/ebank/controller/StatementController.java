package com.mounim.ebank.controller;

import com.mounim.ebank.dto.StatementResponse;
import com.mounim.ebank.exception.BankingException;
import com.mounim.ebank.service.StatementService;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class StatementController {
    private final StatementService statements;
    public StatementController(StatementService statements) { this.statements = statements; }

    /** Releves du client connecte. Son identifiant vient uniquement du jeton verifie. */
    @GetMapping("/accounts/my-statements")
    public List<StatementResponse> mine(@AuthenticationPrincipal Jwt token,
                                        @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        if (token == null || !(token.getClaims().get("customer_id") instanceof Number id) || id.longValue() <= 0)
            throw new BankingException(HttpStatus.FORBIDDEN, "Identite non associee a un client EBank.");
        return statements.forCustomer(id.longValue(), month == null ? YearMonth.now(ZoneOffset.UTC) : month);
    }
}
