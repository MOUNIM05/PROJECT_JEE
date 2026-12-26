package com.mounim.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mounim.mcp.client.*;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.time.Duration;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.ai.mcp.client.enabled=false", "app.security.enabled=false"})
class McpProtocolTest {
    @LocalServerPort int port;
    @Autowired ObjectMapper mapper;
    @MockitoBean CustomerReadClient customers;
    @MockitoBean BankReadClient bank;
    @MockitoBean TelegramIdentityClient identities;
    @MockitoBean CreditClient credits;

    @Test void realMcpClientListsAndCallsReadonlyTools() throws Exception {
        when(customers.findAll()).thenReturn(mapper.readTree("[{\"id\":1,\"name\":\"Alice Demo\"}]"));
        when(customers.findById(1L)).thenReturn(mapper.readTree("{\"id\":1}"));
        when(bank.accounts(1L)).thenReturn(mapper.readTree("[{\"id\":\"DEMO-CURRENT-1\"}]"));
        when(bank.balance("DEMO-CURRENT-1")).thenReturn(mapper.readTree("{\"balance\":1000.00,\"simulated\":true}"));
        when(bank.operations("DEMO-CURRENT-1", 0, 20)).thenReturn(mapper.readTree("[]"));
        var transport = HttpClientStreamableHttpTransport.builder("http://127.0.0.1:" + port).endpoint("/mcp").build();
        try (var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build()) {
            client.initialize();
            assertThat(client.listTools().tools()).extracting(McpSchema.Tool::name).containsExactlyInAnyOrder(
                    "getAllCustomers", "getCustomerById", "getCustomerAccounts", "getAccountBalance", "getAccountOperations", "submitCreditRequest");
            for (var entry : Map.<String, Map<String, Object>>of(
                    "getAllCustomers", Map.of(), "getCustomerById", Map.of("customerId", 1),
                    "getCustomerAccounts", Map.of("customerId", 1),
                    "getAccountBalance", Map.of("accountId", "DEMO-CURRENT-1"),
                    "getAccountOperations", Map.of("accountId", "DEMO-CURRENT-1")).entrySet()) {
                var result = client.callTool(new McpSchema.CallToolRequest(entry.getKey(), entry.getValue()));
                assertThat(result.isError()).isNotEqualTo(true);
                assertThat(result.content().toString()).contains("AVAILABLE");
            }
            when(identities.token(new TelegramIdentityClient.Identity(77L))).thenReturn(new TelegramIdentityClient.Token("jeton"));
            when(credits.submit("Bearer jeton", "cle-de-demande-1", new CreditClient.Deposit(new java.math.BigDecimal("1500.5"), 24)))
                    .thenReturn(mapper.readTree("{\"reference\":\"CR-42\"}"));
            var deposit = client.callTool(new McpSchema.CallToolRequest("submitCreditRequest", Map.of("telegramUserId", 77,
                    "amount", 1500.5, "durationMonths", 24, "idempotencyKey", "cle-de-demande-1")));
            assertThat(deposit.content().toString()).contains("AVAILABLE", "CR-42");
            var invalid = client.callTool(new McpSchema.CallToolRequest("getCustomerById", Map.of("customerId", -1)));
            assertThat(invalid.content().toString()).contains("INVALID_ARGUMENT");
        }
        verify(bank).balance("DEMO-CURRENT-1");
    }
}
