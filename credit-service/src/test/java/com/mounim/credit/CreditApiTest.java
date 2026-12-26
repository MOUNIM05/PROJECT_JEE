package com.mounim.credit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mounim.credit.messaging.OutboxPublisher;
import com.mounim.credit.repository.CreditRequestRepository;
import com.mounim.credit.repository.OutboxRepository;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false", "spring.datasource.url=jdbc:h2:mem:credit_api;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class CreditApiTest {
    private static final String INTERNAL_SECRET = UUID.randomUUID().toString() + UUID.randomUUID();
    private static final Instant DEPOSIT = Instant.parse("2026-04-05T12:00:00Z");
    private static final String VALID_REQUEST = "{\"amount\":1200.50,\"durationMonths\":12}";
    private static final HttpServer SUPPORT;
    private static final Path KEYS;
    private static final RSAKey LOCAL_KEY;
    private static final RSAKey OIDC_KEY;

    static {
        try {
            KEYS = Files.createTempDirectory("credit-api-keys-");
            LOCAL_KEY = newKey("credit-local-test");
            OIDC_KEY = newKey("credit-oidc-test");
            Files.write(KEYS.resolve("public.der"), LOCAL_KEY.toRSAPublicKey().getEncoded());
            Files.writeString(KEYS.resolve("service-token.txt"), INTERNAL_SECRET);
            SUPPORT = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SUPPORT.createContext("/customers/", CreditApiTest::customer);
            SUPPORT.createContext("/realms/ebank/.well-known/openid-configuration", exchange -> respond(exchange, 200,
                    "{\"issuer\":\"" + oidcIssuer() + "\",\"jwks_uri\":\"" + oidcIssuer() + "/certs\"}"));
            SUPPORT.createContext("/realms/ebank/certs", exchange -> respond(exchange, 200, new JWKSet(OIDC_KEY.toPublicJWK()).toString()));
            SUPPORT.start();
        } catch (Exception failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired CreditRequestRepository credits;
    @Autowired OutboxRepository outbox;
    @MockitoBean Clock clock;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry config) {
        config.add("app.keys-dir", KEYS::toString);
        config.add("app.customer.url", CreditApiTest::supportUrl);
        config.add("app.credit.oidc.issuer", CreditApiTest::oidcIssuer);
    }

    @AfterAll
    static void closeFixture() throws IOException {
        SUPPORT.stop(0);
        Files.deleteIfExists(KEYS.resolve("public.der"));
        Files.deleteIfExists(KEYS.resolve("service-token.txt"));
        Files.deleteIfExists(KEYS);
    }

    @BeforeEach
    void reset() {
        credits.deleteAll();
        outbox.deleteAll();
        when(clock.instant()).thenReturn(DEPOSIT);
    }

    @Test
    void verifiesOwnershipAndSeparationOfRoles() throws Exception {
        String client = customerToken(11L);
        String other = customerToken(22L);
        String advisor = advisorToken();
        var deposit = send("POST", "/credits", client, VALID_REQUEST);
        assertThat(deposit.statusCode()).isEqualTo(201);
        var request = json.readTree(deposit.body());
        String path = "/credits/" + request.path("reference").asText();
        assertThat(deposit.headers().firstValue("Location")).contains(path);
        assertThat(request.path("status").asText()).isEqualTo("EN_ATTENTE");
        assertThat(request.path("channel").asText()).isEqualTo("ANGULAR");
        assertThat(request.path("customerId").asLong()).isEqualTo(11);
        assertThat(request.path("amount").decimalValue()).isEqualByComparingTo("1200.50");
        assertThat(request.path("decidedAt").isNull()).isTrue();
        assertThat(send("GET", path, null, null).statusCode()).isEqualTo(401);
        assertThat(send("GET", path, other, null).statusCode()).isEqualTo(404);
        assertThat(send("GET", path, client, null).statusCode()).isEqualTo(200);
        assertThat(send("GET", path, advisor, null).statusCode()).isEqualTo(200);
        assertThat(json.readTree(send("GET", "/credits/my-requests", other, null).body()).path("content")).isEmpty();
        assertThat(json.readTree(send("GET", "/credits/my-requests", client, null).body()).path("content")).hasSize(1);
        assertThat(json.readTree(send("GET", "/credits", advisor, null).body()).path("content")).hasSize(1);
        assertThat(send("GET", "/credits/dashboard", client, null).statusCode()).isEqualTo(403);
        assertThat(send("GET", "/credits", client, null).statusCode()).isEqualTo(403);
        assertThat(send("PATCH", path + "/accept", client, "{\"reason\":\"test\"}").statusCode()).isEqualTo(403);
        assertThat(send("POST", "/credits", advisor, VALID_REQUEST).statusCode()).isEqualTo(403);
        assertThat(send("GET", "/credits/my-requests", advisor, null).statusCode()).isEqualTo(403);
        assertThat(send("GET", "/credits", local(Map.of("roles", List.of("ADMIN"))), null).statusCode()).isEqualTo(403);
    }

    @Test
    void validatesPayloadAndChecksTheRealCustomerHttpResponse() throws Exception {
        String client = customerToken(11L);
        for (String invalid : List.of("{}", "{\"amount\":0,\"durationMonths\":12}",
                "{\"amount\":-1,\"durationMonths\":12}", "{\"amount\":1.001,\"durationMonths\":12}",
                "{\"amount\":100000000000000000,\"durationMonths\":12}", "{\"amount\":1,\"durationMonths\":0}",
                "{\"amount\":1,\"durationMonths\":-2}", "{\"amount\":1,\"durationMonths\":2.5}",
                "{\"amount\":1,\"durationMonths\":2,\"customerId\":22}")) {
            assertThat(send("POST", "/credits", client, invalid).statusCode()).as(invalid).isEqualTo(400);
        }
        assertThat(send("POST", "/credits", local(Map.of("roles", List.of("CLIENT"))), VALID_REQUEST).statusCode()).isEqualTo(403);
        assertThat(send("POST", "/credits", customerToken(45L), VALID_REQUEST).statusCode()).isEqualTo(404);
        assertThat(send("POST", "/credits", customerToken(99L), VALID_REQUEST).statusCode()).isEqualTo(503);
        assertThat(send("POST", "/credits", client, "{\"amount\":30,\"durationMonths\":2,\"channel\":\"TELEGRAM\"}").statusCode()).isEqualTo(403);
        assertThat(credits.count()).isZero();
    }

    @Test
    void acceptsBothAuthenticatedChannelsAndComputesFilteredDashboard() throws Exception {
        String client = customerToken(11L);
        String telegram = token(OIDC_KEY, oidcIssuer(), "credit-service", Map.of("customer_id", 11L,
                "credit_channel", "TELEGRAM", "resource_access", Map.of("credit-service", Map.of("roles", List.of("CLIENT")))));
        String advisor = advisorToken();
        String angularRef = create(client);
        String telegramRef = create(telegram);
        String pendingRef = create(telegram);
        when(clock.instant()).thenReturn(DEPOSIT.plusSeconds(24 * 60 * 60));
        create(client);
        when(clock.instant()).thenReturn(DEPOSIT.plusSeconds(30));
        var invalid = send("PATCH", angularRef + "/accept", advisor, "{\"reason\":\"  \"}");
        assertThat(invalid.statusCode()).isEqualTo(400);
        var accepted = send("PATCH", angularRef + "/accept", advisor, "{\"reason\":\"  Dossier complet  \"}");
        assertThat(accepted.statusCode()).isEqualTo(200);
        assertThat(json.readTree(accepted.body()).path("decisionReason").asText()).isEqualTo("Dossier complet");
        assertThat(json.readTree(accepted.body()).path("advisorId").asText()).isEqualTo("advisor-7");
        when(clock.instant()).thenReturn(DEPOSIT.plusSeconds(90));
        var rejected = send("PATCH", telegramRef + "/reject", advisor, "{\"reason\":\"Dossier incomplet\"}");
        assertThat(rejected.statusCode()).isEqualTo(200);
        assertThat(json.readTree(rejected.body()).path("status").asText()).isEqualTo("REFUSEE");
        assertThat(json.readTree(rejected.body()).path("channel").asText()).isEqualTo("TELEGRAM");
        assertThat(json.readTree(rejected.body()).path("decidedAt").asText()).isEqualTo(DEPOSIT.plusSeconds(90).toString());
        assertThat(send("PATCH", telegramRef + "/accept", advisor, "{\"reason\":\"test\"}").statusCode()).isEqualTo(409);
        var dashboard = send("GET", "/credits/dashboard?from=2026-04-05&to=2026-04-05", advisor, null);
        assertThat(dashboard.statusCode()).withFailMessage(dashboard.body()).isEqualTo(200);
        JsonNode metrics = json.readTree(dashboard.body());
        assertThat(metrics.path("pending").asInt()).isEqualTo(1);
        assertThat(metrics.path("accepted").asInt()).isEqualTo(1);
        assertThat(metrics.path("rejected").asInt()).isEqualTo(1);
        assertThat(metrics.path("averageProcessingSeconds").decimalValue()).isEqualByComparingTo("60");
        var pendingOnly = json.readTree(send("GET", "/credits/dashboard?from=2026-04-06", advisor, null).body());
        assertThat(pendingOnly.path("pending").asInt()).isEqualTo(1);
        assertThat(pendingOnly.path("averageProcessingSeconds").isNull()).isTrue();
        assertThat(send("GET", "/credits/dashboard?from=2026-04-07&to=2026-04-01", advisor, null).statusCode()).isEqualTo(400);
        assertThat(send("GET", pendingRef, client, null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/credits/not-a-reference", advisor, null).statusCode()).isEqualTo(404);
        assertThat(credits.count()).isEqualTo(4);
    }

    @Test
    void serializesConcurrentDecisionsAndRetainsTheWinner() throws Exception {
        String path = create(customerToken(11L));
        String advisor = advisorToken();
        var accept = http.sendAsync(request("PATCH", path + "/accept", advisor, "{\"reason\":\"Eligible\"}"), HttpResponse.BodyHandlers.ofString());
        var reject = http.sendAsync(request("PATCH", path + "/reject", advisor, "{\"reason\":\"Ineligible\"}"), HttpResponse.BodyHandlers.ofString());
        var first = accept.get(20, TimeUnit.SECONDS);
        var second = reject.get(20, TimeUnit.SECONDS);
        assertThat(List.of(first.statusCode(), second.statusCode())).containsExactlyInAnyOrder(200, 409);
        var winner = first.statusCode() == 200 ? first : second;
        assertThat(json.readTree(send("GET", path, advisor, null).body())).isEqualTo(json.readTree(winner.body()));
    }

    @Test
    void rejectsWrongAudienceUnknownIssuerAndForgedSignature() throws Exception {
        String data = "/credits/my-requests";
        var claims = Map.<String, Object>of("roles", List.of("CLIENT"), "customer_id", 11L);
        assertThat(send("GET", data, token(LOCAL_KEY, "ebank-gateway", "wrong-audience", claims), null).statusCode()).isEqualTo(401);
        assertThat(send("GET", data, token(LOCAL_KEY, "unknown-issuer", "ebank-services", claims), null).statusCode()).isEqualTo(401);
        assertThat(send("GET", data, token(OIDC_KEY, "ebank-gateway", "ebank-services", claims), null).statusCode()).isEqualTo(401);
        assertThat(send("GET", data, token(OIDC_KEY, oidcIssuer(), "credit-service", claims), null).statusCode()).isEqualTo(403);
    }

    @Test
    void replaysDepositsWithTheSameKeyOnlyForTheSameClient() throws Exception {
        String key = "cle-de-demande-0001";
        var first = json.readTree(deposit(customerToken(11L), key, VALID_REQUEST, 201));
        assertThat(json.readTree(deposit(customerToken(11L), key, VALID_REQUEST, 201)).path("reference")).isEqualTo(first.path("reference"));
        deposit(customerToken(11L), key, "{\"amount\":99,\"durationMonths\":12}", 409);
        deposit(customerToken(11L), "court", VALID_REQUEST, 400);
        assertThat(json.readTree(deposit(customerToken(22L), key, VALID_REQUEST, 201)).path("reference")).isNotEqualTo(first.path("reference"));
        assertThat(credits.count()).isEqualTo(2);
        var parallel = List.of(1, 2, 3, 4).stream().map(i -> http.sendAsync(keyed(customerToken(11L), "cle-concurrente-01", VALID_REQUEST),
                HttpResponse.BodyHandlers.ofString())).toList();
        for (var response : parallel) assertThat(response.get(20, TimeUnit.SECONDS).statusCode()).isEqualTo(201);
        assertThat(credits.count()).isEqualTo(3);
    }

    @Test
    void filtersTheAdvisorListByStatusAndPeriod() throws Exception {
        String decided = create(customerToken(11L));
        create(customerToken(22L));
        send("PATCH", decided + "/accept", advisorToken(), "{\"reason\":\"Complet\"}");
        for (var expected : Map.of("?status=ACCEPTEE", 1, "?status=REFUSEE", 0, "?from=2026-04-05&to=2026-04-05", 2,
                "?from=2026-04-06", 0, "?status=EN_ATTENTE&to=2026-04-05", 1).entrySet()) {
            var page = json.readTree(send("GET", "/credits" + expected.getKey(), advisorToken(), null).body());
            assertThat(page.path("content")).as(expected.getKey()).hasSize(expected.getValue());
        }
        assertThat(send("GET", "/credits?status=INCONNU", advisorToken(), null).statusCode()).isEqualTo(400);
    }

    @Test
    @SuppressWarnings("unchecked")
    void storesOneEventPerDecisionAndKeepsItUntilKafkaAccepts() throws Exception {
        String path = create(customerToken(11L));
        assertThat(outbox.count()).isZero();
        send("PATCH", path + "/reject", advisorToken(), "{\"reason\":\"Revenus insuffisants\"}");
        assertThat(send("PATCH", path + "/accept", advisorToken(), "{\"reason\":\"Trop tard\"}").statusCode()).isEqualTo(409);
        assertThat(outbox.count()).isEqualTo(1);
        var event = outbox.findAll().getFirst();
        var payload = json.readTree(event.getPayload());
        assertThat(payload.path("eventId").asText()).isEqualTo(event.getEventId());
        assertThat(payload.path("status").asText()).isEqualTo("REFUSEE");
        assertThat(payload.path("customerId").asLong()).isEqualTo(11);
        assertThat(payload.path("reason").asText()).isEqualTo("Revenus insuffisants");
        assertThat(payload.path("decidedAt").asText()).isEqualTo(DEPOSIT.toString());

        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send("credit-events", event.getReference(), event.getPayload()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("panne")), CompletableFuture.completedFuture(null));
        var publisher = new OutboxPublisher(outbox, kafka, clock, "credit-events");
        publisher.publishPending();
        assertThat(outbox.findAll().getFirst().getPublishedAt()).isNull();
        publisher.publishPending();
        publisher.publishPending();
        assertThat(outbox.findAll().getFirst().getPublishedAt()).isEqualTo(DEPOSIT);
        verify(kafka, times(2)).send(any(), any(), any());
    }

    private String deposit(String auth, String key, String body, int status) throws Exception {
        var response = http.send(keyed(auth, key, body), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).withFailMessage(response.body()).isEqualTo(status);
        return response.body();
    }

    private HttpRequest keyed(String auth, String key, String body) {
        return HttpRequest.newBuilder(request("POST", "/credits", auth, body), (name, value) -> true).header("Idempotency-Key", key).build();
    }

    private String create(String auth) throws Exception {
        var created = send("POST", "/credits", auth, VALID_REQUEST);
        assertThat(created.statusCode()).withFailMessage(created.body()).isEqualTo(201);
        return created.headers().firstValue("Location").orElseThrow();
    }

    private HttpResponse<String> send(String method, String path, String auth, String body) throws Exception {
        return http.send(request(method, path, auth, body), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String method, String path, String auth, String body) {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(14));
        if (auth != null) builder.header("Authorization", "Bearer " + auth);
        if (body != null) builder.header("Content-Type", "application/json");
        return builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static String customerToken(Long id) {
        return local(Map.of("roles", List.of("CLIENT"), "customer_id", id));
    }

    private static String advisorToken() {
        return local(Map.of("roles", List.of("CONSEILLER"), "user_id", "advisor-7"));
    }

    private static String local(Map<String, Object> claims) {
        return token(LOCAL_KEY, "ebank-gateway", "ebank-services", claims);
    }

    private static String token(RSAKey key, String issuer, String audience, Map<String, Object> fields) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience)).subject("test-principal")
                .issuedAt(now).expiresAt(now.plusSeconds(300));
        fields.forEach(claims::claim);
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)))
                .encode(JwtEncoderParameters.from(claims.build())).getTokenValue();
    }

    private static RSAKey newKey(String id) throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var key = generator.generateKeyPair();
        return new RSAKey.Builder((RSAPublicKey) key.getPublic()).privateKey(key.getPrivate()).keyID(id).build();
    }

    private static void customer(HttpExchange exchange) throws IOException {
        if (!INTERNAL_SECRET.equals(exchange.getRequestHeaders().getFirst("X-Internal-Token"))) {
            respond(exchange, 401, "{}");
            return;
        }
        String path = exchange.getRequestURI().getPath();
        switch (path) {
            case "/customers/11" -> respond(exchange, 200, "{\"id\":11,\"name\":\"Client test\",\"email\":\"client@example.test\"}");
            case "/customers/22" -> respond(exchange, 200, "{\"id\":22}");
            case "/customers/99" -> respond(exchange, 503, "{}");
            default -> respond(exchange, 404, "{}");
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
    }

    private static String supportUrl() { return "http://127.0.0.1:" + SUPPORT.getAddress().getPort(); }

    private static String oidcIssuer() { return supportUrl() + "/realms/ebank"; }
}
