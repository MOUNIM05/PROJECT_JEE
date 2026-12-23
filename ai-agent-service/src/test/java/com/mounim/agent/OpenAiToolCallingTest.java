package com.mounim.agent;

import com.mounim.agent.dto.ChatRequest;
import com.mounim.agent.mcp.McpToolClient;
import com.mounim.agent.service.OpenAiChatService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.*;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.function.FunctionToolCallback;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class OpenAiToolCallingTest {
    public record BalanceQuery(String accountId) { }

    @Test void springAiExecutesToolThenReturnsModelAnswerWithoutExternalApi() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var api = OpenAiApi.builder().apiKey("local-test-placeholder").restClientBuilder(builder).build();
        var model = OpenAiChatModel.builder().openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder().model("local-test-model").build()).build();
        var calledAccount = new AtomicReference<String>();
        var callback = FunctionToolCallback.builder("getAccountBalance", (BalanceQuery query) -> {
            calledAccount.set(query.accountId());
            return "{\"status\":\"AVAILABLE\",\"data\":{\"balance\":123.45}}";
        }).description("Read fictional balance").inputType(BalanceQuery.class).build();
        var mcp = mock(McpToolClient.class);
        when(mcp.callbacks()).thenReturn(new ToolCallback[]{callback});
        server.expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andExpect(jsonPath("$.tools[0].function.name").value("getAccountBalance"))
                .andRespond(withSuccess("""
                        {"id":"test-1","object":"chat.completion","created":1,"model":"local-test-model",
                         "choices":[{"index":0,"message":{"role":"assistant","content":null,"tool_calls":[
                         {"id":"call-1","type":"function","function":{"name":"getAccountBalance","arguments":"{\\\"accountId\\\":\\\"DEMO-CURRENT-1\\\"}"}}]},"finish_reason":"tool_calls"}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andExpect(jsonPath("$.messages[?(@.role == 'tool')]").isNotEmpty())
                .andRespond(withSuccess("""
                        {"id":"test-2","object":"chat.completion","created":1,"model":"local-test-model",
                         "choices":[{"index":0,"message":{"role":"assistant","content":"Fictional balance: 123.45 MAD."},"finish_reason":"stop"}]}
                        """, MediaType.APPLICATION_JSON));
        var service = new OpenAiChatService(ChatClient.builder(model).build(), mcp);
        assertThat(service.chat(new ChatRequest("Balance?", "en", null, "DEMO-CURRENT-1")).answer()).contains("123.45");
        assertThat(calledAccount.get()).isEqualTo("DEMO-CURRENT-1");
        server.verify();
    }
}
