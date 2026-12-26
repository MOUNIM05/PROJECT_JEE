# E-Bank Suite

Projet universitaire de banque en microservices Java 21 / Spring Boot. Il réunit deux applications :

- **Espace client et conseiller** (Angular, Keycloak) : dépôt de crédit par le web ou Telegram, suivi, décisions, tableau de bord, notifications et relevés.
- **Plateforme de gestion** (servie par la Gateway) : clients, comptes, opérations, utilisateurs et assistant.

Le [schéma d'architecture](docs/ARCHITECTURE.md) présente les échanges entre les composants.

## Démarrer la suite complète

Prérequis : Java 21, Node.js 22.22.3+ ou 24.15+, Docker Desktop. Prévoir environ 5 Go de mémoire libre. Commandes PowerShell à la racine :

| Étape | Commande |
|---|---|
| 1. Keycloak et Kafka | `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Start-Infra.ps1` |
| 2. Compiler et tester | `.\mvnw.cmd -B -ntp verify` |
| 3. Microservices, avec clients fictifs | `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Start-Project.ps1 -DemoData` |
| 4. Dépendances Angular (une fois) | `npm --prefix frontend ci` |
| 5. Angular | `npm --prefix frontend start` |

Ouvrir **http://localhost:4200**. Pour arrêter : Ctrl+C pour Angular, `scripts\Stop-Project.ps1`, puis `docker compose stop` (définir une valeur quelconque pour `KEYCLOAK_ADMIN_PASSWORD` si Docker Compose la réclame).

`-DemoData` insère les clients 1 et 2 et leurs comptes seulement si les bases sont vides. Sur une installation qui contient déjà des clients, l'attribut `customer_id` des comptes Keycloak doit désigner un dossier existant.

### Comptes de démonstration

| Identifiant | Rôle | Dossier client |
|---|---|---|
| `alice` | CLIENT | 1 |
| `bob` | CLIENT | 2 |
| `conseiller` | CONSEILLER | aucun |

Les mots de passe sont générés sur votre machine par `Start-Infra.ps1`, dans `.local/demo-accounts.json`, qui contient aussi celui de la console Keycloak (`admin`, http://localhost:8180). Ce fichier est ignoré par Git. Le supprimer sans recréer le volume Keycloak rend la console inaccessible. Dans une nouvelle copie du projet sur la même machine, recopier ce fichier, ou effacer les anciennes données avec `docker compose down -v`.

### Configuration Keycloak

Le realm `ebank` est importé depuis [keycloak/realm-ebank.json](keycloak/realm-ebank.json) au premier démarrage :

- client public `ebank-angular`, flux Authorization Code avec PKCE S256, sans mot de passe direct ;
- rôles `CLIENT` et `CONSEILLER`, audience `credit-service` ;
- attribut `customer_id`, copié dans le jeton et modifiable uniquement par un administrateur ;
- jeton d'accès de 5 minutes, session de 30 minutes d'inactivité, blocage après 5 échecs.

Pour ajouter un client : créer son dossier dans la plateforme, puis dans Keycloak créer l'utilisateur, renseigner `customer_id` et attribuer le rôle `CLIENT`. Une modification du fichier de realm n'est pas réimportée si le realm existe déjà.

### Droits, contrôlés côté serveur

| Action | CLIENT | CONSEILLER |
|---|:---:|:---:|
| Déposer une demande, voir ses demandes | oui | non |
| Voir ses notifications et ses relevés, associer Telegram | oui | non |
| Voir toutes les demandes et le tableau de bord | non | oui |
| Accepter ou refuser | non | oui |

La Gateway vérifie le jeton et le rôle, puis chaque microservice les vérifie à nouveau. L'identifiant du client vient toujours du jeton, jamais d'un paramètre.

### API ajoutées

| Méthode et route | Rôle | Usage |
|---|---|---|
| POST `/credits` | CLIENT | Dépôt ; `Idempotency-Key` facultatif évite les doublons |
| GET `/credits?status=&from=&to=` | CONSEILLER | Liste filtrée |
| GET `/notifications`, `/notifications/unread-count` | CLIENT | Notifications |
| PATCH `/notifications/{id}/read`, `/notifications/read-all` | CLIENT | Lecture |
| GET `/accounts/my-statements?month=AAAA-MM` | CLIENT | Relevé calculé depuis le journal des écritures |
| GET, DELETE `/telegram/link` ; POST `/telegram/link-code` | CLIENT | Association Telegram |

Les autres routes de crédit sont dans [docs/CREDIT-SERVICE.md](docs/CREDIT-SERVICE.md).

### Bot Telegram et MCP

Créer un bot avec BotFather, puis dans `.env` (copie de `.env.example`) définir `TELEGRAM_ENABLED=true` et `TELEGRAM_BOT_TOKEN`, et redémarrer les services. Dans Angular, ouvrir **Telegram**, générer un code et l'envoyer au bot : `/lier CODE`, puis `/credit`. `/annuler` abandonne la demande. `TELEGRAM_CHAT_ID` est facultatif : il ouvre l'assistant de gestion à ce seul chat.

### Scénario de démonstration

1. Se connecter avec `alice`, déposer une demande, noter la référence.
2. Associer Telegram, déposer une seconde demande avec le bot, puis montrer qu'une conversation annulée ne crée rien.
3. Dans une fenêtre privée, se connecter avec `conseiller` : les deux canaux apparaissent. Accepter l'une, refuser l'autre avec un motif.
4. Revenir chez `alice` : statuts et notifications se mettent à jour en 15 secondes au plus.
5. Filtrer le tableau de bord par période.
6. Se connecter avec `bob` : aucune demande d'Alice n'est visible.

### Tests

| Portée | Commande |
|---|---|
| Backend | `.\mvnw.cmd -B -ntp verify` |
| Angular | `npm --prefix frontend test -- --watch=false` |
| Scénario complet et sécurité, bases isolées | `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Test-Credit.ps1` (après `npm ci` à la racine) |

Les résultats obtenus sont dans [docs/VALIDATION.md](docs/VALIDATION.md).

### Limites connues

- **Kafka Streams** (statistiques des opérations) et **Spring Batch** (relevés mensuels générés) ne figurent pas dans ce dépôt. Les relevés affichés sont calculés à la demande.
- Angular est lancé par son serveur de développement, dont le proxy `/api` mène à la Gateway.
- `credit-service` et `notification-service` utilisent H2 sur disque, y compris avec le profil MySQL.
- `keycloak/docker-compose.yml` est une ancienne configuration de développement sur le même port 8180 : ne pas la lancer en même temps que `Start-Infra.ps1`.
- Kafka et Keycloak sont configurés pour une démonstration locale, sans TLS.

---

# Plateforme de gestion

Application Java 21 / Spring Boot avec interface web, comptes utilisateurs, rôles, stockage persistant, gestion des clients et comptes, écritures de crédit/débit, virements internes, historique et assistant de consultation.

Le démarrage normal n'ajoute aucun client, compte ou solde d'exemple. Le premier administrateur est créé par l'utilisateur à l'ouverture de la plateforme.

## Démarrer la plateforme seule

La plateforme fonctionne aussi sans Keycloak ni Kafka.

Dans PowerShell, à la racine :

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21' # Adapter au dossier installé
.\mvnw.cmd -B -ntp verify
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Start-Project.ps1
```

Ouvrir **http://localhost:8888**. Renseigner son nom, son email et un mot de passe personnel d'au moins 12 caractères pour créer le premier administrateur. Aucun identifiant prédéfini n'est fourni. Les ouvertures suivantes demandent une connexion.

Le script lance les huit services en arrière-plan, génère les clés locales nécessaires et attend leur santé. Les PID et journaux sont dans `.run/`. La propagation de la découverte des services peut prendre une minute supplémentaire.

Pour arrêter :

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Stop-Project.ps1
```

Arrêter avant de reconstruire les JAR sous Windows. Les utilisateurs et données sont conservés lors d'un arrêt ou redémarrage ; une reconnexion est nécessaire après le redémarrage de la Gateway.

## Fonctionnalités

| Espace | Fonctions |
|---|---|
| Tableau de bord | Soldes et répartition calculés sur les comptes actifs, derniers mouvements |
| Clients | Création, modification, recherche, archivage et réactivation |
| Comptes | Ouverture à solde nul, type courant/épargne, propriétaire vérifié via Feign, filtres, clôture |
| Opérations | Crédit, débit, libellé, virements atomiques entre comptes, protection contre les doubles envois |
| Historique | Pagination, export CSV avec références/auteurs, consultation après clôture |
| Assistant | Consultation des clients, comptes, soldes et opérations via MCP ; français/anglais |
| Utilisateurs | Création, attribution des rôles, activation/désactivation, réinitialisation du mot de passe |
| Journal d'activité | Écritures financières et événements d'accès, réservé aux administrateurs |
| Mon compte | Changement de mot de passe et déconnexion |

L'interface s'adapte au téléphone. Le menu devient escamotable, Échap ferme les dialogues et `/` ouvre la recherche. Les erreurs du serveur restent visibles dans les formulaires.

## Rôles et sécurité

| Rôle | Autorisations |
|---|---|
| Administrateur | Gestion métier, utilisateurs et journaux |
| Gestionnaire | Gestion des clients/comptes et écritures ; aucune administration des accès |
| Lecture seule | Consultation et assistant ; écritures refusées par les API |

Les mots de passe sont hachés avec BCrypt. Une session personnelle utilise un cookie HttpOnly et SameSite Strict, avec expiration après 30 minutes d'inactivité. Les écritures et la connexion exigent une protection CSRF. Cinq échecs de connexion verrouillent temporairement le compte pendant cinq minutes.

Un changement de rôle, de mot de passe ou de statut invalide les sessions existantes de l'utilisateur. Le dernier administrateur actif ne peut pas être désactivé ou rétrogradé.

Les API métier vérifient des JWT RSA de courte durée, signés par la Gateway. Une requête directe sans authentification sur 8081/8082/8084 est refusée. Le secret des échanges interservices n'autorise que la lecture et le protocole MCP. Il ne permet pas de créditer un compte. Les cookies de session ne sont pas transmis aux services métier.

Voir [docs/SECURITE.md](docs/SECURITE.md) pour le fonctionnement et les limites de déploiement.

## Données persistantes

Le profil **local**, utilisé par défaut, conserve cinq bases SQL H2 sur disque :

| Fichier | Contenu |
|---|---|
| `.local/data/customers.mv.db` | Dossiers clients et archives |
| `.local/data/ebank.mv.db` | Comptes, clôtures et journal financier |
| `.local/data/identity.mv.db` | Utilisateurs, mots de passe hachés, événements d'accès et associations Telegram |
| `.local/data/credits.mv.db` | Demandes de crédit, décisions et événements à publier |
| `.local/data/notifications.mv.db` | Notifications des clients |

Les clés privées et le secret interservices se trouvent dans `.local/keys/`. `.local/`, `.env`, `.run/`, `.cache/` et `node_modules/` sont exclus de Git. `APP_DATA_DIR` et `APP_KEYS_DIR` permettent de choisir d'autres emplacements. Définir `LOCAL_DB_PASSWORD` avant la création des bases si nécessaire ; un changement ultérieur nécessite de modifier le mot de passe dans la base existante.

Un compte à solde non nul ne peut pas être clôturé. Après clôture, aucune nouvelle écriture n'est autorisée ; son historique et les auteurs restent consultables. L'archivage d'un client conserve son dossier et son identifiant.

### MySQL

Exécuter [docs/mysql-init.sql](docs/mysql-init.sql), créer un utilisateur ayant les droits sur `customer_db`, `ebank_db` et `identity_db`, puis renseigner les trois configurations dans `.env` à partir de `.env.example`.

```powershell
Copy-Item .env.example .env # Une seule fois, puis renseigner les valeurs locales
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Start-Project.ps1 -Profile mysql
```

Les mêmes fonctionnalités et contrôles d'accès s'appliquent. La connexion à un serveur MySQL personnel demande ses identifiants ; elle n'est pas déclarée vérifiée dans cet environnement. Ne pas pointer une base de production existante vers `ddl-auto=update` sans migration et sauvegarde adaptées.

## Architecture

| Application | Port | Responsabilité |
|---|---:|---|
| discovery-service | 8761 | Registre Eureka |
| customer-service | 8081 | Dossiers clients |
| ebank-service | 8082 | Comptes, écritures et virements |
| credit-service | 18085 | Demandes de crédit, décisions, tableau de bord |
| notification-service | 8085 | Notifications issues de Kafka |
| mcp-server | 8083 | Cinq outils de lecture et le dépôt de crédit Telegram |
| ai-agent-service | 8084 | Assistant et adaptateurs facultatifs Telegram/Discord |
| gateway-service | 8888 | Plateforme, authentification, utilisateurs, associations Telegram et routage |
| frontend | 4200 | Angular 22, espace client et conseiller |
| Keycloak / Kafka | 8180 / 9092 | Identité OIDC / événements de crédit (Docker) |

`security-common/` est une bibliothèque partagée, sans processus supplémentaire. Elle vérifie les signatures, rôles et identifiants interservices. Les bases métier restent séparées ; aucun module ne lit les tables d'un autre service.

Versions : Keycloak 26.4, Kafka 4.1.1, Angular 22, Spring Boot 3.5.16, Spring Cloud 2025.0.3, Spring AI 1.1.8, Springdoc 2.10.1, Java 21. Les sources du sujet sont dans [docs/REFERENCES.md](docs/REFERENCES.md).

### API

Les routes `/customers`, `/accounts` et `/chat` passent par la session de la Gateway. Les actions principales sont :

| Méthode | Route | Usage |
|---|---|---|
| GET | `/auth/state` | État de connexion et jeton CSRF |
| POST | `/auth/setup` | Premier administrateur, une seule fois |
| POST | `/auth/login` | Connexion avec formulaire URL-encoded |
| POST | `/auth/logout` | Déconnexion |
| GET/POST/PUT | `/auth/users`, `/auth/users/{id}` | Utilisateurs, administrateur uniquement |
| POST | `/auth/password` | Changer son mot de passe |
| GET/POST/PUT/DELETE | `/customers`, `/customers/{id}` | Clients ; DELETE archive le dossier |
| POST | `/customers/{id}/restore` | Réactiver un dossier |
| GET/POST/PUT/DELETE | `/accounts`, `/accounts/{id}` | Comptes ; DELETE clôture un compte à zéro |
| POST | `/accounts/{id}/credit`, `/accounts/{id}/debit` | Écriture avec `Idempotency-Key` |
| POST | `/accounts/transfers` | Virement interne avec `Idempotency-Key` |
| GET | `/accounts/{id}/operations` | Historique paginé, conservé après clôture |
| GET | `/accounts/audit`, `/auth/audit` | Journaux administrateur |
| POST | `/chat` | Consultation via les vrais outils MCP |

`?includeArchived=true` et `?includeClosed=true` donnent accès aux dossiers historiques. Les schémas OpenAPI sont disponibles avec une session connectée sur `/openapi/customers`, `/openapi/bank` et `/openapi/agent`.

Une écriture financière nécessite un en-tête `Idempotency-Key` de 16 à 80 caractères. Réutiliser la même clé avec le même contenu retourne l'écriture existante ; un contenu différent est refusé. La plateforme gère ces clés automatiquement. Un virement débite et crédite dans une seule transaction, avec un ordre de verrouillage stable.

## Assistant

Le mode **local** répond aux intentions clients/comptes/soldes/opérations sans fournisseur externe et consulte les données enregistrées via MCP. Il ne génère aucune écriture. Ce mode est déterministe, avec un périmètre de questions limité.

Pour un modèle distant, définir `AI_MODE=openai` et `OPENAI_API_KEY` dans `.env`, puis redémarrer l'agent. `OPENAI_MODEL` choisit le modèle. Les tests utilisent des réponses du fournisseur simulées, sans appel facturé. Telegram et Discord restent facultatifs et exigent leurs propres tokens et chats/salons autorisés.

## Vérifications

```powershell
# Services arrêtés
.\mvnw.cmd -B -ntp verify

# Tests navigateur dans des bases séparées, avec arrêt/redémarrage
npm ci --cache .cache/npm --offline=false
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Test-Project.ps1
```

Node.js 20+ et Chrome/Edge sont nécessaires uniquement pour les tests navigateur. L'application elle-même ne demande aucun processus npm. `Test-Project.ps1` refuse de démarrer si le projet tourne déjà ; il utilise un répertoire distinct dans `.run/`, crée ses utilisateurs de test et vérifie la persistance après redémarrage. Il arrête ensuite cette instance de test.

Les résultats effectivement obtenus sont dans [docs/VALIDATION.md](docs/VALIDATION.md). Le guide utilisateur est dans [docs/PLATEFORME.md](docs/PLATEFORME.md).

### Postman

Importer [la collection](postman/JEE-EBank.postman_collection.json). Créer d'abord son administrateur dans la plateforme, puis renseigner `authEmail` et `authPassword` **localement dans Postman**. Exécuter les dossiers dans l'ordre : connexion/CSRF, clients, comptes et virement, assistant, schémas puis clôture/archivage et déconnexion. Les 43 requêtes utilisent la Gateway. Aucun mot de passe réel ne doit être enregistré dans le fichier versionné.

## Sauvegarder et restaurer

Services arrêtés :

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Backup-Data.ps1
```

La sauvegarde copie les bases locales et les clés dans `.local/backups/`. Pour restaurer, arrêter les services, conserver une copie de l'état actuel, puis remettre les dossiers sauvegardés aux emplacements `APP_DATA_DIR` et `APP_KEYS_DIR`. Protéger l'accès aux sauvegardes. Pour MySQL, utiliser les outils de sauvegarde transactionnelle du serveur ; le script fourni sauvegarde les fichiers H2 locaux.

## Périmètre réel livré

Cette version est une application de gestion avec utilisateurs, écritures conservées et contrôles d'accès. Les virements sont internes à son propre registre. Aucun prestataire bancaire externe n'est connecté : encaissements ou paiements sur de vrais comptes bancaires nécessitent un établissement/prestataire, ses API et ses autorisations.

Le lancement livré écoute sur `127.0.0.1`. Une exposition Internet doit prévoir HTTPS, `COOKIE_SECURE=true`, un code d'installation `APP_SETUP_TOKEN`, une gestion des secrets et des sauvegardes, des migrations SQL versionnées et une revue de sécurité adaptée. La session de cette version est hébergée dans une Gateway unique.
