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
import java.math.BigInteger;
import java.util.*;

@Component
@ConditionalOnProperty(name = "app.discord.enabled", havingValue = "true")
public class DiscordBot {
    private static final Logger log = LoggerFactory.getLogger(DiscordBot.class);
    private final RestClient api;
    private final ChatService chat;
    private final String channelId;
    private String lastId;

    @Autowired
    public DiscordBot(ChatService chat, @Value("${app.discord.token}") String token,
                      @Value("${app.discord.channel-id}") String channelId) {
        if (token.isBlank() || !channelId.matches("\\d+")) throw new IllegalStateException("Discord actif : token et channel-id numerique requis.");
        this.chat = chat; this.channelId = channelId;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000); factory.setReadTimeout(5000);
        this.api = RestClient.builder().baseUrl("https://discord.com/api/v10")
                .defaultHeader("Authorization", "Bot " + token)
                .defaultHeader("User-Agent", "JeeEbankDemo (local, 1.0)").requestFactory(factory).build();
    }
    DiscordBot(ChatService chat, String channelId, RestClient api) {
        this.chat = chat; this.channelId = channelId; this.api = api;
    }
    @Scheduled(fixedDelayString = "${app.discord.poll-interval:5000}", initialDelay = 5000)
    public void poll() {
        try {
            String path = "/channels/" + channelId + "/messages";
            if (lastId == null) {
                JsonNode latest = api.get().uri(path + "?limit=1").retrieve().body(JsonNode.class);
                lastId = latest != null && !latest.isEmpty() ? latest.get(0).path("id").asText() : "0";
                return;
            }
            JsonNode result = api.get().uri(path + "?limit=100&after={id}", lastId).retrieve().body(JsonNode.class);
            if (result == null || !result.isArray()) return;
            List<JsonNode> messages = new ArrayList<>(); result.forEach(messages::add);
            messages.sort(Comparator.comparing(message -> new BigInteger(message.path("id").asText())));
            for (JsonNode message : messages) {
                lastId = message.path("id").asText();
                String content = message.path("content").asText();
                if (message.path("author").path("bot").asBoolean() || !content.startsWith("!bank ")) continue;
                if (content.substring(6).isBlank() || content.length() > 2006) continue;
                String answer;
                try { answer = chat.chat(new ChatRequest(content.substring(6), null, null, null)).answer(); }
                catch (RuntimeException exception) { answer = "Assistant indisponible. Aucune donnee inventee."; }
                api.post().uri(path).body(Map.of("content", TelegramBot.truncate(answer, 1900),
                        "allowed_mentions", Map.of("parse", List.of()))).retrieve().toBodilessEntity();
            }
        } catch (RuntimeException exception) {
            log.warn("Discord temporairement indisponible ; nouvelle tentative au prochain passage.");
        }
    }
}
