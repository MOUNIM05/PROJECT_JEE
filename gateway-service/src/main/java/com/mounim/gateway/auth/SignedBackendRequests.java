package com.mounim.gateway.auth;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.filter.*;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name="app.security.enabled", havingValue="true", matchIfMissing=true)
public class SignedBackendRequests implements GlobalFilter, Ordered {
    private final BackendTokens tokens;
    public SignedBackendRequests(BackendTokens tokens) { this.tokens = tokens; }
    @Override public int getOrder() { return -100; }
    @Override public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return exchange.getPrincipal().cast(Authentication.class).flatMap(auth -> {
            String path = exchange.getRequest().getPath().pathWithinApplication().value();
            boolean credits = path.equals("/credits") || path.startsWith("/credits/");
            if (auth instanceof JwtAuthenticationToken keycloak) {
                // Credit-Service verifie lui-meme le jeton Keycloak ; les autres services recoivent un jeton interne.
                var attributes = new HashMap<String, Object>();
                KeycloakSecurity.customerId(keycloak.getToken()).ifPresent(id -> attributes.put("customer_id", id));
                return send(exchange, chain, credits ? keycloak.getToken().getTokenValue()
                        : tokens.issue(auth.getName(), KeycloakSecurity.roles(keycloak.getToken()), attributes));
            }
            if (credits) {
                UserStore.Account user = exchange.getAttribute(GatewaySecurity.SESSION_ACCOUNT);
                if (user == null) {
                    return GatewaySecurity.json(exchange, HttpStatus.UNAUTHORIZED, "Session expiree. Reconnectez-vous.");
                }
                return forward(exchange, chain, auth, user);
            }
            return forward(exchange, chain, auth, null);
        });
    }

    private Mono<Void> forward(ServerWebExchange exchange, GatewayFilterChain chain, Authentication auth, UserStore.Account user) {
        List<String> roles = user == null ? auth.getAuthorities().stream().map(a -> a.getAuthority().replace("ROLE_", "")).toList() : List.of(user.role());
        var attributes = new HashMap<String, Object>();
        if (user != null) {
            attributes.put("user_id", user.id());
            if (user.customerId() != null) attributes.put("customer_id", user.customerId());
        }
        return send(exchange, chain, tokens.issue(auth.getName(), roles, attributes));
    }

    private Mono<Void> send(ServerWebExchange exchange, GatewayFilterChain chain, String token) {
        var request = exchange.getRequest().mutate().headers(headers -> {
            headers.remove("X-Internal-Token"); headers.remove("X-Actor"); headers.remove("X-User-Role");
            headers.remove(HttpHeaders.COOKIE); headers.remove("X-CSRF-TOKEN"); headers.setBearerAuth(token);
        }).build();
        return chain.filter(exchange.mutate().request(request).build());
    }
}
