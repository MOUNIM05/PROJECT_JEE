package com.mounim.gateway;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "app.security.enabled=false", "spring.datasource.url=jdbc:h2:mem:gateway_routes"})
class GatewayRoutingTest {
    static final HttpServer backend = startBackend();
    @Autowired TestRestTemplate http;
    static HttpServer startBackend() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                byte[] body = exchange.getRequestURI().getPath().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (var out = exchange.getResponseBody()) { out.write(body); }
            });
            server.start();
            return server;
        } catch (Exception exception) { throw new IllegalStateException(exception); }
    }
    @DynamicPropertySource
    static void urls(DynamicPropertyRegistry properties) {
        for (String service : new String[]{"customer-service", "ebank-service", "ai-agent-service"})
            properties.add("spring.cloud.discovery.client.simple.instances." + service + "[0].uri",
                    () -> "http://127.0.0.1:" + backend.getAddress().getPort());
    }
    @AfterAll static void stopBackend() { backend.stop(0); }
    @Test void routesUsingServiceNames() {
        assertThat(http.getForObject("/customers", String.class)).isEqualTo("/customers");
        assertThat(http.getForObject("/accounts/demo/balance", String.class)).isEqualTo("/accounts/demo/balance");
        assertThat(http.postForObject("/chat", "{}", String.class)).isEqualTo("/chat");
        assertThat(http.getForEntity("/unmapped", String.class).getStatusCode().value()).isEqualTo(404);
    }
    @Test void servesBankingPlatformAndItsAssets() {
        var page = http.getForEntity("/", String.class);
        assertThat(page.getStatusCode().value()).isEqualTo(200);
        assertThat(page.getBody()).contains("Ebank", "id=\"view\"", "/assets/app.js", "/assets/styles.css");
        assertThat(http.getForEntity("/assets/app.js", String.class).getStatusCode().value()).isEqualTo(200);
        assertThat(http.getForEntity("/assets/styles.css", String.class).getStatusCode().value()).isEqualTo(200);
        assertThat(http.getForEntity("/assets/favicon.svg", String.class).getStatusCode().value()).isEqualTo(200);
    }
}
