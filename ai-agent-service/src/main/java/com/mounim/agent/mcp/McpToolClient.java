package com.mounim.agent.mcp;

import com.fasterxml.jackson.databind.*;
import io.modelcontextprotocol.client.*;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.annotation.PreDestroy;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import com.mounim.security.KeyFiles;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class McpToolClient {
    /** Seuls ces outils sont proposes au modele de langage : l'ecriture passe par la confirmation du dialogue Telegram. */
    private static final Set<String> READ_TOOLS = Set.of("getAllCustomers", "getCustomerById", "getCustomerAccounts", "getAccountBalance", "getAccountOperations");
    private final String serverUrl;
    private final ObjectMapper mapper;
    private McpSyncClient client;
    private final String internalToken;
    @Autowired
    public McpToolClient(@Value("${app.mcp.url}") String serverUrl, ObjectMapper mapper,
                         @Value("${app.security.enabled:true}") boolean secured, @Value("${app.keys-dir:.local/keys}") String directory) {
        this.serverUrl = serverUrl; this.mapper = mapper;
        this.internalToken = secured ? KeyFiles.internalToken(directory) : null;
    }
    // Connexion au premier appel : l'agent peut demarrer avant le serveur MCP.
    private synchronized McpSyncClient connectedClient() {
        if (client == null) {
            var builder = HttpClientStreamableHttpTransport.builder(serverUrl).endpoint("/mcp");
            if (internalToken != null) builder.customizeRequest(request -> request.header("X-Internal-Token", internalToken));
            var transport = builder.build();
            var candidate = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(8)).build();
            try { candidate.initialize(); client = candidate; }
            catch (RuntimeException exception) { candidate.close(); throw exception; }
        }
        return client;
    }
    public JsonNode call(String tool, Map<String, Object> arguments) {
        try {
            var result = connectedClient().callTool(new McpSchema.CallToolRequest(tool, arguments));
            if (Boolean.TRUE.equals(result.isError())) throw new IllegalStateException("Echec de l'outil MCP");
            String json = result.content().stream().filter(McpSchema.TextContent.class::isInstance)
                    .map(McpSchema.TextContent.class::cast).map(McpSchema.TextContent::text).collect(Collectors.joining("\n"));
            return mapper.readTree(json);
        } catch (Exception exception) {
            close();
            throw new IllegalStateException("Le serveur MCP est indisponible ; aucune donnee n'a ete inventee.");
        }
    }
    public ToolCallback[] callbacks() {
        try {
            return SyncMcpToolCallbackProvider.builder().mcpClients(connectedClient())
                    .toolFilter((connection, tool) -> READ_TOOLS.contains(tool.name())).build().getToolCallbacks();
        } catch (RuntimeException exception) {
            close();
            throw new IllegalStateException("Outils MCP indisponibles ; nouvelle connexion au prochain appel.");
        }
    }
    @PreDestroy
    public synchronized void close() {
        if (client != null) {
            try { client.close(); } finally { client = null; }
        }
    }
}
