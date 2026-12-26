package com.mounim.agent.bot;

import com.fasterxml.jackson.databind.*;
import com.mounim.agent.mcp.McpToolClient;
import com.mounim.agent.service.ChatService;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class CreditConversationTest {
    private final TelegramAccounts accounts = mock(TelegramAccounts.class);
    private final McpToolClient tools = mock(McpToolClient.class);
    private final Clock clock = mock(Clock.class);
    private final CreditConversation dialogue = new CreditConversation(accounts, tools, clock);
    private Instant now = Instant.parse("2026-04-05T12:00:00Z");

    @BeforeEach void linkedAccounts() {
        when(clock.instant()).thenAnswer(call -> now);
        when(accounts.isLinked(anyLong())).thenReturn(true);
    }
    private String say(long user, String text) { return dialogue.reply(user, text).orElse("(non traite)"); }
    private static JsonNode json(String value) throws Exception { return new ObjectMapper().readTree(value); }

    @Test void submitsOnlyAfterExplicitConfirmation() throws Exception {
        when(tools.call(any(), any())).thenReturn(json("{\"status\":\"AVAILABLE\",\"data\":{\"reference\":\"CR-9\"}}"));
        say(1, "/credit");
        assertThat(say(1, "-5")).contains("invalide");
        say(1, "25 000,50 MAD");
        assertThat(say(1, "0")).contains("invalide");
        assertThat(say(1, "24")).contains("25000.50 MAD", "24 mois", "OUI");
        assertThat(say(1, "peut-etre")).contains("Recapitulatif");
        verifyNoInteractions(tools);
        assertThat(say(1, "oui")).contains("CR-9");
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.captor();
        verify(tools).call(eq("submitCreditRequest"), sent.capture());
        assertThat(sent.getValue()).containsEntry("telegramUserId", 1L).containsEntry("amount", new BigDecimal("25000.50")).containsEntry("durationMonths", 24);
        assertThat(say(1, "oui")).as("une seconde confirmation ne redepose rien").isEqualTo("(non traite)");
        verifyNoMoreInteractions(tools);
    }

    @Test void interruptedConversationsNeverCallTheTool() {
        say(1, "/credit"); say(1, "1000"); say(1, "12");
        assertThat(say(1, "/annuler")).contains("Rien n'a ete enregistre");
        assertThat(say(1, "oui")).isEqualTo("(non traite)");
        say(1, "/credit"); say(1, "1000"); say(1, "12"); say(1, "non");
        say(1, "/credit"); say(1, "1000"); say(1, "12");
        now = now.plus(CreditConversation.LIFETIME).plusSeconds(1);
        assertThat(say(1, "oui")).as("brouillon expire").isEqualTo("(non traite)");
        verifyNoInteractions(tools);
    }

    @Test void isolatesUsersAndRequiresALinkedAccount() {
        say(1, "/credit"); say(1, "1000"); say(1, "12");
        assertThat(say(2, "oui")).isEqualTo("(non traite)");
        when(accounts.isLinked(3)).thenReturn(false);
        assertThat(say(3, "/credit")).contains("/lier");
        assertThat(say(3, "1000")).isEqualTo("(non traite)");
        when(accounts.link(3, "ABC")).thenReturn(true);
        assertThat(say(3, "/lier ABC")).contains("associe");
        assertThat(say(3, "/lier XYZ")).contains("invalide");
        verifyNoInteractions(tools);
    }

    @Test void retriesAfterAnUnknownOutcomeWithTheSameKey() throws Exception {
        when(tools.call(any(), any())).thenThrow(new IllegalStateException("coupure"))
                .thenReturn(json("{\"status\":\"AVAILABLE\",\"data\":{\"reference\":\"CR-9\"}}"));
        say(1, "/credit"); say(1, "1000"); say(1, "12");
        assertThat(say(1, "oui")).contains("reessayer");
        assertThat(say(1, "oui")).contains("CR-9");
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.captor();
        verify(tools, times(2)).call(any(), sent.capture());
        assertThat(sent.getAllValues().get(0).get("idempotencyKey")).isEqualTo(sent.getAllValues().get(1).get("idempotencyKey"));
    }

    @Test void botServesPrivateClientsWithoutOpeningTheStaffAssistant() {
        var chat = mock(ChatService.class);
        var builder = RestClient.builder().baseUrl("http://localhost");
        var server = MockRestServiceServer.bindTo(builder).build();
        var bot = new TelegramBot(chat, "42", builder.build(), dialogue);
        server.expect(requestTo("http://localhost/getUpdates?offset=-1&limit=100&timeout=0"))
                .andRespond(withSuccess("{\"ok\":true,\"result\":[]}", MediaType.APPLICATION_JSON));
        bot.poll(); server.verify(); server.reset();
        server.expect(requestTo("http://localhost/getUpdates?offset=0&limit=100&timeout=0")).andRespond(withSuccess("""
                {"ok":true,"result":[
                  {"update_id":1,"message":{"from":{"id":99},"chat":{"id":-5,"type":"group"},"text":"/credit"}},
                  {"update_id":2,"message":{"from":{"id":99},"chat":{"id":99,"type":"private"},"text":"Affiche les clients"}},
                  {"update_id":3,"message":{"from":{"id":99},"chat":{"id":99,"type":"private"},"text":"/credit"}}]}
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://localhost/sendMessage")).andExpect(jsonPath("$.text").value(CreditConversation.HELP))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://localhost/sendMessage")).andExpect(jsonPath("$.chat_id").value("99"))
                .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.startsWith("Quel montant")))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
        bot.poll(); server.verify();
        verifyNoInteractions(chat);
    }
}
