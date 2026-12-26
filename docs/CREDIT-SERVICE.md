# Credit-Service

Credit-Service utilise Java 21, Spring Boot, Eureka et la Gateway EBank. Il conserve les demandes dans la base H2 indépendante `.local/data/credits.mv.db`. La base suit `APP_DATA_DIR` et les paramètres H2 locaux. Le service écoute sur `127.0.0.1:18085` par défaut. `CREDIT_SERVICE_PORT` permet de changer ce port. `EUREKA_URL` doit être commun à la Gateway, à Customer-Service et à Credit-Service.

## Lancement et comptes locaux

```powershell
.\mvnw.cmd -B -ntp -pl credit-service -am verify
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Start-Project.ps1 -Service credit-service
```

La Gateway et Customer-Service doivent aussi tourner. Redémarrer la Gateway après sa reconstruction pour charger `/credits`. Son adresse habituelle est `http://localhost:8888`. Pour suivre l'enregistrement du service, chercher `CREDIT-SERVICE` dans le registre Eureka puis appeler `GET /actuator/health` sur le port du service.

Sur une installation locale, l'administrateur crée des dossiers clients avec `POST /customers`, puis crée les comptes de démonstration via `POST /auth/users` avec une session administrateur et un jeton CSRF. Envoyer les champs `name`, `email`, `password`, `role` et, pour `CLIENT`, le `customerId` du dossier. Créer aussi un compte `CONSEILLER`. Un identifiant client peut être lié à un seul utilisateur local et Credit-Service vérifie le dossier avec Customer-Service avant chaque dépôt. L'identifiant du conseiller enregistré correspond à l'identifiant du compte local. La Gateway applique les rôles et signe ces attributs à partir des données serveur.

## API

| Méthode et chemin | Autorisation | Entrée ou résultat |
|---|---|---|
| `POST /credits` | `CLIENT` | `amount`, `durationMonths`, `channel` facultatif. HTTP `201`, référence et statut `EN_ATTENTE` |
| `GET /credits/my-requests` | `CLIENT` | Page des demandes du client connecté |
| `GET /credits/{reference}` | Propriétaire ou `CONSEILLER` | Détail, y compris la décision et son auteur. HTTP `404` pour une référence inaccessible |
| `GET /credits` | `CONSEILLER` | Page de toutes les demandes, des plus récentes aux plus anciennes |
| `PATCH /credits/{reference}/accept` | `CONSEILLER` | `reason` obligatoire. HTTP `409` si une décision existe déjà |
| `PATCH /credits/{reference}/reject` | `CONSEILLER` | Même contrat, statut `REFUSEE` |
| `GET /credits/dashboard` | `CONSEILLER` | `pending`, `accepted`, `rejected`, `averageProcessingSeconds` |

Les listes acceptent `page` et `size`. Les dates `from` et `to` du tableau de bord prennent le format ISO `AAAA-MM-JJ`. Les deux bornes sont inclusives et s'appliquent à la date UTC de dépôt. Le délai couvre les demandes décidées de la période et vaut `null` quand la période ne contient aucune décision. Les dossiers Angular et Telegram partagent la même table et les mêmes statistiques.

Le montant est strictement positif et accepte au plus deux décimales. La durée est un nombre entier de mois strictement positif. L'identifiant client et l'identifiant conseiller viennent uniquement du jeton vérifié. La décision finale est conservée dans la demande avec le dépôt d'origine, l'horodatage, le motif et le conseiller. Il n'existe pas de route de modification ou de suppression de cette décision.

La [collection Credit-Service](../postman/Credit-Service.postman_collection.json) complète la collection EBank. Utiliser une base de démonstration et renseigner les emails et mots de passe dans les valeurs locales d'un environnement Postman. La collection ouvre une session client, couvre les dépôts et refus d'accès, puis ouvre une session conseiller pour l'acceptation, le refus et le tableau de bord. Le dossier Telegram utilise un jeton fourni par le parcours d'identité autorisé.

Le test de bout en bout `python credit-service/src/test/e2e/credit_smoke.py` utilise quatre JAR construits depuis la racine (`discovery-service`, `customer-service`, `credit-service`, `gateway-service`). Il démarre sa propre pile avec des ports disponibles et des données fictives dans `.run/credit-smoke-*`. Il redémarre Credit-Service pour contrôler la persistance, puis arrête ses processus. Le paramètre `--static-discovery` utilise la découverte statique de Spring Cloud et économise la JVM Eureka.

## Contrat pour Angular, Telegram et Keycloak

Une requête issue de la session locale utilise la Gateway et sa protection CSRF. Elle est enregistrée comme `ANGULAR`. Un dépôt `TELEGRAM` requiert un jeton signé du client, avec le rôle `CLIENT`, son `customer_id` et le claim `credit_channel=TELEGRAM`. Le corps peut omettre le canal et le service le déduit du jeton. Un canal déclaré dans le corps et différent du canal autorisé déclenche HTTP `403`.

Le service accepte le JWT interne existant. En complément, il peut valider un fournisseur OIDC avec `CREDIT_OIDC_ISSUER` et `CREDIT_OIDC_AUDIENCE`, avec vérification de la signature, de l'émetteur, de l'audience et de l'expiration. Les rôles OIDC proviennent de `realm_access.roles` ou des rôles du client correspondant à l'audience. `customer_id` et `credit_channel` doivent être attribués par des composants de confiance et ne doivent pas être modifiables par l'utilisateur. Un conseiller OIDC est identifié par `sub` dans le realm configuré. L'activation du fournisseur, le routage des jetons externes via la Gateway et l'interface Angular relèvent de l'intégration Keycloak à coordonner avec Yasmine.

Pour brancher le bot existant, associer un compte Telegram à l'identité authentifiée, conserver le brouillon de dialogue, puis autoriser un dépôt MCP pour ce client après confirmation explicite. Le relais doit obtenir un jeton éphémère ciblé sur Credit-Service et limité au canal `TELEGRAM`. Tester l'annulation avant confirmation, l'isolation entre utilisateurs Telegram et la reprise après erreur.

**État : réalisé.** `Start-Project.ps1` renseigne `OIDC_ISSUER`, utilisé par la Gateway et par ce service (`CREDIT_OIDC_ISSUER` reste prioritaire). La Gateway relaie ici le jeton Keycloak d'origine. Le parcours Telegram est décrit dans [ARCHITECTURE.md](ARCHITECTURE.md). `POST /credits` accepte un en-tête `Idempotency-Key` de 16 à 80 caractères : la même clé et le même contenu renvoient la demande d'origine, un contenu différent donne HTTP `409`. `GET /credits` accepte `status`, `from` et `to`.

## Kafka et Notification-Service

**État : réalisé pour `CreditDecided`**, publié sur `credit-events` par une outbox et consommé par `notification-service`. `CreditRequested` n'est pas publié, faute de consommateur. Le plan d'origine est conservé ci-dessous.

1. Définir `CreditRequested` et `CreditDecided` avec un `eventId` stable, une version de schéma, la référence, le client, le canal et l'horodatage. Utiliser la référence comme clé Kafka pour conserver l'ordre d'une demande.
2. Écrire l'événement dans une outbox dans la transaction de création ou de décision. Publier les lignes validées, gérer les reprises et conserver le même `eventId` si une publication est répétée.
3. Ajouter Notification-Service avec sa propre base. Consommer `CreditDecided` et protéger la création de notification par une contrainte unique sur `eventId`. Donner accès aux notifications du client authentifié via la Gateway.
4. Tester la publication après commit, l'absence d'événement après rollback, le redémarrage du consommateur après une décision et le rejeu du même événement. Choisir ensuite l'extension du PDF et préparer la démonstration des deux canaux.
