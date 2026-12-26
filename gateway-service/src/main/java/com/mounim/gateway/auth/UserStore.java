package com.mounim.gateway.auth;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Repository
@ConditionalOnProperty(name = "app.security.enabled", havingValue = "true", matchIfMissing = true)
public class UserStore {
    public record Account(String id, String email, String fullName, String passwordHash, String role, boolean enabled,
                          int version, int failures, long lockedUntil, String createdAt, String lastLoginAt, Long customerId) {
        public Map<String, Object> publicView() {
            var result = new LinkedHashMap<String, Object>();
            result.put("id", id); result.put("email", email); result.put("name", fullName); result.put("role", role);
            result.put("enabled", enabled); result.put("createdAt", createdAt); result.put("lastLoginAt", lastLoginAt);
            if (customerId != null) result.put("customerId", customerId);
            return result;
        }
    }
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    public UserStore(JdbcTemplate jdbc, TransactionTemplate tx) { this.jdbc = jdbc; this.tx = tx; }

    @PostConstruct void initialize() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS platform_state (id INTEGER PRIMARY KEY, initialized BOOLEAN NOT NULL)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS platform_users (id VARCHAR(36) PRIMARY KEY, email VARCHAR(254) NOT NULL UNIQUE, full_name VARCHAR(100) NOT NULL, password_hash VARCHAR(100) NOT NULL, role VARCHAR(16) NOT NULL, enabled BOOLEAN NOT NULL, security_version INTEGER NOT NULL, failures INTEGER NOT NULL, locked_until BIGINT NOT NULL, created_at VARCHAR(40) NOT NULL, last_login_at VARCHAR(40))");
        jdbc.execute("CREATE TABLE IF NOT EXISTS platform_credit_clients (user_id VARCHAR(36) PRIMARY KEY, customer_id BIGINT NOT NULL UNIQUE, FOREIGN KEY (user_id) REFERENCES platform_users(id))");
        jdbc.execute("CREATE TABLE IF NOT EXISTS platform_audit (id VARCHAR(36) PRIMARY KEY, occurred_at VARCHAR(40) NOT NULL, actor VARCHAR(254) NOT NULL, action VARCHAR(60) NOT NULL, target_id VARCHAR(36))");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM platform_state", Integer.class) == 0)
            jdbc.update("INSERT INTO platform_state (id, initialized) VALUES (1, FALSE)");
    }
    public BCryptPasswordEncoder encoder() { return encoder; }
    public boolean needsSetup() { return !Boolean.TRUE.equals(jdbc.queryForObject("SELECT initialized FROM platform_state WHERE id=1", Boolean.class)); }
    private void lock() { jdbc.queryForObject("SELECT initialized FROM platform_state WHERE id=1 FOR UPDATE", Boolean.class); }
    public Optional<Account> find(String email) {
        return jdbc.query("SELECT u.*, c.customer_id FROM platform_users u LEFT JOIN platform_credit_clients c ON u.id=c.user_id WHERE u.email=?",
                (rs, row) -> new Account(rs.getString("id"), rs.getString("email"), rs.getString("full_name"), rs.getString("password_hash"),
                        rs.getString("role"), rs.getBoolean("enabled"), rs.getInt("security_version"), rs.getInt("failures"),
                        rs.getLong("locked_until"), rs.getString("created_at"), rs.getString("last_login_at"), rs.getObject("customer_id", Long.class)),
                email.strip().toLowerCase(Locale.ROOT)).stream().findFirst();
    }
    public Account byId(String id) {
        var emails = jdbc.queryForList("SELECT email FROM platform_users WHERE id=?", String.class, id);
        if (emails.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Utilisateur introuvable.");
        return find(emails.getFirst()).orElseThrow();
    }
    public List<Map<String, Object>> list() {
        return jdbc.queryForList("SELECT email FROM platform_users ORDER BY created_at", String.class).stream().map(email -> find(email).orElseThrow().publicView()).toList();
    }
    public Map<String, Object> setup(String name, String email, String password) {
        String hash = hash(password);
        return tx.execute(status -> {
            lock();
            if (!needsSetup()) throw error(HttpStatus.CONFLICT, "Le premier administrateur existe deja.");
            var user = insert(name, email, hash, "ADMIN");
            jdbc.update("UPDATE platform_state SET initialized=TRUE WHERE id=1");
            audit(email, "SETUP", user.id());
            return user.publicView();
        });
    }
    public Map<String, Object> create(String actor, String name, String email, String password, String role, Long customerId) {
        String hash = hash(password); validateRole(role);
        return tx.execute(status -> {
            lock();
            var user = insert(name, email, hash, role);
            updateCreditLink(user.id(), role, customerId);
            audit(actor, "USER_CREATED", user.id());
            return byId(user.id()).publicView();
        });
    }
    private Account insert(String name, String email, String hash, String role) {
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        if (find(normalized).isPresent()) throw error(HttpStatus.CONFLICT, "Cette adresse email est deja utilisee.");
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO platform_users (id,email,full_name,password_hash,role,enabled,security_version,failures,locked_until,created_at) VALUES (?,?,?,?,?,TRUE,1,0,0,?)", id, normalized, name.strip(), hash, role, Instant.now().toString());
        return find(normalized).orElseThrow();
    }
    public Map<String, Object> update(String actor, String id, String name, String role, boolean enabled, String password) {
        return update(actor, id, name, role, enabled, password, null);
    }
    public Map<String, Object> update(String actor, String id, String name, String role, boolean enabled, String password, Long customerId) {
        validateRole(role);
        String newHash = password == null || password.isBlank() ? null : hash(password);
        return tx.execute(status -> {
            lock(); Account user = byId(id);
            if (user.role().equals("ADMIN") && user.enabled() && (!role.equals("ADMIN") || !enabled)
                    && jdbc.queryForObject("SELECT COUNT(*) FROM platform_users WHERE role='ADMIN' AND enabled=TRUE", Integer.class) <= 1)
                throw error(HttpStatus.CONFLICT, "Le dernier administrateur actif doit etre conserve.");
            updateCreditLink(id, role, customerId == null && role.equals("CLIENT") ? user.customerId() : customerId);
            jdbc.update("UPDATE platform_users SET full_name=?, role=?, enabled=?, password_hash=?, security_version=security_version+1, failures=0, locked_until=0 WHERE id=?", name.strip(), role, enabled, newHash == null ? user.passwordHash() : newHash, id);
            audit(actor, "USER_UPDATED", id);
            return byId(id).publicView();
        });
    }
    private void updateCreditLink(String id, String role, Long customerId) {
        if (role.equals("CLIENT")) {
            if (customerId == null || customerId <= 0) throw error(HttpStatus.BAD_REQUEST, "Un identifiant client positif est requis.");
            var heldBy = jdbc.queryForList("SELECT user_id FROM platform_credit_clients WHERE customer_id=?", String.class, customerId);
            if (!heldBy.isEmpty() && !heldBy.getFirst().equals(id)) throw error(HttpStatus.CONFLICT, "Ce client est deja associe a un utilisateur.");
            if (heldBy.isEmpty()) {
                jdbc.update("DELETE FROM platform_credit_clients WHERE user_id=?", id);
                jdbc.update("INSERT INTO platform_credit_clients (user_id,customer_id) VALUES (?,?)", id, customerId);
            }
        } else {
            if (customerId != null) throw error(HttpStatus.BAD_REQUEST, "L'association client est reservee au role CLIENT.");
            jdbc.update("DELETE FROM platform_credit_clients WHERE user_id=?", id);
        }
    }
    public void changePassword(String email, String oldPassword, String newPassword) {
        String hash = hash(newPassword);
        tx.executeWithoutResult(status -> {
            lock(); var user = find(email).orElseThrow();
            if (!encoder.matches(oldPassword, user.passwordHash())) throw error(HttpStatus.BAD_REQUEST, "Le mot de passe actuel est incorrect.");
            jdbc.update("UPDATE platform_users SET password_hash=?, security_version=security_version+1 WHERE id=?", hash, user.id());
            audit(email, "PASSWORD_CHANGED", user.id());
        });
    }
    public void loginSuccess(String email) {
        jdbc.update("UPDATE platform_users SET failures=0, locked_until=0, last_login_at=? WHERE email=?", Instant.now().toString(), email);
        find(email).ifPresent(user -> audit(email, "LOGIN", user.id()));
    }
    public void loginFailure(String email) {
        jdbc.update("UPDATE platform_users SET failures=failures+1, locked_until=CASE WHEN failures>=4 THEN ? ELSE locked_until END WHERE email=?", System.currentTimeMillis() + 300_000, email.strip().toLowerCase(Locale.ROOT));
    }
    public List<Map<String, Object>> auditLog() { return jdbc.query("SELECT occurred_at, actor, action, target_id FROM platform_audit ORDER BY occurred_at DESC LIMIT 200", (rs, index) -> Map.<String,Object>of("occurredAt", rs.getString("occurred_at"), "actor", rs.getString("actor"), "action", rs.getString("action"), "targetId", rs.getString("target_id"))); }
    private void audit(String actor, String action, String id) { jdbc.update("INSERT INTO platform_audit VALUES (?,?,?,?,?)", UUID.randomUUID().toString(), Instant.now().toString(), actor, action, id); }
    private void validateRole(String role) { if (!Set.of("ADMIN", "OPERATOR", "VIEWER", "CLIENT", "CONSEILLER").contains(role)) throw error(HttpStatus.BAD_REQUEST, "Role invalide."); }
    private String hash(String password) {
        if (password == null || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw error(HttpStatus.BAD_REQUEST, "Le mot de passe doit contenir au moins 12 caracteres et au maximum 72 octets UTF-8.");
        return encoder.encode(password);
    }
    private ResponseStatusException error(HttpStatus status, String reason) { return new ResponseStatusException(status, reason); }
}
