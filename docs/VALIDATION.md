# Validation de la suite complète — 26 décembre 2026

Exécutée sur `feature/yasmine` après intégration de `main` (32a8b86). Bases isolées, données fictives.

## Compilation et tests automatisés

| Commande | Résultat |
|---|---|
| `.\mvnw.cmd -B -ntp clean verify` | BUILD SUCCESS, 62 tests, 0 échec (discovery 1, customer 7, ebank 12, credit 12, notification 2, mcp 3, ai-agent 17, gateway 8) |
| `npm --prefix frontend test -- --watch=false` | 6 tests réussis |
| `npm --prefix frontend run build` | Réussi |

## Les 13 tests demandés

`scripts/Test-Credit.ps1` : Chrome, Angular, les 8 services, Keycloak et Kafka réels. **Seule l'API Telegram est simulée**, faute de jeton de bot.

| N° | Exigence | Résultat | Preuve vérifiée |
|---:|---|---|---|
| 1 | Connexion CLIENT | Réussi | Connexion Keycloak d'`alice`, arrivée dans l'espace client |
| 2 | Connexion CONSEILLER | Réussi | Arrivée sur le tableau de bord |
| 3 | Dépôt depuis Angular | Réussi | Référence `CR-…` retournée |
| 4 | Dépôt depuis Telegram | Réussi, API simulée | Association, dialogue, `OUI`, MCP, référence `CR-…` |
| 5 | Affichage côté conseiller | Réussi | Les deux canaux sont listés |
| 6 | Acceptation et refus | Réussi | Une seconde décision reçoit 409 |
| 7 | Statut dans l'espace client | Réussi | Statuts et motif affichés |
| 8 | Statistiques du tableau de bord | Réussi | Compteurs, délai moyen, filtre par période |
| 9 | Isolation entre clients | Réussi | `bob` reçoit 404 sur la demande d'`alice`, aussi sur le port direct ; notifications et relevés séparés |
| 10 | API conseiller interdites au client | Réussi | 403 avec jeton CLIENT, 401 sans jeton ou avec jeton falsifié, par la Gateway et en direct ; dépôt interdit au conseiller |
| 11 | Conversation Telegram interrompue | Réussi, API simulée | Même nombre de demandes avant et après |
| 12 | Notifications non dupliquées | Réussi | 4 événements rejoués dans Kafka, toujours 2 notifications |
| 13 | Kafka et Spring Batch | **Kafka réussi ; Spring Batch non testable** | `credit-events` consommé sans retard. Spring Batch et Kafka Streams n'existent dans aucune branche |

Aussi réussis : relevé personnel, affichage à 375 px sans débordement, déconnexion.

## Non-régression de l'existant

| Commande | Résultat |
|---|---|
| `python credit-service/src/test/e2e/credit_smoke.py` | Réussi : dépôt, isolation, décisions, doublons, persistance après redémarrage |
| `scripts/Test-Project.ps1` | Réussi : 21 vérifications navigateur, puis 4 de conservation des données après redémarrage |

## Archive ZIP

Extraite dans un dossier vierge, compilée, puis lancée avec un Keycloak et un Kafka neufs : les 13 tests et les 3 contrôles complémentaires ont réussi, sans erreur dans les journaux des services. Un premier essai avait échoué au test 12 à cause d'un sélecteur ambigu du test, corrigé ; la base contenait bien deux notifications et non des doublons.

## Erreurs constatées et corrigées

- `main` ne se construisait plus : deux dépendances sans version dans `pom.xml` et un `SecurityConfig` de `customer-service` sans `package` ni `import`. Cette configuration est maintenant limitée à ses deux préfixes, sinon elle entrerait en conflit avec `security-common`. Aucune route n'existe encore derrière ces préfixes.
- `mcp-server` journalisait un faux `Access Denied` à la fin des flux MCP. Zéro erreur après correction.
- `Test-Credit.ps1` ne démarrait pas Angular dans une console cachée.
- `test-secure-ui.cjs` lisait l'état du menu mobile avant sa fermeture. Le test attend désormais jusqu'à 3 s ; l'interface était correcte. Il cherchait aussi un bouton « Clôturer » que l'interface nomme « Supprimer ».
- Menu Angular mal réparti sur téléphone.

## Défaut mineur connu

Dans la plateforme de gestion, le détail d'un compte clôturé affiche « Service clients indisponible » : l'API ne renvoie plus le propriétaire d'un compte clôturé (404). Aucune donnée n'est perdue.

## Non vérifié

Bot Telegram réel, bot Discord réel, fournisseur OpenAI réel, MySQL, Spring Batch, Kafka Streams.

---

# Historique : plateforme de gestion

# Bilan de validation — 9 décembre 2026

## Compilation et tests Maven exécutés avant l'ajout de la plateforme

Commande depuis la racine : `./mvnw.cmd -B -ntp verify`, avec Java 21 et les services préalablement arrêtés.

Résultat : **BUILD SUCCESS pour le parent et les six microservices**, avec génération des six JAR exécutables. Les rapports Surefire donnent **30 tests, 0 échec, 0 erreur, 0 ignoré**.

| Module | Tests exécutés | Vérifications principales |
|---|---:|---|
| customer-service | 5 | Contexte Spring, CRUD HTTP/JPA, validation, unicité, OpenAPI, règle de doublon |
| ebank-service | 8 | CRUD comptes, crédits/débits, rollback métier, validation, douze crédits concurrents, véritable Feign HTTP, timeout, 404 et circuit OPEN |
| discovery-service | 1 | Tableau de bord et registre Eureka sur un vrai serveur HTTP de test |
| gateway-service | 1 | Routage HTTP des trois services par noms et LoadBalancer |
| mcp-server | 3 | Client MCP réel : initialisation, découverte et appel des cinq outils ; absence de données inventées lors d'un 404 ou d'une panne |
| ai-agent-service | 12 | API sans clé, intentions français/anglais, contexte manquant, panne, boucle Spring AI d'appel d'outil, configuration et polling HTTP simulé des bots, exclusion des anciens messages Telegram après un premier polling en échec |
| **Total** | **30** | **Tous réussis** |

La dernière vérification complète, exécutée le 9 décembre 2026, est enregistrée localement dans `.cache/final-verify.log`. Elle inclut les corrections Telegram et de reconnexion MCP, ainsi que le test de reprise du polling Telegram : un premier appel HTTP en échec ne provoque pas de réponse aux anciens messages ; le bot traite ensuite les nouveaux messages et avance son offset sans les rejouer.

Les rapports détaillés se trouvent dans `<module>/target/surefire-reports/`. Ces fichiers générés sont exclus de Git. Les tests du fournisseur OpenAI et des bots utilisent des réponses HTTP simulées, sans clé ni token réels.

## Ajout de la plateforme web

La plateforme est servie sur http://localhost:8888 et utilise les API réelles via la Gateway. Après son ajout, `./mvnw.cmd -B -ntp -pl gateway-service -am verify` a réussi avec **2 tests Gateway** : routage des trois services et distribution de la page HTML, du JavaScript, du CSS et du favicon. La trace est dans `.cache/platform-verify.log`. Les rapports Maven actuels totalisent donc **31 tests réussis** : les 30 de la vérification initiale, avec le test Gateway supplémentaire validé séparément.

Le scénario `npm run test:ui` a réussi avec **14 vérifications dans Chrome** : tableau de bord, création/modification/recherche de clients, email en doublon, création/filtrage/modification d'un compte et vérification du propriétaire, crédit/débit exacts, débit refusé sans modification de l'historique, validation du montant, historique et export CSV, assistant avec vrai MCP, pagination, service clients rendu indisponible puis rétabli côté navigateur, interface mobile et suppression confirmée des seules données de test.

Les captures ordinateur/téléphone et le rapport détaillé sont dans `.run/ui/`. Aucune erreur JavaScript n'a été détectée pendant ce scénario. Node.js et Playwright servent uniquement à ces tests : l'utilisation normale de la plateforme ne dépend pas de npm.

## Parcours sur les six applications réelles

Commandes exécutées :

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Start-Project.ps1
python -u scripts\smoke_test.py --resilience
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\Stop-Project.ps1
```

Résultat du 9 décembre 2026 : **18 vérifications HTTP réussies** :

1. Les cinq applications clientes sont enregistrées dans Eureka.
2. Les clients fictifs sont accessibles via Gateway.
3. La création de compte vérifie son propriétaire via Feign.
4. Crédit, débit et solde décimal exact fonctionnent.
5. Les refus de montant/solde n'ajoutent pas d'opérations.
6. Le propriétaire est obtenu via OpenFeign et Eureka.
7. L'agent appelle réellement MCP pour `getAllCustomers`.
8. L'agent appelle réellement MCP pour `getCustomerById`.
9. L'agent appelle réellement MCP pour `getCustomerAccounts`.
10. L'agent appelle réellement MCP pour `getAccountBalance`.
11. L'agent appelle réellement MCP pour `getAccountOperations`.
12. Sans contexte de compte, l'agent demande l'identifiant.
13. Après arrêt de Customer-Service, le circuit s'ouvre et le fallback retourne un client nul et un statut explicite.
14. Le solde reste disponible pendant la panne.
15. L'agent signale l'indisponibilité des clients.
16. Les appels reprennent après redémarrage de Customer-Service.
17. Le circuit se referme après les deux succès requis.
18. Le compte temporaire créé pour le test est supprimé.

Le rapport JSON de cette exécution se trouve dans `.run/smoke-results.json`. Le test s'est exécuté en profil demo H2 et mode AI demo. Les processus lancés pour la validation ont ensuite été arrêtés.

La première tentative a détecté un HTTP 503 sur `/chat` : la Gateway connaissait les services clients et bancaire, mais son cache de découverte ne contenait pas encore l'agent. Le script attend désormais les trois routes avant de créer les données de test. Il utilise GET `/chat` avec le statut attendu 405 pour vérifier la présence de l'agent sans appeler le modèle ni MCP. Après cette correction, le scénario complet a réussi.

## Autres vérifications

- Syntaxe des trois scripts PowerShell validée avec le parseur PowerShell.
- Collection Postman analysée comme JSON : 35 requêtes, variables et assertions intégrées.
- README et guide de soutenance enregistrés en UTF-8 ; liens de fichiers locaux contrôlés.
- `git diff --check` sans erreur d'espaces.
- Exclusion Git de `.env`, `.cache`, `.run` et `target` vérifiée.

## Tests externes restant à effectuer avec la configuration personnelle

| Vérification | État précis |
|---|---|
| Connexion à votre serveur MySQL et persistance entre redémarrages | Configuration et SQL fournis ; non exécutée avec vos identifiants. H2 utilisé pour les tests. |
| Appel au vrai fournisseur OpenAI | Non exécuté, aucune clé réelle fournie. Le cycle d'appel d'outil Spring AI a été testé avec réponses HTTP simulées. |
| Réception/envoi vers un vrai compte Telegram | Non exécuté sans token et chat configurés. Polling, filtrage et transmission au ChatService testés par HTTP simulé. |
| Réception/envoi vers un vrai salon Discord | Non exécuté sans token et salon configurés. Commandes, exclusion des bots et désactivation des mentions testées par HTTP simulé. |
| Exécution native de la collection dans Postman/Newman | Tentative Newman bloquée : npm hors ligne, paquet absent du cache (ENOTCACHED). Aucun succès Newman revendiqué. |
| Analyse des vidéos du professeur | URLs inaccessibles dans l'outil ; seules les consignes écrites ont servi de référence. |

## Git

Les étapes sont annoncées à l'étudiant avec un message de commit après validation. Les commits déjà présents sont conservés, sans réécriture ni reconstitution artificielle. Aucun push GitHub n'a été exécuté.
