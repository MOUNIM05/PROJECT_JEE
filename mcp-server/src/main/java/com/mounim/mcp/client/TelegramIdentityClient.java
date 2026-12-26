package com.mounim.mcp.client;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

/** La Gateway verifie l'association Telegram et delivre un jeton de 30 secondes limite au canal TELEGRAM. */
@FeignClient(name = "gateway-service", url = "${GATEWAY_URL:http://localhost:8888}")
public interface TelegramIdentityClient {
    record Identity(Long telegramUserId) { }
    record Token(String token) { }
    @PostMapping("/internal/telegram/token") Token token(@RequestBody Identity identity);
}
