package com.mounim.gateway.telegram;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/** Associations entre un compte Telegram et un client EBank, conservées dans la base d'identité. */
@Repository
@ConditionalOnProperty(name = "app.security.enabled", havingValue = "true", matchIfMissing = true)
public class TelegramLinks {
    static final Duration CODE_LIFETIME = Duration.ofMinutes(10);
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SecureRandom random = new SecureRandom();

    public TelegramLinks(JdbcTemplate jdbc, TransactionTemplate tx) { this.jdbc = jdbc; this.tx = tx; }

    public record Link(long telegramUserId, long customerId, String linkedAt) { }

    @PostConstruct void initialize() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS telegram_links (telegram_user_id BIGINT PRIMARY KEY, customer_id BIGINT NOT NULL UNIQUE, linked_at VARCHAR(40) NOT NULL)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS telegram_link_codes (customer_id BIGINT PRIMARY KEY, code_hash VARCHAR(64) NOT NULL UNIQUE, expires_at BIGINT NOT NULL)");
    }

    /** Crée un code à usage unique (50 bits aléatoires). Seule son empreinte est stockée ; il remplace le précédent. */
    public String newCode(long customerId) {
        var code = new StringBuilder();
        for (int i = 0; i < 10; i++) code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        tx.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM telegram_link_codes WHERE customer_id=? OR expires_at<?", customerId, System.currentTimeMillis());
            jdbc.update("INSERT INTO telegram_link_codes (customer_id, code_hash, expires_at) VALUES (?,?,?)",
                    customerId, hash(code.toString()), System.currentTimeMillis() + CODE_LIFETIME.toMillis());
        });
        return code.toString();
    }

    /** Consomme le code et associe le compte Telegram ; une association antérieure de l'un ou de l'autre est remplacée. */
    public boolean link(long telegramUserId, String code) {
        String hash = hash(code.strip().toUpperCase(Locale.ROOT));
        return Boolean.TRUE.equals(tx.execute(status -> {
            var owner = jdbc.queryForList("SELECT customer_id FROM telegram_link_codes WHERE code_hash=? AND expires_at>=? FOR UPDATE",
                    Long.class, hash, System.currentTimeMillis());
            if (owner.isEmpty() || jdbc.update("DELETE FROM telegram_link_codes WHERE code_hash=?", hash) != 1) return false;
            jdbc.update("DELETE FROM telegram_links WHERE telegram_user_id=? OR customer_id=?", telegramUserId, owner.getFirst());
            jdbc.update("INSERT INTO telegram_links (telegram_user_id, customer_id, linked_at) VALUES (?,?,?)",
                    telegramUserId, owner.getFirst(), Instant.now().toString());
            return true;
        }));
    }

    public Optional<Link> byTelegramUser(long id) { return find("telegram_user_id", id); }
    public Optional<Link> byCustomer(long id) { return find("customer_id", id); }
    public void unlink(long customerId) {
        jdbc.update("DELETE FROM telegram_link_codes WHERE customer_id=?", customerId);
        jdbc.update("DELETE FROM telegram_links WHERE customer_id=?", customerId);
    }

    private Optional<Link> find(String column, long id) {
        return jdbc.query("SELECT * FROM telegram_links WHERE " + column + "=?", (rs, row) ->
                new Link(rs.getLong("telegram_user_id"), rs.getLong("customer_id"), rs.getString("linked_at")), id).stream().findFirst();
    }

    private static String hash(String code) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
