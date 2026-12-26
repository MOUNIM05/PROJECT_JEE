package com.mounim.gateway.auth;

import com.mounim.security.KeyFiles;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

/** Jetons internes de courte durée, signés par la Gateway et vérifiés par chaque microservice. */
@Component
@ConditionalOnProperty(name = "app.security.enabled", havingValue = "true", matchIfMissing = true)
public class BackendTokens {
    private final JwtEncoder encoder;

    public BackendTokens(@Value("${app.keys-dir:.local/keys}") String directory) {
        var key = new RSAKey.Builder(KeyFiles.publicKey(directory)).privateKey(KeyFiles.privateKey(directory)).keyID("ebank-local").build();
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    public String issue(String subject, List<String> roles, Map<String, Object> attributes) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer("ebank-gateway").subject(subject)
                .audience(List.of("ebank-services")).issuedAt(now).expiresAt(now.plusSeconds(30)).claim("roles", roles);
        attributes.forEach(claims::claim);
        return encoder.encode(JwtEncoderParameters.from(claims.build())).getTokenValue();
    }
}
