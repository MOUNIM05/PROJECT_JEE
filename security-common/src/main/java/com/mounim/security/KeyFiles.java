package com.mounim.security;

import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.io.IOException;

public final class KeyFiles {
    private KeyFiles() { }
    public static RSAPublicKey publicKey(String directory) {
        try { return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Files.readAllBytes(Path.of(directory, "public.der")))); }
        catch (GeneralSecurityException | IOException e) { throw new IllegalStateException("Cle publique absente/invalide. Executer scripts/Start-Project.ps1.", e); }
    }
    public static RSAPrivateKey privateKey(String directory) {
        try { return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(Path.of(directory, "private.der")))); }
        catch (GeneralSecurityException | IOException e) { throw new IllegalStateException("Cle privee absente/invalide.", e); }
    }
    public static String internalToken(String directory) {
        try {
            var token = Files.readString(Path.of(directory, "service-token.txt")).strip();
            if (token.length() < 40) throw new IllegalStateException("Secret interservices trop court.");
            return token;
        } catch (IOException e) { throw new IllegalStateException("Secret interservices absent.", e); }
    }
}
