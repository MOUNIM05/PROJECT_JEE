package com.mounim.agent.bot;

import com.fasterxml.jackson.databind.JsonNode;
import com.mounim.agent.dto.ChatRequest;
import com.mounim.agent.service.ChatService;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
public class TelegramBot {
    private static final Logger log = LoggerFactory.getLogger(TelegramBot.class);
    private final RestClient api;
    private final ChatService chat;
    private final String chatId;
    // Un offset negatif selectionne seulement la fin de la file initiale.
    private long offset = -1;
    private boolean initialized;

    @Autowired
    public TelegramBot(ChatService chat, @Value("${app.telegram.token}") String token,
                       @Value("${app.telegram.chat-id}") String chatId) {
        if (token.isBlank() || chatId.isBlank()) throw new IllegalStateException("Telegram actif : token et chat-id requis.");
        this.chat = chat; this.chatId = chatId;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000); factory.setReadTimeout(5000);
        this.api = RestClient.builder().baseUrl("https://api.telegram.org/bot" + token).requestFactory(factory).build();
    }
    TelegramBot(ChatService chat, String chatId, RestClient api) {
        this.chat = chat; this.chatId = chatId; this.api = api;
    }
    @Scheduled(fixedDelayString = "${app.telegram.poll-interval:3000}", initialDelay = 5000)
    public void poll() {
        try {
            JsonNode updates = api.get().uri("/getUpdates?offset={offset}&limit=100&timeout=0", offset).retrieve().body(JsonNode.class);
            if (updates == null || !updates.path("ok").asBoolean()) return;
            for (JsonNode update : updates.path("result")) {
                offset = update.path("update_id").asLong() + 1;
                JsonNode message = update.path("message");
                // Ignorer le stock de messages deja present au demarrage.
                if (!initialized || !chatId.equals(message.path("chat").path("id").asText()) || !message.hasNonNull("text")) continue;
                String question = message.path("text").asText();
                if (question.isBlank() || question.length() > 2000) continue;
                if (question.equals("/start")) question = "Aide";
                String answer;
                try { answer = chat.chat(new ChatRequest(question, null, null, null)).answer(); }
                catch (RuntimeException exception) { answer = "Assistant indisponible. Aucune donnee inventee."; }
                api.post().uri("/sendMessage").body(Map.of("chat_id", chatId, "text", truncate(answer, 4000))).retrieve().toBodilessEntity();
            }
            if (!initialized && offset < 0) offset = 0;
            initialized = true;
        } catch (RuntimeException exception) {
            // Les exceptions HTTP Telegram peuvent contenir le token dans l'URL : ne pas les journaliser.
            log.warn("Telegram temporairement indisponible ; nouvelle tentative au prochain passage.");
        }
    }
    static String truncate(String text, int max) { return text.length() <= max ? text : text.substring(0, max - 12) + " [tronque]"; }
}
