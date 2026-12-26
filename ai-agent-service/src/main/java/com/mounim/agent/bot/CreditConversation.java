package com.mounim.agent.bot;

import com.fasterxml.jackson.databind.JsonNode;
import com.mounim.agent.mcp.McpToolClient;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Dialogue de depot de credit, separe par compte Telegram. Le brouillon reste en memoire : une conversation
 * abandonnee, annulee, expiree ou perdue au redemarrage n'a jamais appele l'outil MCP, donc ne cree aucune demande.
 */
@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
class CreditConversation {
    static final Duration LIFETIME = Duration.ofMinutes(15);
    static final String HELP = """
            Commandes EBank :
            /lier CODE - associer votre compte avec le code affiche dans votre espace client
            /credit - deposer une demande de credit
            /annuler - abandonner la demande en cours""";
    private static final int MAX_MONTHS = 360;
    /** La cle accompagne le brouillon : confirmer de nouveau apres une panne ne cree pas de doublon. */
    private record Draft(String key, BigDecimal amount, Integer months, Instant expiresAt) { }

    private final TelegramAccounts accounts;
    private final McpToolClient tools;
    private final Clock clock;
    private final Map<Long, Draft> drafts = new ConcurrentHashMap<>();

    @Autowired CreditConversation(TelegramAccounts accounts, McpToolClient tools) { this(accounts, tools, Clock.systemUTC()); }
    CreditConversation(TelegramAccounts accounts, McpToolClient tools, Clock clock) {
        this.accounts = accounts; this.tools = tools; this.clock = clock;
    }

    /** Reponse au message, ou vide si le message ne concerne pas ce dialogue. */
    Optional<String> reply(long user, String message) {
        String text = message.strip();
        String[] words = text.split("\\s+", 2);
        drafts.values().removeIf(draft -> draft.expiresAt().isBefore(clock.instant()));
        try {
            return switch (words[0].toLowerCase(Locale.ROOT)) {
                case "/lier" -> Optional.of(link(user, words));
                case "/start" -> Optional.of(words.length == 2 ? link(user, words) : HELP);
                case "/credit" -> Optional.of(start(user));
                case "/annuler" -> Optional.of(cancel(user));
                default -> Optional.ofNullable(drafts.get(user)).map(draft -> advance(user, draft, text));
            };
        } catch (RuntimeException unavailable) {
            return Optional.of("Service EBank momentanement indisponible. Reessayez dans un instant.");
        }
    }

    private String link(long user, String[] words) {
        if (words.length < 2) return "Indiquez le code affiche dans votre espace client : /lier CODE";
        drafts.remove(user);
        return accounts.link(user, words[1]) ? "Votre compte Telegram est associe a votre espace EBank. Tapez /credit pour deposer une demande."
                : "Code invalide ou expire. Generez un nouveau code dans votre espace client.";
    }

    private String start(long user) {
        drafts.remove(user);
        if (!accounts.isLinked(user))
            return "Ce compte Telegram n'est associe a aucun client. Connectez-vous a votre espace EBank, generez un code, puis envoyez : /lier CODE";
        drafts.put(user, new Draft(UUID.randomUUID().toString(), null, null, clock.instant().plus(LIFETIME)));
        return "Quel montant souhaitez-vous emprunter, en MAD ? (/annuler pour abandonner)";
    }

    private String cancel(long user) {
        return drafts.remove(user) == null ? "Aucune demande en cours." : "Demande abandonnee. Rien n'a ete enregistre.";
    }

    private String advance(long user, Draft draft, String text) {
        if (draft.amount() == null) {
            BigDecimal amount = amount(text);
            if (amount == null) return "Montant invalide. Exemple : 25000 ou 25000,50";
            drafts.put(user, new Draft(draft.key(), amount, null, draft.expiresAt()));
            return "Sur combien de mois ? (1 a " + MAX_MONTHS + ")";
        }
        if (draft.months() == null) {
            if (!text.matches("\\d{1,3}") || Integer.parseInt(text) < 1 || Integer.parseInt(text) > MAX_MONTHS)
                return "Duree invalide. Indiquez un nombre entier de mois entre 1 et " + MAX_MONTHS + ".";
            var complete = new Draft(draft.key(), draft.amount(), Integer.valueOf(text), draft.expiresAt());
            drafts.put(user, complete);
            return summary(complete);
        }
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "oui" -> submit(user, draft);
            case "non" -> cancel(user);
            default -> summary(draft);
        };
    }

    private static String summary(Draft draft) {
        return "Recapitulatif de votre demande\nMontant : " + draft.amount().toPlainString() + " MAD\nDuree : " + draft.months()
                + " mois\n\nRepondez OUI pour confirmer ou NON pour abandonner.";
    }

    private String submit(long user, Draft draft) {
        JsonNode result;
        try {
            result = tools.call("submitCreditRequest", Map.of("telegramUserId", user, "amount", draft.amount(),
                    "durationMonths", draft.months(), "idempotencyKey", draft.key()));
        } catch (RuntimeException unknownOutcome) { return retry(); }
        String status = result.path("status").asText();
        if ("UNAVAILABLE".equals(status)) return retry();
        drafts.remove(user);
        return switch (status) {
            case "AVAILABLE" -> "Demande enregistree.\nReference : " + result.path("data").path("reference").asText()
                    + "\nSuivez son statut dans votre espace client.";
            case "NOT_LINKED" -> "Votre compte Telegram n'est plus associe a un client. Aucune demande n'a ete enregistree.";
            default -> "La demande a ete refusee par le service de credit. Aucune demande n'a ete enregistree.";
        };
    }

    private static String retry() {
        return "Le service de credit ne repond pas. Repondez OUI pour reessayer sans risque de doublon, ou NON pour abandonner.";
    }

    private static BigDecimal amount(String text) {
        String value = text.replaceAll("(?i)\\s*(mad|dh)$", "").replaceAll("[\\s\\u00a0\\u202f]", "").replace(',', '.');
        if (!value.matches("\\d{1,17}(\\.\\d{1,2})?")) return null;
        var amount = new BigDecimal(value);
        return amount.signum() > 0 ? amount : null;
    }
}
