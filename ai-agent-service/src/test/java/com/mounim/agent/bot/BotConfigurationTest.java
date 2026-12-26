package com.mounim.agent.bot;
import com.mounim.agent.service.ChatService;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class BotConfigurationTest {
    @Test void enabledBotsRequireTheirConfiguration() {
        var chat = mock(ChatService.class);
        assertThatThrownBy(() -> new TelegramBot(chat, null, "", "", "http://localhost")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new DiscordBot(chat, "", "")).isInstanceOf(IllegalStateException.class);
    }
    @Test void respectsMessageSizeLimit() {
        assertThat(TelegramBot.truncate("a".repeat(5000), 1900)).hasSizeLessThanOrEqualTo(1900);
        assertThat(TelegramBot.truncate("Bonjour", 1900)).isEqualTo("Bonjour");
    }
}
