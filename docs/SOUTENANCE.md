# Guide de soutenance

La plateforme graphique est disponible sur **http://localhost:8888** : commencer la démonstration par cette adresse. Le [guide de la plateforme](PLATEFORME.md) propose un parcours client → compte → crédit/débit → historique → assistant. Les fichiers HTML/CSS/JavaScript sont distribués par la Gateway et appellent les mêmes API que Swagger et Postman, sans serveur frontend supplémentaire.

## 1. Présentation en deux minutes

« J'ai développé une banque de démonstration composée de six applications Spring Boot indépendantes. Customer-Service gère les clients et EBank-Service les comptes et opérations fictives. Ils possèdent chacun leur propre base. OpenFeign permet au service bancaire de consulter les clients par HTTP. Eureka référence les services et la Gateway fournit un point d'entrée commun. Un serveur MCP expose cinq outils de lecture, utilisés par un agent qui répond en français et en anglais. Le mode local fonctionne sans clé API ; le mode OpenAI utilise Spring AI. Telegram et Discord réutilisent le même service de conversation. »

Tout est fictif : les personnes, adresses `example.test`, comptes et montants. Le projet est une démonstration locale, sans authentification bancaire ni transfert d'argent réel.

## 2. Les six applications

| Application | Port | Responsabilité |
|---|---:|---|
| discovery-service | 8761 | Registre Eureka et tableau de bord |
| customer-service | 8081 | CRUD des clients et base `customer_db` |
| ebank-service | 8082 | Comptes, opérations et base `ebank_db` |
| mcp-server | 8083 | Publication de cinq outils MCP de lecture |
| ai-agent-service | 8084 | Endpoint `/chat`, modes demo/OpenAI et bots |
| gateway-service | 8888 | Routage par noms de services Eureka |

Le parent Maven partage les versions et agrège les compilations. Il ne crée pas un seul processus : chaque module produit son propre JAR et démarre séparément. Aucun module métier ne dépend du JAR d'un autre microservice.

## 3. Classes Customer-Service

Le package initial `com.mounim.project_jee_customerservice` et sa classe de démarrage ont été conservés.

| Classe | Explication simple |
|---|---|
| `ProjectJeeCustomerServiceApplication` | Point d'entrée `main`, démarre Spring et recherche les composants du package. |
| `Customer` | Entité persistée avec id généré, nom et email unique. |
| `CustomerRepository` | Interface Spring Data : CRUD et recherche d'un email déjà utilisé. Spring génère son implémentation. |
| `CustomerRequest` | Données acceptées à la création/modification, sans id choisi par le client. |
| `CustomerService` | Logique métier : normalisation de l'email, unicité, recherche, création, modification et suppression. |
| `CustomerController` | Adapte HTTP à la logique métier ; retourne notamment 201 à la création et 204 à la suppression. |
| `CustomerNotFoundException` | Signale un client absent. |
| `DuplicateEmailException` | Signale un email déjà pris. |
| `ApiExceptionHandler` | Transforme les erreurs en `ProblemDetail` avec des codes HTTP cohérents. |
| `DemoData` | Ajoute Alice et Bob uniquement si les données de démonstration sont activées et la table vide. |

L'email est converti en minuscules pour traiter `ALICE@example.test` comme `alice@example.test`. La vérification Java améliore le message ; la contrainte SQL garantit l'unicité même en cas de requêtes concurrentes.

## 4. Classes EBank-Service

| Classe | Explication simple |
|---|---|
| `EBankApplication` | Démarre le service et active les clients Feign. |
| `BankAccount` | Compte avec identifiant UUID (ou identifiant DEMO), solde, date, type et identifiant distant du client. |
| `BankOperation` | Écriture de crédit ou débit, reliée au compte dans la même base. |
| `AccountType` | Valeurs autorisées : CURRENT et SAVING. |
| `OperationType` | Valeurs autorisées : CREDIT et DEBIT. |
| `BankAccountRepository` | Accès aux comptes et recherche verrouillée pour les modifications. |
| `BankOperationRepository` | Historique trié, paginé et suppression des opérations d'un compte fictif supprimé. |
| `CreateAccountRequest` | Type et identifiant client obligatoires ; aucun solde arbitraire accepté. |
| `UpdateAccountRequest` | Autorise la modification du type du compte. Le propriétaire reste inchangé. |
| `AmountRequest` | Montant strictement positif avec deux décimales maximum. |
| `AccountResponse` | Représentation HTTP d'un compte. |
| `BalanceResponse` | Solde, devise MAD et indicateur `simulated=true`. |
| `OperationResponse` | Opération avec l'identifiant du compte ; ne sérialise pas la relation JPA. |
| `BankAccountService` | Vérifie le propriétaire à la création et réalise les opérations dans une transaction. |
| `BankAccountController` | Endpoints des comptes, soldes et opérations. |
| `AccountOwnerController` | Consulte le propriétaire d'un compte via `CustomerGateway`. |
| `BankingException` | Erreur métier avec statut HTTP, par exemple 409 si le solde est insuffisant. |
| `ApiExceptionHandler` | Convertit les erreurs métier, de validation ou de verrouillage en réponses HTTP. |
| `DemoData` | Crée trois comptes fictifs et leur crédit initial dans une transaction. |

### Exemple d'un débit

1. Le contrôleur valide le JSON et le montant.
2. Le service ouvre une transaction et verrouille le compte avec `PESSIMISTIC_WRITE`.
3. Il calcule le nouveau solde avec `BigDecimal`.
4. S'il devient négatif, une exception provoque le rollback.
5. Sinon, il met à jour le solde et ajoute une opération DEBIT.
6. Le commit de la transaction enregistre les deux modifications ensemble.

Un compte est créé à zéro. Un compte dont le solde n'est pas nul ne peut pas être supprimé. Le projet supprime l'historique d'un compte fictif supprimé : une vraie banque aurait des obligations d'archivage et une logique de clôture différentes.

### Pourquoi `BigDecimal` ?

`double` représente certains nombres décimaux de façon approximative. `BigDecimal` et les colonnes SQL `DECIMAL(19,2)` évitent ces imprécisions pour les montants. Le projet limite aussi les valeurs pour éviter un dépassement de capacité SQL.

### Pourquoi un verrou ?

Deux crédits simultanés ne doivent pas lire le même ancien solde puis s'écraser. Le verrou SQL fait attendre la seconde écriture. Un test lance douze crédits concurrents de 0,10 et vérifie un solde de 1,20 avec douze opérations.

## 5. OpenFeign et Resilience4J

| Classe | Explication simple |
|---|---|
| `CustomerClient` | Contrat HTTP déclaratif : `GET /customers/{id}` vers `customer-service`. |
| `Customer` du package `client` | DTO reçu par HTTP, indépendant de l'entité de l'autre service. |
| `CustomerFeignConfiguration` | Désactive les retries et convertit le HTTP 404 en exception métier identifiable. |
| `CustomerMissingException` | Un client absent n'est pas une panne d'infrastructure. |
| `CustomerLookup` | Réponse explicite : AVAILABLE, NOT_FOUND ou UNAVAILABLE, avec client nullable. |
| `CustomerGateway` | Encapsule Feign dans un circuit breaker et fournit un fallback explicite. |

`@FeignClient(name="customer-service")` utilise Eureka pour découvrir une adresse, puis le LoadBalancer choisit une instance. Une URL explicite peut être fournie pour les tests ou le dépannage. Il n'y a pas de clé étrangère SQL ni de `@ManyToOne` entre les deux services.

Le circuit breaker observe les quatre derniers appels, commence son calcul après quatre appels et s'ouvre si au moins 50 % échouent. Ouvert, il refuse rapidement les appels. Après dix secondes, il passe en HALF_OPEN ; deux appels réussis permettent de revenir à CLOSED.

Les timeouts Feign bornent la connexion à 1 s et la lecture à 1,5 s. Le circuit breaker ne remplace pas ces timeouts. Le HTTP 404 est ignoré dans le calcul des pannes, tout en produisant un résultat NOT_FOUND.

Le fallback ne crée ni nom ni solde. Il renvoie `customer=null` et le statut UNAVAILABLE. Les soldes et opérations restent dans la base bancaire et peuvent être consultés pendant la panne. La création d'un compte est refusée en 503 si son propriétaire ne peut pas être vérifié.

## 6. Eureka et Gateway

`DiscoveryApplication` porte `@EnableEurekaServer`. Les clients Eureka des cinq autres applications s'enregistrent automatiquement. Le serveur ne s'enregistre pas lui-même.

`GatewayApplication` démarre une application réactive WebFlux. Ses trois routes préservent les chemins et utilisent `lb://customer-service`, `lb://ebank-service` et `lb://ai-agent-service`. Les adresses sont donc découvertes dynamiquement. Le préfixe de configuration utilisé est celui de Gateway 4.3 : `spring.cloud.gateway.server.webflux`.

Les rafraîchissements Eureka et LoadBalancer ne sont pas instantanés : après un démarrage, il faut parfois attendre jusqu'à une minute avant que toutes les routes fonctionnent.

## 7. MCP et Spring AI

### Classes du serveur MCP

| Classe | Explication simple |
|---|---|
| `McpServerApplication` | Démarre le serveur Spring AI MCP avec transport HTTP Streamable. |
| `CustomerReadClient` | Accède uniquement aux deux endpoints GET des clients. |
| `BankReadClient` | Accède uniquement aux comptes d'un client, au solde et à l'historique. |
| `BankingTools` | Cinq méthodes annotées `@Tool`, avec descriptions et paramètres explicites. |
| `ToolResult` | Statut, données, message et indicateur de simulation ; jamais de solde fabriqué en cas de panne. |
| `ToolConfiguration` | Convertit les méthodes annotées en callbacks publiés par le serveur MCP. |

MCP standardise la découverte et l'appel d'outils. Ce n'est ni un modèle d'IA ni une base de données. La session commence par une initialisation ; le client peut ensuite demander `tools/list` et `tools/call`. Le SDK Java gère cette séquence et la session HTTP.

### Classes de l'agent

| Classe | Explication simple |
|---|---|
| `AiAgentApplication` | Démarre l'API et active l'exécution périodique des bots facultatifs. |
| `ChatRequest` | Message, langue facultative et identifiants explicites facultatifs. |
| `ChatResponse` | Réponse, mode utilisé, outil et indicateur de simulation. |
| `ChatController` | Endpoint POST `/chat`, réutilisable par toute interface. |
| `ChatService` | Contrat commun du mode local et du mode OpenAI. |
| `DemoChatService` | Détection déterministe de quelques intentions françaises/anglaises ; appelle les vrais outils MCP. |
| `OpenAiConfiguration` | Crée le modèle OpenAI et le ChatClient seulement si `AI_MODE=openai` ; exige une clé provenant de l'environnement. |
| `OpenAiChatService` | Donne les outils MCP à Spring AI et transmet la question au modèle. |
| `McpToolClient` | Se connecte au premier besoin, initialise MCP, appelle les outils ou fournit les callbacks à Spring AI. |
| `ApiExceptionHandler` | Retourne 400 pour une requête invalide et 503 si l'assistant ou MCP est indisponible. |
| `TelegramBot` | Lit les nouveaux messages du chat configuré et appelle le même `ChatService`. |
| `DiscordBot` | Lit un salon configuré, traite `!bank ...` et appelle ce même `ChatService`. |

En mode OpenAI : question → modèle → demande d'outil → client MCP → serveur MCP → service métier → résultat d'outil → réponse du modèle. La clé reste dans l'agent ; le serveur MCP n'en a pas besoin.

Le mode demo ne simule pas un grand modèle : il reconnaît un ensemble limité d'intentions. Il effectue de vrais appels MCP et affiche leurs données. Il fonctionne sans clé et convient à la démonstration du parcours complet.

L'agent est sans mémoire conversationnelle. Pour « ce compte », fournir `accountId` dans la requête ; sans contexte, il demande l'identifiant. On n'associe pas arbitrairement une question au dernier compte d'un autre utilisateur.

Le prompt du modèle impose les outils et l'absence d'invention. Un modèle reste probabiliste : la garantie vérifiable porte sur les données fournies par les outils. Le mode demo restitue directement ces données ; il est utilisé pour les tests reproductibles.

## 8. Annotations à connaître

| Annotation | Rôle |
|---|---|
| `@SpringBootApplication` | Configuration, auto-configuration et recherche des composants. |
| `@Entity` / `@Table` | Mapping d'une classe vers une table SQL et contraintes associées. |
| `@Id` / `@GeneratedValue` | Clé primaire et génération automatique. |
| `@Column` | Nullabilité, longueur et précision SQL. |
| `@Enumerated(EnumType.STRING)` | Stocke le nom d'une énumération plutôt que sa position. |
| `@ManyToOne` / `@JoinColumn` | Relation entre une opération et son compte dans la même base. |
| `@Getter` / `@Setter` / `@NoArgsConstructor` | Lombok génère des méthodes répétitives ; le constructeur vide est nécessaire à JPA. |
| `@Service` / `@Component` | Déclare un objet géré par Spring. |
| `@Configuration` / `@Bean` | Déclare explicitement des objets à créer dans le conteneur Spring. |
| `@Transactional` | Encadre les modifications par une transaction et annule en cas d'exception non contrôlée. |
| `@Transactional(readOnly=true)` | Signale une opération de lecture. Une méthode d'écriture redéfinit cette option. |
| `@RestController` | Contrôleur HTTP dont les valeurs sont sérialisées en JSON. |
| `@RequestMapping` | Préfixe des endpoints. |
| `@GetMapping`, `@PostMapping`, `@PutMapping`, `@DeleteMapping` | Associe une méthode Java à une méthode HTTP. |
| `@PathVariable` / `@RequestParam` / `@RequestBody` | Lit un identifiant du chemin, un paramètre de requête ou le JSON. |
| `@Valid` | Déclenche la validation du DTO reçu. |
| `@NotBlank`, `@NotNull`, `@Email`, `@Size`, `@Positive`, `@DecimalMin`, `@Digits`, `@Pattern` | Contraintes sur les entrées. |
| `@RestControllerAdvice` / `@ExceptionHandler` | Centralise les erreurs HTTP. |
| `@EnableFeignClients` / `@FeignClient` | Active et décrit les clients HTTP Feign. |
| `@CircuitBreaker` | Applique le circuit breaker et son fallback autour d'une méthode appelée via Spring. |
| `@Lock` / `@Query` / `@Param` | Définit le verrou, la requête JPA et son paramètre. |
| `@EnableEurekaServer` | Active le registre de services. |
| `@Tool` / `@ToolParam` | Décrit un outil destiné au modèle et son schéma de paramètres. |
| `@ConditionalOnProperty` | Crée un composant seulement si une propriété l'active. |
| `@Value` | Injecte une valeur de configuration ; la syntaxe `${...}` peut lire l'environnement. |
| `@Autowired` | Choisit un constructeur pour Spring quand plusieurs existent. L'injection principale reste par constructeur. |
| `@EnableScheduling` / `@Scheduled` | Active et programme les lectures périodiques Telegram/Discord. |
| `@PreDestroy` | Ferme le client MCP à l'arrêt. |
| `@SpringBootTest` / `@AutoConfigureMockMvc` | Démarre un contexte pour vérifier l'API, avec serveur HTTP réel ou MockMvc selon le test. |
| `@ActiveProfiles` | Sélectionne la configuration de test. |
| `@MockitoBean` | Remplace un composant Spring par un mock dans un test. |
| `@DynamicPropertySource` / `@LocalServerPort` | Configure ou lit les ports aléatoires de test. |
| `@Test`, `@BeforeEach`, `@AfterAll` | Définit les tests et leur préparation/nettoyage JUnit. |

## 9. Questions possibles du professeur

**Pourquoi des bases séparées ?** Chaque service est propriétaire de ses données et peut évoluer indépendamment. Le service bancaire conserve seulement `customerId` pour identifier le propriétaire distant.

**Que se passe-t-il si un client est supprimé alors qu'il a des comptes ?** Il n'existe pas de transaction distribuée ni de clé étrangère entre les services. Les comptes restent et la consultation du propriétaire signale NOT_FOUND. Une évolution utiliserait une règle de clôture ou des événements métier.

**Le fallback remplace-t-il les données bancaires ?** Non. Il indique seulement l'absence de données du propriétaire. Les soldes sont lus dans la base du service bancaire.

**Pourquoi HTTP 409 pour un débit impossible ?** La requête est syntaxiquement correcte mais incompatible avec l'état actuel du compte. Un montant invalide reçoit 400 ; une ressource absente, 404 ; une dépendance indisponible à la création, 503.

**Pourquoi des DTO ?** Ils limitent les champs modifiables et évitent d'exposer les relations JPA. Le Customer reçu par Feign est un DTO local, pas une entité partagée.

**Différence entre un timeout et un circuit breaker ?** Le timeout limite la durée d'un appel. Le circuit breaker évite de répéter des appels vers un service déjà défaillant.

**Pourquoi ne pas mettre le circuit breaker directement sur une méthode privée ?** L'annotation est appliquée par un proxy Spring. L'appel doit passer par ce proxy ; une auto-invocation de la même classe peut contourner l'interception.

**L'IA accède-t-elle directement à MySQL ?** Non. Elle demande des outils MCP, qui consultent les API métier. Les validations et responsabilités restent dans les microservices.

**Peut-on transférer de l'argent depuis Telegram ?** Non. Les outils de l'agent sont uniquement des outils de consultation. Les crédits/débits simulés sont disponibles dans l'API bancaire pour les tests.

**Quelle différence entre les tests et la démonstration ?** Les tests unitaires isolent une règle. Les tests d'intégration vérifient Spring, JPA, HTTP ou MCP. Le script smoke démarre face aux six applications réelles et vérifie leur communication.

**Est-ce prêt pour une vraie banque ?** Non : pas d'authentification, de contrôle d'accès, d'idempotence des écritures, de journal d'audit durable ni d'industrialisation. Le périmètre demandé est une banque fictive pédagogique.

**Pourquoi ces versions plutôt que Boot 4.2 initial ?** La combinaison Boot 3.5 / Cloud 2025.0 / AI 1.1 est documentée comme compatible et limite la migration pédagogique. Les liens officiels et la situation de support sont dans le README.

## 10. Scénario de démonstration

1. Ouvrir le parent `pom.xml` dans IntelliJ et expliquer les six modules.
2. Exécuter `scripts/Start-Project.ps1` après compilation.
3. Afficher Eureka sur `http://localhost:8761` : cinq applications enregistrées.
4. Ouvrir Swagger Customer-Service, créer un client fictif et montrer les validations.
5. Créer un compte pour ce client via Swagger EBank ; montrer le propriétaire obtenu via Feign.
6. Créditer 100, débiter 25, consulter le solde 75 et les deux opérations.
7. Tenter un débit de 1000 et montrer que ni le solde ni l'historique ne changent.
8. Passer par `http://localhost:8888` pour montrer les mêmes routes derrière la Gateway.
9. POST `/chat` avec « Quels sont les comptes du client 1 ? », puis une question anglaise de solde avec `accountId=DEMO-CURRENT-1`.
10. Expliquer le nom de l'outil MCP présent dans la réponse ; lancer `McpProtocolTest` pour montrer la découverte et l'appel des cinq outils.
11. Arrêter uniquement Customer-Service avec `Stop-Project.ps1 -Service customer-service`.
12. Appeler quatre à six fois `/accounts/DEMO-CURRENT-1/owner` sur le port 8082 : customer null, statut UNAVAILABLE.
13. Montrer `/actuator/circuitbreakers` et `/accounts/DEMO-CURRENT-1/balance` : circuit OPEN, solde toujours lisible.
14. Relancer Customer-Service avec `Start-Project.ps1 -Service customer-service` ; attendre dix secondes et deux appels réussis.
15. Si les tokens de démonstration sont disponibles, activer un bot et envoyer une nouvelle question. Sinon, montrer ses tests HTTP simulés et préciser qu'aucun test externe n'a été exécuté.

Le script `python scripts/smoke_test.py --resilience` automatise les points techniques, y compris l'arrêt et la reprise du service. En H2, son redémarrage réinitialise les clients : utiliser les comptes DEMO pour la partie résilience.
