package com.mounim.agent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mounim.agent.dto.ChatRequest;
import com.mounim.agent.mcp.McpToolClient;
import com.mounim.agent.service.DemoChatService;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class DemoChatServiceTest {
    final McpToolClient tools = mock(McpToolClient.class);
    final DemoChatService chat = new DemoChatService(tools);
    @Test void frenchQuestionUsesCustomerAccountsTool() throws Exception {
        when(tools.call("getCustomerAccounts", Map.of("customerId", 1L)))
                .thenReturn(new ObjectMapper().readTree("{\"status\":\"AVAILABLE\",\"data\":[{\"id\":\"DEMO-CURRENT-1\"}]}"));
        var response = chat.chat(new ChatRequest("Quels sont les comptes du client 1 ?", "fr", null, null));
        assertThat(response.tool()).isEqualTo("getCustomerAccounts");
        assertThat(response.answer()).contains("DEMO-CURRENT-1");
    }
    @Test void englishBalanceUsesExplicitAccount() throws Exception {
        when(tools.call("getAccountBalance", Map.of("accountId", "DEMO-CURRENT-1")))
                .thenReturn(new ObjectMapper().readTree("{\"status\":\"AVAILABLE\",\"data\":{\"balance\":123.45}}"));
        assertThat(chat.chat(new ChatRequest("What is the balance?", "en", null, "DEMO-CURRENT-1")).answer())
                .contains("Fictional", "123.45");
    }
    @Test void missingContextAndMutationsNeverCallTools() {
        assertThat(chat.chat(new ChatRequest("Quel est le solde de ce compte ?", "fr", null, null)).tool()).isNull();
        assertThat(chat.chat(new ChatRequest("Transfer 100 MAD", "en", null, null)).answer()).contains("only reads");
        verifyNoInteractions(tools);
    }
    @Test void unavailableToolNeverInventsBalance() throws Exception {
        when(tools.call(anyString(), anyMap())).thenReturn(new ObjectMapper().readTree("{\"status\":\"UNAVAILABLE\",\"data\":null}"));
        assertThat(chat.chat(new ChatRequest("Solde DEMO-CURRENT-1", "fr", null, null)).answer()).contains("indisponibles");
    }
}
