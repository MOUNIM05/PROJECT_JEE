package com.mounim.credit.security;

import com.mounim.credit.enums.CreditChannel;
import com.mounim.credit.exception.CreditException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

public final class CreditIdentity {
    private CreditIdentity() { }

    public static Long customerId(Jwt token) {
        try {
            long id = Long.parseLong(String.valueOf(token.getClaims().get("customer_id")));
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException invalid) {
            // La valeur doit représenter une clé de Customer-Service.
        }
        throw new CreditException(HttpStatus.FORBIDDEN, "L'identité connectée n'est pas associée à un client EBank.");
    }

    public static String advisorId(Jwt token) {
        String id = CreditSecurity.LOCAL_ISSUER.equals(token.getClaimAsString("iss"))
                ? token.getClaimAsString("user_id") : token.getSubject();
        if (id == null || id.isBlank() || id.length() > 255) {
            throw new CreditException(HttpStatus.FORBIDDEN, "L'identité du conseiller est invalide.");
        }
        return id;
    }

    public static CreditChannel channel(Jwt token, CreditChannel requested) {
        Object claim = token.getClaims().get("credit_channel");
        CreditChannel authorized;
        if (claim == null || "ANGULAR".equals(claim)) {
            authorized = CreditChannel.ANGULAR;
        } else if ("TELEGRAM".equals(claim)) {
            authorized = CreditChannel.TELEGRAM;
        } else {
            throw new CreditException(HttpStatus.FORBIDDEN, "Le canal du jeton est invalide.");
        }
        if (requested != null && requested != authorized) {
            throw new CreditException(HttpStatus.FORBIDDEN, "Ce jeton n'autorise pas ce canal de dépôt.");
        }
        return authorized;
    }
}
