package com.mounim.gateway.auth;

import com.mounim.security.KeyFiles;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.util.matcher.*;
import reactor.core.publisher.Mono;

/**
 * Accès OAuth 2.0 de l'application Angular. Les requêtes portant un jeton Bearer sont validées avec Keycloak ;
 * les autres continuent d'utiliser la session locale de {@link GatewaySecurity}.
 */
@Configuration
@ConditionalOnProperty(name = "app.security.enabled", havingValue = "true", matchIfMissing = true)
public class KeycloakSecurity {
    /** Seuls ces rôles du realm ont un sens ici : un rôle ADMIN créé dans Keycloak n'ouvre aucun droit. */
    static final Set<String> ROLES = Set.of("CLIENT", "CONSEILLER");

    /** Échanges avec mcp-server et ai-agent-service, authentifiés par le secret interservices. */
    @Bean @Order(1)
    SecurityWebFilterChain internalCalls(ServerHttpSecurity http, @Value("${app.keys-dir}") String keys) {
        byte[] expected = KeyFiles.internalToken(keys).getBytes(StandardCharsets.UTF_8);
        return http.securityMatcher(ServerWebExchangeMatchers.pathMatchers("/internal/**"))
                .csrf(csrf -> csrf.disable())
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(auth -> auth.anyExchange().access((user, context) -> {
                    String token = context.getExchange().getRequest().getHeaders().getFirst("X-Internal-Token");
                    return Mono.just(new AuthorizationDecision(token != null
                            && MessageDigest.isEqual(expected, token.getBytes(StandardCharsets.UTF_8))));
                }))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((exchange, failure) ->
                        GatewaySecurity.json(exchange, HttpStatus.UNAUTHORIZED, "Justificatif interservices requis.")))
                .build();
    }

    @Bean @Order(2)
    SecurityWebFilterChain keycloakAccess(ServerHttpSecurity http, ReactiveJwtDecoder keycloakDecoder) {
        ServerWebExchangeMatcher bearer = exchange -> {
            String header = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            return header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)
                    ? ServerWebExchangeMatcher.MatchResult.match() : ServerWebExchangeMatcher.MatchResult.notMatch();
        };
        return http.securityMatcher(bearer)
                .csrf(csrf -> csrf.disable()) // Aucun cookie n'authentifie ces requêtes.
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .authorizeExchange(auth -> auth
                        .pathMatchers(HttpMethod.POST, "/credits").hasRole("CLIENT")
                        .pathMatchers(HttpMethod.GET, "/credits/my-requests").hasRole("CLIENT")
                        .pathMatchers(HttpMethod.GET, "/credits", "/credits/dashboard").hasRole("CONSEILLER")
                        .pathMatchers(HttpMethod.GET, "/credits/*").hasAnyRole("CLIENT", "CONSEILLER")
                        .pathMatchers(HttpMethod.PATCH, "/credits/*/accept", "/credits/*/reject").hasRole("CONSEILLER")
                        .pathMatchers(HttpMethod.GET, "/notifications", "/notifications/unread-count", "/accounts/my-statements").hasRole("CLIENT")
                        .pathMatchers(HttpMethod.PATCH, "/notifications/*/read", "/notifications/read-all").hasRole("CLIENT")
                        .pathMatchers("/telegram/link", "/telegram/link-code").hasRole("CLIENT")
                        .anyExchange().denyAll())
                .oauth2ResourceServer(server -> server
                        .jwt(jwt -> jwt.jwtDecoder(keycloakDecoder).jwtAuthenticationConverter(token ->
                                Mono.just(new JwtAuthenticationToken(token, roles(token).stream()
                                        .map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList()))))
                        .authenticationEntryPoint((exchange, failure) ->
                                GatewaySecurity.json(exchange, HttpStatus.UNAUTHORIZED, "Jeton absent, invalide ou expire."))
                        .accessDeniedHandler((exchange, failure) ->
                                GatewaySecurity.json(exchange, HttpStatus.FORBIDDEN, "Votre role ne permet pas cette action.")))
                .build();
    }

    @Bean
    ReactiveJwtDecoder keycloakDecoder(@Value("${app.oidc.issuer}") String issuer, @Value("${app.oidc.audience}") String audience) {
        if (issuer.isBlank()) return token -> Mono.error(new BadJwtException("Keycloak n'est pas configure."));
        // Résolution au premier jeton : la Gateway peut démarrer avant Keycloak.
        return new SupplierReactiveJwtDecoder(() -> {
            var decoder = NimbusReactiveJwtDecoder.withIssuerLocation(issuer).build();
            OAuth2TokenValidator<Jwt> restricted = token -> token.getExpiresAt() != null && token.getAudience() != null
                    && token.getAudience().contains(audience) ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Audience ou expiration invalide.", null));
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), restricted));
            return decoder;
        });
    }

    static List<String> roles(Jwt token) {
        if (token.getClaims().get("realm_access") instanceof Map<?, ?> realm && realm.get("roles") instanceof Collection<?> names)
            return names.stream().filter(String.class::isInstance).map(String.class::cast).filter(ROLES::contains).toList();
        return List.of();
    }

    /** Identifiant du dossier client, attribué par l'administrateur Keycloak et non modifiable par l'utilisateur. */
    public static Optional<Long> customerId(Jwt token) {
        try {
            long id = Long.parseLong(String.valueOf(token.getClaims().get("customer_id")));
            return id > 0 ? Optional.of(id) : Optional.empty();
        } catch (NumberFormatException absent) { return Optional.empty(); }
    }
}
