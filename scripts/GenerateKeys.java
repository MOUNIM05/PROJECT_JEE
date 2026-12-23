import java.nio.file.*;
import java.security.*;
import java.util.Base64;

// Lance avec Java 21 : java scripts/GenerateKeys.java .local/keys
class GenerateKeys {
    public static void main(String[] args) throws Exception {
        Path directory = Path.of(args.length == 0 ? ".local/keys" : args[0]).toAbsolutePath();
        Files.createDirectories(directory);
        Path privateFile = directory.resolve("private.der"), publicFile = directory.resolve("public.der");
        if (Files.exists(privateFile) != Files.exists(publicFile)) throw new IllegalStateException("Paire de cles incomplete : restaurer les deux fichiers depuis la sauvegarde.");
        if (!Files.exists(privateFile)) {
            var generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(3072);
            var pair = generator.generateKeyPair();
            Files.write(privateFile, pair.getPrivate().getEncoded(), StandardOpenOption.CREATE_NEW);
            Files.write(publicFile, pair.getPublic().getEncoded(), StandardOpenOption.CREATE_NEW);
        }
        Path tokenFile = directory.resolve("service-token.txt");
        if (!Files.exists(tokenFile)) {
            byte[] bytes = new byte[48]; new SecureRandom().nextBytes(bytes);
            Files.writeString(tokenFile, Base64.getUrlEncoder().withoutPadding().encodeToString(bytes), StandardOpenOption.CREATE_NEW);
        }
        System.out.println("Cles locales disponibles, aucun secret affiche.");
    }
}
