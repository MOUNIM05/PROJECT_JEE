package com.mounim.credit.security;

import com.mounim.security.KeyFiles;
import com.nimbusds.jwt.JWTParser;
import java.text.ParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class CreditSecurity {
    public static final String LOCAL_ISSUER = "ebank-gateway";
    private static final Set<String> CREDIT_ROLES = Set.of("CLIENT", "CONSEILLER");

    @Bean
    SecurityFilterChain creditAccess(HttpSecurity http, JwtDecoder creditDecoder,
                                     @Value("${app.credit.oidc.audience}") String oidcAudience) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Set<String> roles = new HashSet<>();
            if (LOCAL_ISSUER.equals(jwt.getClaimAsString("iss"))) {
                collectRoles(roles, jwt.getClaims().get("roles"));
            } else {
                if (jwt.getClaims().get("realm_access") instanceof Map<?, ?> realm) {
                    collectRoles(roles, realm.get("roles"));
                }
                if (jwt.getClaims().get("resource_access") instanceof Map<?, ?> resources
                        && resources.get(oidcAudience) instanceof Map<?, ?> client) {
                    collectRoles(roles, client.get("roles"));
                }
            }
            return roles.stream().<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
        });

        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/credits").hasRole("CLIENT")
                        .requestMatchers(HttpMethod.GET, "/credits/my-requests").hasRole("CLIENT")
                        .requestMatchers(HttpMethod.GET, "/credits", "/credits/dashboard").hasRole("CONSEILLER")
                        .requestMatchers(HttpMethod.GET, "/credits/*").hasAnyRole("CLIENT", "CONSEILLER")
                        .requestMatchers(HttpMethod.PATCH, "/credits/*/accept", "/credits/*/reject").hasRole("CONSEILLER")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server.jwt(jwt -> jwt.decoder(creditDecoder).jwtAuthenticationConverter(converter)))
                .build();
    }

    @Bean
    JwtDecoder creditDecoder(@Value("${app.keys-dir}") String directory,
                             @Value("${app.credit.oidc.issuer}") String oidcIssuer,
                             @Value("${app.credit.oidc.audience}") String oidcAudience) {
        var local = NimbusJwtDecoder.withPublicKey(KeyFiles.publicKey(directory)).build();
        configureValidator(local, LOCAL_ISSUER, "ebank-services");
        if (oidcIssuer.isBlank()) {
            return local;
        }

        var oidc = new SupplierJwtDecoder(() -> {
            var decoder = NimbusJwtDecoder.withIssuerLocation(oidcIssuer).build();
            configureValidator(decoder, oidcIssuer, oidcAudience);
            return decoder;
        });
        return token -> {
            String issuer;
            try {
                issuer = JWTParser.parse(token).getJWTClaimsSet().getIssuer();
            } catch (ParseException invalid) {
                throw new BadJwtException("Jeton illisible.", invalid);
            }
            if (LOCAL_ISSUER.equals(issuer)) {
                return local.decode(token);
            }
            if (oidcIssuer.equals(issuer)) {
                return oidc.decode(token);
            }
            throw new BadJwtException("Émetteur inconnu.");
        };
    }

    private static void configureValidator(NimbusJwtDecoder decoder, String issuer, String audience) {
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), jwt ->
                jwt.getExpiresAt() != null && jwt.getAudience() != null && jwt.getAudience().contains(audience)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Audience ou expiration invalide.", null))));
    }

    private static void collectRoles(Set<String> roles, Object value) {
        if (value instanceof List<?> claims) {
            for (Object role : claims) {
                if (role instanceof String name && CREDIT_ROLES.contains(name)) {
                    roles.add(name);
                }
            }
        }
    }
}
