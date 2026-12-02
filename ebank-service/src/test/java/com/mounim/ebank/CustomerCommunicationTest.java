package com.mounim.ebank;

import com.mounim.ebank.service.CustomerGateway;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.cloud.openfeign.client.config.customer-service.readTimeout=200")
@ActiveProfiles("test")
class CustomerCommunicationTest {
    static volatile int responseStatus = 200;
    static volatile long delay = 0;
    static final ExecutorService executor = Executors.newCachedThreadPool();
    static final HttpServer server = startServer();
    @Autowired CustomerGateway gateway;
    @Autowired CircuitBreakerRegistry registry;

    static HttpServer startServer() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(executor);
            server.createContext("/customers/1", exchange -> {
                try {
                    Thread.sleep(delay);
                    byte[] body = "{\"id\":1,\"name\":\"Alice Demo\",\"email\":\"alice@example.test\"}".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(responseStatus, body.length);
                    try (var out = exchange.getResponseBody()) { out.write(body); }
                } catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
                finally { exchange.close(); }
            });
            server.start(); return server;
        } catch (Exception exception) { throw new IllegalStateException(exception); }
    }
    @DynamicPropertySource static void url(DynamicPropertyRegistry properties) {
        properties.add("app.customer.url", () -> "http://127.0.0.1:" + server.getAddress().getPort());
    }
    @BeforeEach void reset() { responseStatus = 200; delay = 0; registry.circuitBreaker("customerService").reset(); }
    @AfterAll static void close() { server.stop(0); executor.shutdownNow(); }
    @Test void realFeignRetrievesCustomer() {
        assertThat(gateway.resolve(1L).customer().name()).isEqualTo("Alice Demo");
    }
    @Test void unavailableServiceOpensCircuitWithoutInventingCustomer() {
        responseStatus = 503;
        for (int i = 0; i < 4; i++) assertThat(gateway.resolve(1L).status()).isEqualTo("UNAVAILABLE");
        assertThat(registry.circuitBreaker("customerService").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(gateway.resolve(1L).customer()).isNull();
    }
    @Test void notFoundIsNotAnInfrastructureFailure() {
        responseStatus = 404;
        for (int i = 0; i < 5; i++) assertThat(gateway.resolve(1L).status()).isEqualTo("NOT_FOUND");
        assertThat(registry.circuitBreaker("customerService").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
    @Test void slowCustomerServiceTimesOut() {
        delay = 1000;
        long start = System.nanoTime();
        assertThat(gateway.resolve(1L).status()).isEqualTo("UNAVAILABLE");
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(900);
    }
}
