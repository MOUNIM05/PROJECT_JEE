package com.mounim.project_jee_customerservice;

import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="app.security.enabled=true") @AutoConfigureMockMvc @ActiveProfiles("test")
class ServiceSecurityTest {
    static final Path directory;
    static final KeyPair keys;
    static final String serviceToken="internal-test-token-with-at-least-forty-characters-123456";
    static {
        try { directory=Files.createTempDirectory("ebank-security-"); var generator=KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); keys=generator.generateKeyPair(); Files.write(directory.resolve("public.der"),keys.getPublic().getEncoded()); Files.writeString(directory.resolve("service-token.txt"),serviceToken); }
        catch(Exception e){ throw new ExceptionInInitializerError(e); }
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){ registry.add("app.keys-dir",directory::toString); registry.add("spring.datasource.url",()->"jdbc:h2:mem:customer_security"); }
    @Autowired MockMvc mvc;
    String token(String role,String audience,Instant expiry) {
        var rsa=new RSAKey.Builder((RSAPublicKey)keys.getPublic()).privateKey((RSAPrivateKey)keys.getPrivate()).build();
        var encoder=new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsa)));
        return encoder.encode(JwtEncoderParameters.from(JwtClaimsSet.builder().issuer("ebank-gateway").subject("operator@example.test").audience(List.of(audience)).issuedAt(Instant.now().minusSeconds(300)).expiresAt(expiry).claim("roles",List.of(role)).build())).getTokenValue();
    }
    @Test void rejectsUnauthenticatedForgedExpiredAndWrongAudienceRequests() throws Exception {
        mvc.perform(get("/customers")).andExpect(status().isUnauthorized());
        mvc.perform(get("/customers").header("X-User-Role","ADMIN")).andExpect(status().isUnauthorized());
        mvc.perform(get("/customers").header("Authorization","Bearer forged")).andExpect(status().isUnauthorized());
        mvc.perform(get("/customers").header("Authorization","Bearer "+token("ADMIN","wrong",Instant.now().plusSeconds(60)))).andExpect(status().isUnauthorized());
        mvc.perform(get("/customers").header("Authorization","Bearer "+token("ADMIN","ebank-services",Instant.now().minusSeconds(180)))).andExpect(status().isUnauthorized());
    }
    @Test void enforcesViewerOperatorAndInternalReadOnlyRoles() throws Exception {
        String body="{\"name\":\"Protected\",\"email\":\"protected-"+UUID.randomUUID()+"@example.test\"}";
        mvc.perform(get("/customers").header("Authorization","Bearer "+token("VIEWER","ebank-services",Instant.now().plusSeconds(60)))).andExpect(status().isOk());
        mvc.perform(post("/customers").header("Authorization","Bearer "+token("VIEWER","ebank-services",Instant.now().plusSeconds(60))).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/customers").header("Authorization","Bearer "+token("OPERATOR","ebank-services",Instant.now().plusSeconds(60))).contentType("application/json").content(body)).andExpect(status().isCreated());
        mvc.perform(get("/customers").header("X-Internal-Token",serviceToken)).andExpect(status().isOk());
        mvc.perform(post("/customers").header("X-Internal-Token",serviceToken).contentType("application/json").content(body)).andExpect(status().isForbidden());
    }
}
