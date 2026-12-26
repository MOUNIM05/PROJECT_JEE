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
