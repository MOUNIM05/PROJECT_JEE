package com.mounim.gateway.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.Callable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.*;
import org.springframework.security.web.server.csrf.CsrfToken;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@RestController
@ConditionalOnProperty(name = "app.security.enabled", havingValue = "true", matchIfMissing = true)
public class AuthController {
    public record Setup(@NotBlank @Size(max=100) String name, @NotBlank @Email @Size(max=254) String email, @NotBlank String password, String setupToken) { }
    public record NewUser(@NotBlank @Size(max=100) String name, @NotBlank @Email @Size(max=254) String email,
                          @NotBlank String password, @NotBlank String role, @Positive Long customerId) { }
    public record EditUser(@NotBlank @Size(max=100) String name, @NotBlank String role, boolean enabled,
                           String password, @Positive Long customerId) { }
    public record Password(@NotBlank String currentPassword, @NotBlank String newPassword) { }
    private final UserStore users;
    private final String setupToken;
    public AuthController(UserStore users, @Value("${app.setup-token:}") String setupToken) { this.users = users; this.setupToken = setupToken; }
    public static <T> Mono<T> blocking(Callable<T> query) { return Mono.fromCallable(query).subscribeOn(Schedulers.boundedElastic()); }

    @GetMapping("/auth/state")
    Mono<Map<String, Object>> state(ServerWebExchange exchange) {
        Mono<CsrfToken> csrf = exchange.getAttribute(CsrfToken.class.getName());
        return Mono.zip(csrf, exchange.getPrincipal().map(Principal::getName).defaultIfEmpty(""), blocking(users::needsSetup))
                .flatMap(tuple -> blocking(() -> {
                    var result = new LinkedHashMap<String, Object>();
                    result.put("needsSetup", tuple.getT3()); result.put("setupTokenRequired", !setupToken.isBlank());
                    result.put("csrfToken", tuple.getT1().getToken()); result.put("csrfHeader", tuple.getT1().getHeaderName());
                    result.put("user", users.find(tuple.getT2()).map(UserStore.Account::publicView).orElse(null));
                    result.put("mode", "local"); return result;
                }));
    }
    @PostMapping("/auth/setup")
    @ResponseStatus(HttpStatus.CREATED)
    Mono<Map<String, Object>> setup(@Valid @RequestBody Setup request, ServerWebExchange exchange) {
        if (!setupToken.isBlank() && !java.security.MessageDigest.isEqual(setupToken.getBytes(java.nio.charset.StandardCharsets.UTF_8), Objects.toString(request.setupToken(), "").getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Code d'installation incorrect.");
        if (setupToken.isBlank() && (exchange.getRequest().getRemoteAddress() == null || !exchange.getRequest().getRemoteAddress().getAddress().isLoopbackAddress()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La premiere installation doit etre effectuee depuis cette machine.");
        return blocking(() -> users.setup(request.name(), request.email(), request.password()));
    }
    @GetMapping("/auth/users") Mono<List<Map<String,Object>>> list() { return blocking(users::list); }
    @PostMapping("/auth/users") @ResponseStatus(HttpStatus.CREATED)
    Mono<Map<String,Object>> create(@Valid @RequestBody NewUser request, Principal actor) {
        return blocking(() -> users.create(actor.getName(), request.name(), request.email(), request.password(), request.role(), request.customerId()));
    }
    @PutMapping("/auth/users/{id}")
    Mono<Map<String,Object>> update(@PathVariable String id, @Valid @RequestBody EditUser request, Principal actor) {
        return blocking(() -> users.update(actor.getName(), id, request.name(), request.role(), request.enabled(), request.password(), request.customerId()));
    }
    @PostMapping("/auth/password")
    Mono<Map<String,Boolean>> password(@Valid @RequestBody Password request, Principal actor) {
        return blocking(() -> { users.changePassword(actor.getName(), request.currentPassword(), request.newPassword()); return Map.of("changed", true); });
    }
    @GetMapping("/auth/audit") Mono<List<Map<String,Object>>> audit() { return blocking(users::auditLog); }

    @RestControllerAdvice
    static class Errors {
        @ExceptionHandler(ResponseStatusException.class) ResponseEntity<ProblemDetail> status(ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(ProblemDetail.forStatusAndDetail(e.getStatusCode(), Objects.toString(e.getReason(), "Requete refusee.")));
        }
        @ExceptionHandler(org.springframework.web.bind.support.WebExchangeBindException.class)
        ResponseEntity<ProblemDetail> invalid(Exception e) { return ResponseEntity.badRequest().body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Nom, email et donnees obligatoires valides requis.")); }
    }
}
