package com.mounim.notification;

import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.awaitility.Awaitility.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Vrai broker Kafka embarqué : les messages traversent le topic, comme en exécution. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.kafka.listener.auto-startup=true",
        "spring.datasource.url=jdbc:h2:mem:notifications;DB_CLOSE_DELAY=-1", "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}"})
@EmbeddedKafka(partitions = 1, topics = "credit-events")
@AutoConfigureMockMvc
class NotificationFlowTest {
    static final Path KEYS;
    static final KeyPair PAIR;
    static {
        try {
            KEYS = Files.createTempDirectory("notification-keys-");
            var generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); PAIR = generator.generateKeyPair();
            Files.write(KEYS.resolve("public.der"), PAIR.getPublic().getEncoded());
            Files.writeString(KEYS.resolve("service-token.txt"), "internal-test-token-with-at-least-forty-characters-123456");
        } catch (Exception failure) { throw new ExceptionInInitializerError(failure); }
    }
    @DynamicPropertySource static void keys(DynamicPropertyRegistry registry) { registry.add("app.keys-dir", KEYS::toString); }
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired NotificationRepository notifications;
    @Autowired MockMvc mvc;
    @BeforeEach void clean() { notifications.deleteAll(); }

    @Test void replayedAndUnreadableEventsNeverDuplicateNotifications() throws Exception {
        String accepted = event("e-accepted", "CR-1", 7, "ACCEPTEE", "Dossier complet");
        for (int i = 0; i < 3; i++) kafka.send("credit-events", "CR-1", accepted).get();
        kafka.send("credit-events", "CR-1", "{illisible").get();
        kafka.send("credit-events", "CR-1", "{\"eventId\":\"e-x\",\"type\":\"CreditRequested\"}").get();
        // Le dernier message prouve que les précédents ont tous été consommés (une seule partition).
        kafka.send("credit-events", "CR-2", event("e-refused", "CR-2", 7, "REFUSEE", "Revenus insuffisants")).get();
        await().atMost(Duration.ofSeconds(20)).until(() -> notifications.existsByEventId("e-refused"));
        assertThat(notifications.count()).isEqualTo(2);
        mvc.perform(as(get("/notifications"), "CLIENT", 7)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[?(@.reference=='CR-2')].reason").value("Revenus insuffisants"))
                .andExpect(jsonPath("$.content[?(@.reference=='CR-1')].status").value("ACCEPTEE"));
    }

    @Test void clientsOnlySeeAndMarkTheirOwnNotifications() throws Exception {
        var mine = notifications.save(new Notification(new CreditDecided("a", "CreditDecided", "CR-A", 7L, new java.math.BigDecimal("10.00"), 6, "REFUSEE", "Motif", Instant.now())));
        notifications.save(new Notification(new CreditDecided("b", "CreditDecided", "CR-B", 7L, new java.math.BigDecimal("10.00"), 6, "ACCEPTEE", "Ok", Instant.now())));
        long id = mine.view().id();
        mvc.perform(get("/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/notifications").header("X-Internal-Token", "internal-test-token-with-at-least-forty-characters-123456")).andExpect(status().isForbidden());
        mvc.perform(as(get("/notifications"), "CONSEILLER", null)).andExpect(status().isForbidden());
        mvc.perform(as(get("/notifications"), "CLIENT", null)).andExpect(status().isForbidden());
        mvc.perform(as(get("/notifications"), "CLIENT", 8)).andExpect(jsonPath("$.content.length()").value(0));
        mvc.perform(as(patch("/notifications/" + id + "/read"), "CLIENT", 8)).andExpect(status().isNotFound());
        mvc.perform(as(get("/notifications/unread-count"), "CLIENT", 7)).andExpect(jsonPath("$.unread").value(2));
        mvc.perform(as(patch("/notifications/" + id + "/read"), "CLIENT", 7)).andExpect(jsonPath("$.read").value(true));
        mvc.perform(as(get("/notifications/unread-count"), "CLIENT", 7)).andExpect(jsonPath("$.unread").value(1));
        mvc.perform(as(patch("/notifications/read-all"), "CLIENT", 7)).andExpect(jsonPath("$.updated").value(1));
        mvc.perform(as(get("/notifications/unread-count"), "CLIENT", 7)).andExpect(jsonPath("$.unread").value(0));
    }

    private static String event(String id, String reference, long customer, String status, String reason) {
        return "{\"eventId\":\"" + id + "\",\"type\":\"CreditDecided\",\"version\":1,\"reference\":\"" + reference + "\",\"customerId\":" + customer
                + ",\"amount\":1200.50,\"durationMonths\":12,\"channel\":\"ANGULAR\",\"status\":\"" + status + "\",\"reason\":\"" + reason
                + "\",\"submittedAt\":\"2026-04-05T12:00:00Z\",\"decidedAt\":\"2026-04-05T12:01:00Z\"}";
    }
    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String role, Integer customer) {
        var key = new RSAKey.Builder((RSAPublicKey) PAIR.getPublic()).privateKey(PAIR.getPrivate()).build();
        var claims = JwtClaimsSet.builder().issuer("ebank-gateway").subject("u").audience(List.of("ebank-services"))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("roles", List.of(role));
        if (customer != null) claims.claim("customer_id", customer);
        return request.header("Authorization", "Bearer " + new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)))
                .encode(JwtEncoderParameters.from(claims.build())).getTokenValue());
    }
}
