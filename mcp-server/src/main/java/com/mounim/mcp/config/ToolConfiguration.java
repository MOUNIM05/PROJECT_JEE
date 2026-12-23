package com.mounim.mcp.config;
import com.mounim.mcp.tool.BankingTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.*;

@Configuration
public class ToolConfiguration {
    @Bean ToolCallbackProvider bankingToolCallbacks(BankingTools tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }
}
