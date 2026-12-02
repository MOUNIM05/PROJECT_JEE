package com.mounim.mcp.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.mounim.mcp.client.*;
import feign.FeignException;
import org.springframework.ai.tool.annotation.*;
import org.springframework.stereotype.Component;
import java.util.function.Supplier;

@Component
public class BankingTools {
    private final CustomerReadClient customers;
    private final BankReadClient bank;
    public BankingTools(CustomerReadClient customers, BankReadClient bank) { this.customers = customers; this.bank = bank; }

    @Tool(description = "Lecture seule : liste les clients fictifs disponibles. Ne jamais inventer de client.")
    public ToolResult getAllCustomers() { return read(customers::findAll); }

    @Tool(description = "Lecture seule : consulte un client fictif par son identifiant numerique.")
    public ToolResult getCustomerById(@ToolParam(description = "Identifiant positif du client") Long customerId) {
        return read(() -> { validateCustomerId(customerId); return customers.findById(customerId); });
    }

    @Tool(description = "Lecture seule : liste les comptes bancaires fictifs appartenant au client indique.")
    public ToolResult getCustomerAccounts(@ToolParam(description = "Identifiant positif du client") Long customerId) {
        return read(() -> {
            validateCustomerId(customerId);
            customers.findById(customerId);
            return bank.accounts(customerId);
        });
    }

    @Tool(description = "Lecture seule : consulte le solde simule en MAD d'un compte existant. Ne jamais deviner l'identifiant.")
    public ToolResult getAccountBalance(@ToolParam(description = "Identifiant exact du compte (UUID ou DEMO-CURRENT-1)") String accountId) {
        return read(() -> { validateAccountId(accountId); return bank.balance(accountId); });
    }

    @Tool(description = "Lecture seule : retourne au maximum les 20 dernieres operations simulees du compte, les plus recentes en premier.")
    public ToolResult getAccountOperations(@ToolParam(description = "Identifiant exact du compte") String accountId) {
        return read(() -> { validateAccountId(accountId); return bank.operations(accountId, 0, 20); });
    }

    private ToolResult read(Supplier<JsonNode> query) {
        try { return new ToolResult("AVAILABLE", query.get(), "Donnees fictives obtenues du microservice.", true); }
        catch (FeignException.NotFound exception) { return new ToolResult("NOT_FOUND", null, "Ressource inexistante.", true); }
        catch (FeignException exception) { return new ToolResult("UNAVAILABLE", null, "Microservice indisponible ; aucune donnee devinee.", true); }
        catch (IllegalArgumentException exception) { return new ToolResult("INVALID_ARGUMENT", null, exception.getMessage(), true); }
    }
    private void validateCustomerId(Long id) { if (id == null || id <= 0) throw new IllegalArgumentException("Identifiant client positif requis."); }
    private void validateAccountId(String id) {
        if (id == null || !id.matches("[A-Za-z0-9-]{1,36}")) throw new IllegalArgumentException("Identifiant de compte invalide.");
    }
}
