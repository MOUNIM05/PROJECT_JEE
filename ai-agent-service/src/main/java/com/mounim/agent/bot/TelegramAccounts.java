package com.mounim.agent.bot;

import com.fasterxml.jackson.databind.JsonNode;
import com.mounim.security.KeyFiles;
import java.util.Map;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Acces aux associations Telegram conservees par la Gateway. */
@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
class TelegramAccounts {
    private final RestClient gateway;

    @Autowired
    TelegramAccounts(@Value("${app.gateway.url}") String url, @Value("${app.keys-dir}") String keys) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000); factory.setReadTimeout(5000);
        gateway = RestClient.builder().baseUrl(url).requestFactory(factory)
                .defaultHeader("X-Internal-Token", KeyFiles.internalToken(keys)).build();
    }
    boolean isLinked(long telegramUserId) {
        return linked(gateway.get().uri("/internal/telegram/link/{id}", telegramUserId).retrieve().body(JsonNode.class));
    }
    boolean link(long telegramUserId, String code) {
        return linked(gateway.post().uri("/internal/telegram/link").body(Map.of("telegramUserId", telegramUserId, "code", code))
                .retrieve().body(JsonNode.class));
    }
    private static boolean linked(JsonNode body) { return body != null && body.path("linked").asBoolean(); }
}
