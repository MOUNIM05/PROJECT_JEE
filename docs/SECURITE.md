# Accès, données et traçabilité

## Connexion

Le premier administrateur est choisi au premier lancement. L'opération est verrouillée en base : deux requêtes concurrentes ne peuvent pas créer deux premiers administrateurs. Ensuite, seuls les administrateurs connectés créent des utilisateurs.

Les mots de passe sont hachés par BCrypt (coût 12), avec au moins 12 caractères et au maximum 72 octets UTF-8. Les réponses des API ne contiennent jamais le hachage. Cinq échecs verrouillent le compte pendant cinq minutes. Un administrateur peut réinitialiser un accès. Le dernier administrateur actif reste protégé contre la désactivation et la rétrogradation.

Une session utilise un identifiant opaque en cookie HttpOnly/SameSite Strict et expire après 30 minutes d'inactivité. Elle est invalidée à la déconnexion. La version de sécurité de l'utilisateur est contrôlée avant chaque requête : changer son rôle, son statut ou son mot de passe ferme les sessions existantes. Un redémarrage de la Gateway demande une reconnexion ; les utilisateurs restent conservés en base.

## CSRF et services

`/auth/state` fournit un jeton CSRF lié à la session. L'interface l'ajoute aux demandes d'écriture, de connexion et de déconnexion. Le mécanisme WebFlux est celui de [Spring Security 6.5](https://docs.spring.io/spring-security/reference/6.5/reactive/exploits/csrf.html).

La Gateway transmet aux services métier un JWT RSA signé pour `ebank-services`, avec expiration à 30 secondes. Les services contrôlent signature, émetteur, audience et rôle via le [Resource Server Spring Security](https://docs.spring.io/spring-security/reference/6.5/servlet/oauth2/resource-server/jwt.html). Le navigateur ne reçoit ni clé privée ni JWT interservices. La Gateway retire les cookies et les en-têtes d'identité fournis par le client avant de transmettre la requête signée.

Les clients Feign et le transport MCP utilisent un secret distinct lu depuis le stockage local. Ce secret donne le rôle SERVICE, limité aux consultations et aux échanges MCP. Une tentative de crédit avec ce secret est refusée. Les ports métier sont donc protégés même si la Gateway est contournée.

La protection CSRF est active sur les sessions navigateur. Elle n'est pas utilisée sur les API internes stateless, qui exigent un justificatif explicite en en-tête et n'authentifient pas les cookies.

## Autorisations

ADMIN gère métier, utilisateurs et journaux. OPERATOR gère clients/comptes/écritures. VIEWER consulte et utilise l'assistant. Les boutons s'adaptent au rôle, mais les refus sont également appliqués sur le serveur.

## Journal financier

Chaque écriture conserve date, montant, type, compte, auteur, référence et libellé. Les écritures ne disposent d'aucun endpoint de suppression ou de modification. La clôture d'un compte à zéro conserve ses opérations ; un compte clôturé refuse de nouveaux mouvements. Les clients sont archivés plutôt que supprimés.

Une clé d'idempotence identifie les demandes de crédit/débit/virement. Le compte est verrouillé avant de vérifier et enregistrer la demande. Une relance identique ne change pas le solde. Un virement verrouille les deux comptes dans le même ordre et enregistre les deux écritures dans une transaction unique.

L'administration des utilisateurs et les connexions sont conservées dans un autre journal. Ce journal applicatif ne prétend pas empêcher un administrateur de base de données de modifier directement le stockage.

## Stockage et exploitation

Le profil local conserve trois bases SQL sur disque avec écriture synchrone des commits. Les sauvegardes H2 se font services arrêtés avec `Backup-Data.ps1`. Ne pas modifier ni effacer `.local/data` ou `.local/keys` pour réinitialiser l'application ; créer des sauvegardes et une procédure de récupération avant toute intervention.

Le profil MySQL sépare également identités, clients et comptes. La configuration est fournie, mais aucun serveur MySQL personnel n'a été utilisé pour la validation locale. L'évolution d'une base existante exige des migrations adaptées ; le `ddl-auto=update` actuel n'est pas une procédure de migration de production.

Le démarrage standard reste local. Avant un déploiement public : HTTPS, cookies Secure, code d'installation, cloisonnement réseau, secrets protégés, sauvegardes testées et revue de sécurité. La session actuelle est conservée dans une seule Gateway ; une architecture multi-instance demanderait un magasin de sessions partagé.

Les opérations concernent le registre de cette application. Une banque ou un prestataire externe doit être intégré avant de pouvoir exécuter des paiements bancaires externes.
