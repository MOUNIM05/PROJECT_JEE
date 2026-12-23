package com.mounim.agent.service;

import com.mounim.agent.dto.*;
import com.mounim.agent.mcp.McpToolClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

@Service
@ConditionalOnExpression("'${app.ai.mode:local}' == 'local' or '${app.ai.mode:local}' == 'demo'")
public class DemoChatService implements ChatService {
    private final McpToolClient tools;
    private final String mode;
    public DemoChatService(McpToolClient tools) { this(tools, "demo"); }
    @Autowired
    public DemoChatService(McpToolClient tools, @Value("${app.ai.mode:local}") String mode) { this.tools = tools; this.mode = mode; }

    @Override
    public ChatResponse chat(ChatRequest request) {
        String text = Normalizer.normalize(request.message(), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        boolean english = "en".equalsIgnoreCase(request.language()) || (request.language() == null
                && Pattern.compile("\\b(show|what|which|customer|customers|accounts|history)\\b").matcher(text).find());
        String accountId = request.accountId();
        if (accountId == null) {
            var matcher = Pattern.compile("(?i)\\b(DEMO-(?:CURRENT|SAVING)-\\d+|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\\b").matcher(request.message());
            if (matcher.find()) accountId = matcher.group(1).toUpperCase(Locale.ROOT);
            // Les UUID generes sont en minuscules ; les identifiants DEMO sont en majuscules.
            if (accountId != null && !accountId.startsWith("DEMO-")) accountId = accountId.toLowerCase(Locale.ROOT);
        }
        Long customerId = request.customerId();
        var matcher = Pattern.compile("(?:client|customer)\\s*(?:id|#)?\\s*(\\d+)").matcher(text);
        if (customerId == null && matcher.find()) {
            try { customerId = Long.valueOf(matcher.group(1)); }
            catch (NumberFormatException exception) { return answer(english ? "Invalid customer ID." : "Identifiant client invalide.", null); }
        }
        if (Pattern.compile("\\b(credit|debite|debit|virement|transfer|supprime|delete|cree|create)\\b").matcher(text).find())
            return answer(english ? "This chatbot only reads recorded data." : "Cet assistant consulte uniquement les donnees enregistrees.", null);

        String tool;
        Map<String, Object> arguments;
        if (text.contains("operation") || text.contains("historique") || text.contains("history")) {
            if (accountId == null) return missingAccount(english);
            tool = "getAccountOperations"; arguments = Map.of("accountId", accountId);
        } else if (text.contains("solde") || text.contains("balance")) {
            if (accountId == null) return missingAccount(english);
            tool = "getAccountBalance"; arguments = Map.of("accountId", accountId);
        } else if (text.contains("compte") || text.contains("account")) {
            if (customerId == null) return answer(english ? "Please provide a customer ID." : "Precisez l'identifiant du client.", null);
            tool = "getCustomerAccounts"; arguments = Map.of("customerId", customerId);
        } else if (text.contains("client") || text.contains("customer")) {
            tool = customerId == null ? "getAllCustomers" : "getCustomerById";
            arguments = customerId == null ? Map.of() : Map.of("customerId", customerId);
        } else {
            return answer(english ? "Ask for customers, customer accounts, an account balance or operations. Include the required ID."
                    : "Demandez les clients, les comptes d'un client, le solde ou les operations d'un compte en precisant son identifiant.", null);
        }
        var result = tools.call(tool, arguments);
        if (!"AVAILABLE".equals(result.path("status").asText()))
            return answer(english ? "Data unavailable or resource not found. No values were invented."
                    : "Donnees indisponibles ou ressource inexistante. Aucune valeur n'a ete inventee.", tool);
        return answer(("demo".equals(mode) ? (english ? "Fictional demonstration data:\n" : "Donnees fictives de demonstration :\n") : (english ? "Recorded data:\n" : "Donnees enregistrees :\n"))
                + result.path("data").toPrettyString(), tool);
    }
    private ChatResponse missingAccount(boolean english) {
        return answer(english ? "Please provide the exact account ID." : "Precisez l'identifiant exact du compte.", null);
    }
    private ChatResponse answer(String text, String tool) { return new ChatResponse(text, mode, tool, "demo".equals(mode)); }
}
