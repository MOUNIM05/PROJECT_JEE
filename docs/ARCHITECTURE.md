# Architecture E-Bank Suite

```mermaid
flowchart LR
  subgraph Canaux
    NG["Angular :4200<br/>client et conseiller"]
    TG["Telegram"]
    WEB["Plateforme de gestion<br/>admin, gestionnaire, lecteur"]
  end
  KC["Keycloak :8180<br/>realm ebank"]
  GW["gateway-service :8888"]
  subgraph Microservices
    CR["credit-service :18085"]
    NO["notification-service :8085"]
    EB["ebank-service :8082"]
    CU["customer-service :8081"]
    AI["ai-agent-service :8084"]
    MCP["mcp-server :8083"]
  end
  KA[["Kafka :9092<br/>credit-events"]]
  DBI[("identity")]
  DBC[("credits + outbox")]
  DBN[("notifications")]
  DBE[("ebank")]
  DBU[("customers")]

  NG -->|"OIDC code + PKCE"| KC
  NG -->|"Bearer Keycloak"| GW
  WEB -->|"session + CSRF"| GW
  GW -.->|"clés publiques"| KC
  CR -.->|"clés publiques"| KC
  GW -->|"jeton Keycloak relayé"| CR
  GW -->|"JWT interne 30 s"| NO & EB & CU & AI
  TG <-->|"polling"| AI
  AI -->|"code d'association"| GW
  AI -->|"MCP"| MCP
  MCP -->|"jeton TELEGRAM 30 s"| GW
  MCP -->|"dépôt"| CR
  MCP -->|"lecture"| EB & CU
  CR -->|"client existant ?"| CU
  EB --> CU
  CR -->|"décisions"| KA --> NO
  GW --- DBI
  CR --- DBC
  NO --- DBN
  EB --- DBE
  CU --- DBU
```

Eureka (`discovery-service`, 8761) enregistre tous les microservices et n'est pas représenté pour garder le schéma lisible.

## Deux modes d'accès sur la même Gateway

| Utilisateurs | Authentification | Interface |
|---|---|---|
| CLIENT, CONSEILLER | Jeton Keycloak en en-tête `Authorization` | Angular, port 4200 |
| ADMIN, OPERATOR, VIEWER | Session locale, cookie HttpOnly et CSRF | Plateforme existante, port 8888 |

La Gateway choisit la chaîne de sécurité selon la présence d'un jeton Bearer. Un rôle Keycloak autre que CLIENT ou CONSEILLER est ignoré : Keycloak ne peut pas donner de droit d'administration bancaire.

## Dépôt et décision

```mermaid
sequenceDiagram
  actor C as Client
  participant A as Angular ou Telegram
  participant G as Gateway / MCP
  participant S as credit-service
  participant K as Kafka
  participant N as notification-service
  actor V as Conseiller
  C->>A: montant, durée, puis confirmation
  A->>G: demande + clé d'idempotence
  G->>S: POST /credits avec l'identité vérifiée
  S-->>C: référence CR-…
  V->>S: accepter ou refuser, avec motif
  Note over S: décision et événement écrits dans la même transaction
  S->>K: CreditDecided (eventId stable)
  K->>N: livraison au moins une fois
  Note over N: contrainte unique sur eventId
  N-->>C: une seule notification
```

## Association Telegram

1. Le client connecté à Angular génère un code. La Gateway n'en conserve que l'empreinte SHA-256 ; il expire après 10 minutes et ne sert qu'une fois.
2. Le client envoie `/lier CODE` au bot en conversation privée. L'identifiant Telegram de l'expéditeur est lié au dossier client.
3. `/credit` ouvre un brouillon conservé uniquement en mémoire pendant 15 minutes : montant, durée, récapitulatif.
4. Seul `OUI` appelle l'outil MCP `submitCreditRequest`. Celui-ci ne reçoit que l'identifiant Telegram ; la Gateway retrouve le client et signe un jeton de 30 secondes limité au canal TELEGRAM.
5. Cet outil n'est pas proposé au modèle de langage de l'assistant, qui garde ses cinq outils de lecture.

Désactiver un compte dans Keycloak ne supprime pas son association Telegram : le client doit la dissocier dans son espace avant la désactivation.
