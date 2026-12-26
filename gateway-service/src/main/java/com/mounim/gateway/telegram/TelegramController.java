package com.mounim.gateway.telegram;

import com.mounim.gateway.auth.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/**
 * /telegram/** : le client connecté à Angular gère son association.
 * /internal/telegram/** : le bot consomme un code, l'outil MCP obtient un jeton limité au canal TELEGRAM.
 */
@RestController
@ConditionalOnProperty(name = "app.security.enabled", havingValue = "true", matchIfMissing = true)
public class TelegramController {
    public record LinkRequest(@NotNull @Positive Long telegramUserId, @NotBlank @Size(max = 40) String code) { }
    public record TokenRequest(@NotNull @Positive Long telegramUserId) { }
    private final TelegramLinks links;
    private final BackendTokens tokens;

    public TelegramController(TelegramLinks links, BackendTokens tokens) { this.links = links; this.tokens = tokens; }

    @GetMapping("/telegram/link")
    Mono<Map<String, Object>> status(@AuthenticationPrincipal Jwt token) {
        long customer = customer(token);
        return AuthController.blocking(() -> links.byCustomer(customer)
                .map(link -> Map.<String, Object>of("linked", true, "linkedAt", link.linkedAt()))
                .orElse(Map.of("linked", false)));
    }

    @PostMapping("/telegram/link-code")
    Mono<Map<String, Object>> code(@AuthenticationPrincipal Jwt token) {
        long customer = customer(token);
        return AuthController.blocking(() -> Map.of("code", links.newCode(customer),
                "expiresInSeconds", TelegramLinks.CODE_LIFETIME.toSeconds()));
    }

    @DeleteMapping("/telegram/link") @ResponseStatus(HttpStatus.NO_CONTENT)
    Mono<Void> unlink(@AuthenticationPrincipal Jwt token) {
        long customer = customer(token);
        return AuthController.blocking(() -> { links.unlink(customer); return true; }).then();
    }

    @GetMapping("/internal/telegram/link/{telegramUserId}")
    Mono<Map<String, Object>> linked(@PathVariable long telegramUserId) {
        return AuthController.blocking(() -> Map.of("linked", links.byTelegramUser(telegramUserId).isPresent()));
    }

    @PostMapping("/internal/telegram/link")
    Mono<Map<String, Object>> link(@Valid @RequestBody LinkRequest request) {
        return AuthController.blocking(() -> Map.of("linked", links.link(request.telegramUserId(), request.code())));
    }

    @PostMapping("/internal/telegram/token")
    Mono<Map<String, Object>> token(@Valid @RequestBody TokenRequest request) {
        return AuthController.blocking(() -> links.byTelegramUser(request.telegramUserId())
                .map(link -> Map.<String, Object>of("token", tokens.issue("telegram:" + link.telegramUserId(), List.of("CLIENT"),
                        Map.of("customer_id", link.customerId(), "credit_channel", "TELEGRAM"))))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte Telegram non associe.")));
    }

    private static long customer(Jwt token) {
        return KeycloakSecurity.customerId(token).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "L'identite connectee n'est pas associee a un client EBank."));
    }
}
