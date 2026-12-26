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
    private final CreditConversation credits;
    // Un offset negatif selectionne seulement la fin de la file initiale.
    private long offset = -1;
    private boolean initialized;

    @Autowired
    public TelegramBot(ChatService chat, CreditConversation credits, @Value("${app.telegram.token}") String token,
                       @Value("${app.telegram.chat-id}") String chatId, @Value("${app.telegram.api-url}") String apiUrl) {
        // chat-id facultatif : sans lui, l'assistant de gestion reste ferme et seul le parcours client repond.
        if (token.isBlank()) throw new IllegalStateException("Telegram actif : token requis.");
        this.chat = chat; this.chatId = chatId; this.credits = credits;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000); factory.setReadTimeout(5000);
        this.api = RestClient.builder().baseUrl(apiUrl + "/bot" + token).requestFactory(factory).build();
    }
    TelegramBot(ChatService chat, String chatId, RestClient api) {
        this(chat, chatId, api, null);
    }
    TelegramBot(ChatService chat, String chatId, RestClient api, CreditConversation credits) {
        this.chat = chat; this.chatId = chatId; this.api = api; this.credits = credits;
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
                if (!initialized || !message.hasNonNull("text")) continue;
                String sender = message.path("chat").path("id").asText();
                if (replyToClient(sender, message) || !chatId.equals(sender)) continue;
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
    /** Parcours client, en conversation privee uniquement : l'expediteur y est identifie par Telegram. */
    private boolean replyToClient(String chatId, JsonNode message) {
        String text = message.path("text").asText();
        long user = message.path("from").path("id").asLong();
        if (credits == null || user <= 0 || !"private".equals(message.path("chat").path("type").asText())
                || text.isBlank() || text.length() > 2000) return false;
        var answer = credits.reply(user, text);
        // Le chat de gestion garde l'assistant pour les autres messages ; un client recoit l'aide.
        if (answer.isEmpty() && this.chatId.equals(chatId)) return false;
        api.post().uri("/sendMessage").body(Map.of("chat_id", chatId, "text", answer.orElse(CreditConversation.HELP))).retrieve().toBodilessEntity();
        return true;
    }
    static String truncate(String text, int max) { return text.length() <= max ? text : text.substring(0, max - 12) + " [tronque]"; }
}
