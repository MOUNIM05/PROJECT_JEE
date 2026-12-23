# Environnement et difficultés rencontrées

| Constat | Traitement |
|---|---|
| Java 21.0.7 installé | JDK utilisé : `C:\Program Files\Java\jdk-21`. Adapter JAVA_HOME si nécessaire. |
| `mvn` absent du PATH | Utilisation du Maven Wrapper existant : `.\mvnw.cmd`. |
| JAVA_HOME initialement absent | Défini pour les compilations ; le script de lancement détecte ce chemin JDK connu si la variable est vide. |
| Cache Maven personnel protégé | Cache de travail dans `.cache/repository/`, ignoré par Git, via `.mvn/maven.config`. |
| Boot 4.2 dans le squelette | Alignement sur Boot 3.5.16, Cloud 2025.0.3, AI 1.1.8 et Springdoc 2.10.1 après vérification officielle. |
| Aucun dépôt à la première analyse | Initialisation tentée ; l'écriture de `.git/index.lock` était refusée dans l'environnement agent. Deux commits initiaux ont ensuite été retrouvés à la reprise. Les commits suivants sont laissés à l'étudiant, comme demandé. |
| JAR utilisé par une JVM sous Windows | Une vérification a échoué à l'étape repackage, malgré des tests réussis. Arrêt des six processus du projet puis nouvelle compilation : succès. Toujours arrêter avant de reconstruire. |
| HTTP 503 temporaire sur `/chat` juste après le démarrage | Le registre Eureka était à jour avant le cache de découverte de la Gateway. Le scénario smoke attend maintenant les trois routes avant de créer ses données ; les 18 vérifications ont ensuite réussi. |
| npm en mode cache hors ligne, Newman absent | Tentative d'exécution bloquée avec ENOTCACHED. Collection JSON vérifiée ; importer dans Postman pour son exécution native. |
| Vidéos YouTube inaccessibles | Liens conservés ; aucune analyse de contenu prétendue. |
| Aucun identifiant MySQL / token / clé API fourni pour les tests | Tests H2, mode demo, fournisseur OpenAI et APIs de bots simulés. Les appels vers ces services externes restent à effectuer avec la configuration personnelle. |

Les services sont limités par défaut à `127.0.0.1`. Le lancement manuel et le lancement par script sont deux possibilités distinctes : le script d'arrêt ne gère que les processus dont il a enregistré le PID. Les fichiers `.env`, `.run`, `.cache` et `target` ne doivent pas être ajoutés dans Git.
