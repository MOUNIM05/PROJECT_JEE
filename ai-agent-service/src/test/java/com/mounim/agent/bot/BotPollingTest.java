package com.mounim.agent.bot;

import com.mounim.agent.dto.*;
import com.mounim.agent.service.ChatService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class BotPollingTest {
    @Test void telegramRepliesUsingSharedChatAndFiltersOtherChats() {
        var chat = mock(ChatService.class);
        when(chat.chat(any())).thenReturn(new ChatResponse("Clients fictifs", "demo", "getAllCustomers", true));
        var builder = RestClient.builder().baseUrl("http://localhost");
        var server = MockRestServiceServer.bindTo(builder).build();
        var bot = new TelegramBot(chat, "42", builder.build());
        server.expect(requestTo("http://localhost/getUpdates?offset=-1&limit=100&timeout=0"))
                .andRespond(withSuccess("{\"ok\":true,\"result\":[]}", MediaType.APPLICATION_JSON));
        bot.poll();
        server.verify(); server.reset();
        server.expect(requestTo("http://localhost/getUpdates?offset=0&limit=100&timeout=0"))
                .andRespond(withSuccess("""
                        {"ok":true,"result":[
                          {"update_id":1,"message":{"chat":{"id":99},"text":"Ignore"}},
                          {"update_id":2,"message":{"chat":{"id":42},"text":"Affiche les clients"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://localhost/sendMessage"))
                .andExpect(content().json("{\"chat_id\":\"42\",\"text\":\"Clients fictifs\"}"))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
        bot.poll(); server.verify();
        verify(chat).chat(new ChatRequest("Affiche les clients", null, null, null));
        verifyNoMoreInteractions(chat);
    }

    @Test void telegramSkipsInitialBacklogAfterFailedPollAndResumesFromNextUpdate() {
        var chat = mock(ChatService.class);
        when(chat.chat(any())).thenReturn(new ChatResponse("Clients fictifs", "demo", "getAllCustomers", true));
        var builder = RestClient.builder().baseUrl("http://localhost");
        var server = MockRestServiceServer.bindTo(builder).build();
        var bot = new TelegramBot(chat, "42", builder.build());
        server.expect(requestTo("http://localhost/getUpdates?offset=-1&limit=100&timeout=0"))
                .andRespond(withServiceUnavailable());
        bot.poll();
        server.verify(); server.reset();
        server.expect(requestTo("http://localhost/getUpdates?offset=-1&limit=100&timeout=0"))
                .andRespond(withSuccess("""
                        {"ok":true,"result":[
                          {"update_id":200,"message":{"chat":{"id":42},"text":"Ancien message"}}]}
                        """, MediaType.APPLICATION_JSON));
        bot.poll();
        server.verify(); server.reset();
        verifyNoInteractions(chat);

        server.expect(requestTo("http://localhost/getUpdates?offset=201&limit=100&timeout=0"))
                .andRespond(withSuccess("""
                        {"ok":true,"result":[
                          {"update_id":201,"message":{"chat":{"id":42},"text":"Affiche les clients"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://localhost/sendMessage"))
                .andExpect(content().json("{\"chat_id\":\"42\",\"text\":\"Clients fictifs\"}"))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
        bot.poll();
        server.verify(); server.reset();
        verify(chat).chat(new ChatRequest("Affiche les clients", null, null, null));

        server.expect(requestTo("http://localhost/getUpdates?offset=202&limit=100&timeout=0"))
                .andRespond(withSuccess("{\"ok\":true,\"result\":[]}", MediaType.APPLICATION_JSON));
        bot.poll();
        server.verify();
        verifyNoMoreInteractions(chat);
    }

    @Test void discordOnlyRepliesToCommandsAndDisablesMentions() {
        var chat = mock(ChatService.class);
        when(chat.chat(any())).thenReturn(new ChatResponse("Fictional customers", "demo", "getAllCustomers", true));
        var builder = RestClient.builder().baseUrl("http://localhost");
        var server = MockRestServiceServer.bindTo(builder).build();
        var bot = new DiscordBot(chat, "42", builder.build());
        server.expect(requestTo("http://localhost/channels/42/messages?limit=1"))
                .andRespond(withSuccess("[{\"id\":\"10\"}]", MediaType.APPLICATION_JSON));
        bot.poll(); server.verify(); server.reset();
        server.expect(requestTo("http://localhost/channels/42/messages?limit=100&after=10"))
                .andRespond(withSuccess("""
                        [{"id":"13","content":"!bank List customers","author":{"bot":false}},
                         {"id":"12","content":"!bank Ignore","author":{"bot":true}},
                         {"id":"11","content":"Bonjour","author":{"bot":false}}]
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://localhost/channels/42/messages"))
                .andExpect(content().json("{\"content\":\"Fictional customers\",\"allowed_mentions\":{\"parse\":[]}}"))
                .andRespond(withSuccess("{\"id\":\"14\"}", MediaType.APPLICATION_JSON));
        bot.poll(); server.verify();
        verify(chat).chat(new ChatRequest("List customers", null, null, null));
        verifyNoMoreInteractions(chat);
    }
}
