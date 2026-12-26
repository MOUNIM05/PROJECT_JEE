package com.mounim.mcp.tool;

import com.mounim.mcp.client.*;
import feign.FeignException;
import java.math.BigDecimal;
import org.springframework.ai.tool.annotation.*;
import org.springframework.stereotype.Component;

/** Seul outil d'ecriture du serveur MCP. Le client n'est jamais choisi par l'appelant : il decoule de l'association verifiee. */
@Component
public class CreditTools {
    private final TelegramIdentityClient identities;
    private final CreditClient credits;
    public CreditTools(TelegramIdentityClient identities, CreditClient credits) { this.identities = identities; this.credits = credits; }

    @Tool(description = "Ecriture : depose une demande de credit pour le client associe au compte Telegram. A appeler uniquement apres sa confirmation explicite.")
    public ToolResult submitCreditRequest(
            @ToolParam(description = "Identifiant numerique du compte Telegram") Long telegramUserId,
            @ToolParam(description = "Montant en MAD, positif, deux decimales maximum") BigDecimal amount,
            @ToolParam(description = "Duree en mois, entier positif") Integer durationMonths,
            @ToolParam(description = "Cle unique de la demande, identique en cas de nouvel essai") String idempotencyKey) {
        if (telegramUserId == null || telegramUserId <= 0 || amount == null || amount.signum() <= 0
                || durationMonths == null || durationMonths <= 0 || idempotencyKey == null || idempotencyKey.isBlank())
            return result("INVALID_ARGUMENT", "Compte Telegram, montant, duree et cle requis.");
        String token;
        try { token = identities.token(new TelegramIdentityClient.Identity(telegramUserId)).token(); }
        catch (FeignException.NotFound absent) { return result("NOT_LINKED", "Compte Telegram non associe a un client EBank."); }
        catch (RuntimeException failure) { return result("UNAVAILABLE", "Verification d'identite indisponible."); }
        try {
            return new ToolResult("AVAILABLE", credits.submit("Bearer " + token, idempotencyKey,
                    new CreditClient.Deposit(amount, durationMonths)), "Demande enregistree par Credit-Service.", false);
        } catch (FeignException.FeignClientException refused) {
            return result("REFUSED", "Demande refusee par Credit-Service (HTTP " + refused.status() + ").");
        } catch (RuntimeException failure) { return result("UNAVAILABLE", "Credit-Service indisponible."); }
    }
    private static ToolResult result(String status, String message) { return new ToolResult(status, null, message, false); }
}
