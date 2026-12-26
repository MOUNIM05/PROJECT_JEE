package com.mounim.gateway;

import com.fasterxml.jackson.databind.*;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.*;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.*;

/** Émetteur OIDC local signé avec une clé distincte ; le backend renvoie les claims du jeton qu'il reçoit. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false", "app.security.enabled=true", "spring.datasource.url=jdbc:h2:mem:gateway_keycloak;DB_CLOSE_DELAY=-1"})
class KeycloakAccessTest {
    static final String SECRET = "long-test-token-used-for-internal-services-only-12345";
    static final Path KEYS;
    static final HttpServer SUPPORT;
    static final RSAKey REALM_KEY;
    static {
        try {
            KEYS = Files.createTempDirectory("gateway-keycloak-");
            KeyPair local = pair();
            Files.write(KEYS.resolve("public.der"), local.getPublic().getEncoded());
            Files.write(KEYS.resolve("private.der"), local.getPrivate().getEncoded());
            Files.writeString(KEYS.resolve("service-token.txt"), SECRET);
            KeyPair realm = pair();
            REALM_KEY = new RSAKey.Builder((RSAPublicKey) realm.getPublic()).privateKey(realm.getPrivate()).keyID("realm").build();
            SUPPORT = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SUPPORT.createContext("/realms/ebank/.well-known/openid-configuration", exchange -> respond(exchange,
                    "{\"issuer\":\"" + issuer() + "\",\"jwks_uri\":\"" + issuer() + "/certs\"}"));
            SUPPORT.createContext("/realms/ebank/certs", exchange -> respond(exchange, new JWKSet(REALM_KEY.toPublicJWK()).toString()));
            SUPPORT.createContext("/", exchange -> {
                try { respond(exchange, SignedJWT.parse(exchange.getRequestHeaders().getFirst("Authorization").substring(7)).getJWTClaimsSet().toString()); }
                catch (java.text.ParseException invalid) { throw new IOException(invalid); }
            });
            SUPPORT.start();
        } catch (Exception failure) { throw new ExceptionInInitializerError(failure); }
    }
    @DynamicPropertySource static void settings(DynamicPropertyRegistry registry) {
        registry.add("app.keys-dir", KEYS::toString);
        registry.add("app.oidc.issuer", KeycloakAccessTest::issuer);
        for (String name : List.of("customer-service", "ebank-service", "credit-service", "notification-service"))
            registry.add("spring.cloud.discovery.client.simple.instances." + name + "[0].uri", KeycloakAccessTest::url);
    }
    @AfterAll static void stop() { SUPPORT.stop(0); }
    @LocalServerPort int port;
    final ObjectMapper json = new ObjectMapper();
    final HttpClient http = HttpClient.newHttpClient();

    @Test void appliesRolesAndForwardsTheRightTokenToEachService() throws Exception {
        String client = client(41), advisor = token("credit-service", 300, Map.of("realm_access", Map.of("roles", List.of("CONSEILLER"))));
        // Credit-Service reçoit le jeton Keycloak d'origine, les autres un jeton interne avec les mêmes droits.
        assertThat(body("GET", "/credits/my-requests", client, 200).path("iss").asText()).isEqualTo(issuer());
        var internal = body("GET", "/notifications", client, 200);
        assertThat(internal.path("iss").asText()).isEqualTo("ebank-gateway");
        assertThat(internal.path("customer_id").asLong()).isEqualTo(41);
        assertThat(internal.path("roles").get(0).asText()).isEqualTo("CLIENT");
        assertThat(body("GET", "/accounts/my-statements", client, 200).path("customer_id").asLong()).isEqualTo(41);
        body("GET", "/credits/dashboard", advisor, 200);

        for (String path : List.of("/credits", "/credits/dashboard", "/customers", "/accounts", "/auth/users", "/accounts/audit"))
            body("GET", path, client, 403);
        body("PATCH", "/credits/CR-1/accept", client, 403);
        for (String path : List.of("/credits/my-requests", "/notifications", "/accounts/my-statements", "/telegram/link", "/customers"))
            body("GET", path, advisor, 403);
        body("POST", "/credits", advisor, 403);
        // Un rôle ADMIN venu de Keycloak n'ouvre aucun droit de gestion.
        body("GET", "/customers", token("credit-service", 300, Map.of("realm_access", Map.of("roles", List.of("ADMIN")))), 403);
    }

    @Test void refusesInvalidTokens() throws Exception {
        body("GET", "/credits/my-requests", "faux", 401);
        body("GET", "/credits/my-requests", token("autre-application", 300, clientClaims(41)), 401);
        body("GET", "/credits/my-requests", token("credit-service", -300, clientClaims(41)), 401);
        body("GET", "/credits/my-requests", null, 401);
        body("GET", "/notifications", null, 401);
    }

    @Test void linksTelegramOnceAndIssuesRestrictedTokens() throws Exception {
        String client = client(52), other = client(53);
        assertThat(body("GET", "/telegram/link", client, 200).path("linked").asBoolean()).isFalse();
        String code = body("POST", "/telegram/link-code", client, 200).path("code").asText();
        internal("/internal/telegram/token", null, "{\"telegramUserId\":900}", 401);
        internal("/internal/telegram/token", "mauvais-secret", "{\"telegramUserId\":900}", 401);
        internal("/internal/telegram/token", SECRET, "{\"telegramUserId\":900}", 404);
        assertThat(internal("/internal/telegram/link", SECRET, "{\"telegramUserId\":900,\"code\":\"AAAAAAAAAA\"}", 200).path("linked").asBoolean()).isFalse();
        String link = "{\"telegramUserId\":900,\"code\":\"" + code.toLowerCase(Locale.ROOT) + "\"}";
        assertThat(internal("/internal/telegram/link", SECRET, link, 200).path("linked").asBoolean()).isTrue();
        assertThat(internal("/internal/telegram/link", SECRET, link, 200).path("linked").asBoolean()).as("code à usage unique").isFalse();
        assertThat(body("GET", "/telegram/link", client, 200).path("linked").asBoolean()).isTrue();
        assertThat(body("GET", "/telegram/link", other, 200).path("linked").asBoolean()).isFalse();

        var issued = SignedJWT.parse(internal("/internal/telegram/token", SECRET, "{\"telegramUserId\":900}", 200).path("token").asText()).getJWTClaimsSet();
        assertThat(issued.getLongClaim("customer_id")).isEqualTo(52);
        assertThat(issued.getStringClaim("credit_channel")).isEqualTo("TELEGRAM");
        assertThat(issued.getStringListClaim("roles")).containsExactly("CLIENT");
        assertThat(issued.getExpirationTime().toInstant()).isBefore(Instant.now().plusSeconds(31));

        body("DELETE", "/telegram/link", client, 204);
        internal("/internal/telegram/token", SECRET, "{\"telegramUserId\":900}", 404);
        // Un client sans dossier EBank ne peut pas obtenir de code.
        body("POST", "/telegram/link-code", token("credit-service", 300, Map.of("realm_access", Map.of("roles", List.of("CLIENT")))), 403);
    }

    private JsonNode body(String method, String path, String token, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) request.header("Authorization", "Bearer " + token);
        return send(request, method + " " + path, status);
    }
    private JsonNode internal(String path, String secret, String payload, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload));
        if (secret != null) request.header("X-Internal-Token", secret);
        return send(request, path, status);
    }
    private JsonNode send(HttpRequest.Builder request, String label, int status) throws Exception {
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(label + " " + response.body()).isEqualTo(status);
        return response.body().isEmpty() ? json.nullNode() : json.readTree(response.body());
    }
    private static Map<String, Object> clientClaims(long customer) {
        return Map.of("realm_access", Map.of("roles", List.of("CLIENT")), "customer_id", customer);
    }
    private static String client(long customer) { return token("credit-service", 300, clientClaims(customer)); }
    private static String token(String audience, long seconds, Map<String, Object> fields) {
        var claims = JwtClaimsSet.builder().issuer(issuer()).audience(List.of(audience)).subject("kc-user")
                .issuedAt(Instant.now().minusSeconds(600)).expiresAt(Instant.now().plusSeconds(seconds));
        fields.forEach(claims::claim);
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(REALM_KEY))).encode(JwtEncoderParameters.from(claims.build())).getTokenValue();
    }
    private static KeyPair pair() throws Exception { var generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); return generator.generateKeyPair(); }
    private static void respond(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (var out = exchange.getResponseBody()) { out.write(bytes); }
    }
    private static String url() { return "http://127.0.0.1:" + SUPPORT.getAddress().getPort(); }
    private static String issuer() { return url() + "/realms/ebank"; }
}
