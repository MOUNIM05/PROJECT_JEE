package com.mounim.gateway.auth;

import com.mounim.security.KeyFiles;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.filter.*;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name="app.security.enabled", havingValue="true", matchIfMissing=true)
public class SignedBackendRequests implements GlobalFilter, Ordered {
    private final JwtEncoder encoder;
    public SignedBackendRequests(@Value("${app.keys-dir:.local/keys}") String directory) {
        var key = new RSAKey.Builder(KeyFiles.publicKey(directory)).privateKey(KeyFiles.privateKey(directory)).keyID("ebank-local").build();
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }
    @Override public int getOrder() { return -100; }
    @Override public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return exchange.getPrincipal().cast(Authentication.class).flatMap(auth -> {
            String path = exchange.getRequest().getPath().pathWithinApplication().value();
            if (path.equals("/credits") || path.startsWith("/credits/")) {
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
        var now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer("ebank-gateway").subject(auth.getName())
                .audience(List.of("ebank-services")).issuedAt(now).expiresAt(now.plusSeconds(30))
                .claim("roles", user == null ? auth.getAuthorities().stream().map(a -> a.getAuthority().replace("ROLE_", "")).toList() : List.of(user.role()));
        if (user != null) {
            claims.claim("user_id", user.id());
            if (user.customerId() != null) claims.claim("customer_id", user.customerId());
        }
        String token = encoder.encode(JwtEncoderParameters.from(claims.build())).getTokenValue();
        var request = exchange.getRequest().mutate().headers(headers -> {
            headers.remove("X-Internal-Token"); headers.remove("X-Actor"); headers.remove("X-User-Role");
            headers.remove(HttpHeaders.COOKIE); headers.remove("X-CSRF-TOKEN"); headers.setBearerAuth(token);
        }).build();
        return chain.filter(exchange.mutate().request(request).build());
    }
}
