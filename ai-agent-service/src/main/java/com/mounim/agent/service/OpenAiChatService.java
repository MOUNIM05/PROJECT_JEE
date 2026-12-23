package com.mounim.agent.service;
import com.mounim.agent.dto.*;
import com.mounim.agent.mcp.McpToolClient;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "app.ai.mode", havingValue = "openai")
public class OpenAiChatService implements ChatService {
    private final ChatClient chat;
    private final McpToolClient tools;
    public OpenAiChatService(ChatClient chat, McpToolClient tools) { this.chat = chat; this.tools = tools; }
    @Override
    public ChatResponse chat(ChatRequest request) {
        String context = "\nContexte explicite : customerId=" + request.customerId() + ", accountId=" + request.accountId()
                + ", langue=" + request.language();
        String response = chat.prompt().user(request.message() + context).toolCallbacks(tools.callbacks()).call().content();
        if (response == null || response.isBlank()) throw new IllegalStateException("Reponse du modele indisponible.");
        return new ChatResponse(response, "openai", "MCP", false);
    }
}
