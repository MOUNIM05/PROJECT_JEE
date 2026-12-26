# Utiliser Ebank

## Ouvrir son espace

Lancer `scripts/Start-Project.ps1`, puis ouvrir http://localhost:8888. Au premier lancement, choisir son nom, son email et un mot de passe d'au moins 12 caractères. Ce compte devient le premier administrateur. Aucun utilisateur, client, compte ou solde n'est préchargé dans le profil local.

Les lancements suivants demandent une connexion. Les données restent conservées après arrêt/redémarrage. Le bouton de déconnexion ferme la session. Le bouton portant vos initiales permet de changer votre mot de passe.

## Clients et comptes

1. Ajouter un client avec son nom et son email.
2. Ouvrir un compte en choisissant ce client et le type courant ou épargne. Le service bancaire vérifie son propriétaire auprès du service clients.
3. Consulter les détails du compte : solde, propriétaire, opérations, références et auteurs.
4. Rechercher par nom, email ou identifiant. Filtrer les comptes par client, type et état actif/clôturé.

Les clients peuvent être archivés puis réactivés. L'interface demande de clôturer leurs comptes actifs avant archivage. Un compte ne peut être clôturé qu'à solde nul ; son historique n'est pas supprimé.

## Écritures et virements

**Nouvelle opération** enregistre un crédit ou un débit, avec montant en MAD et libellé. Un débit supérieur au solde disponible est refusé sans modifier l'historique. Deux décimales maximum sont acceptées.

**Virement** déplace un montant entre deux comptes actifs du registre. Le débit et le crédit sont enregistrés ensemble, avec la même référence. Choisir deux comptes différents et un montant couvert par le solde source.

Les formulaires gèrent les clés d'idempotence : en cas de réponse réseau perdue, réessayer dans le même formulaire avec le même contenu réutilise la demande au lieu d'ajouter une seconde écriture. Vérifier l'historique avant d'ouvrir une nouvelle demande après une confirmation incertaine.

La page Opérations rassemble les vingt dernières opérations de chaque compte. Sélectionner un compte pour parcourir son historique complet par pages de dix. L'export CSV porte sur les lignes affichées et contient leurs références et auteurs.

## Équipe et journal

L'administrateur ouvre **Utilisateurs** pour créer des gestionnaires, lecteurs ou administrateurs. Un gestionnaire peut réaliser les opérations métier, un lecteur ne peut que consulter. Désactiver un utilisateur ou modifier ses droits ferme ses sessions existantes.

Le **Journal d'activité**, réservé aux administrateurs, réunit les 200 dernières écritures et les 200 derniers événements d'accès. Les comptes clôturés restent présents dans le journal financier.

## Assistant

Sélectionner un compte pour les questions de solde ou d'historique. Exemples : « Affiche la liste des clients », « Quels sont les comptes du client 1 ? », « Quel est le solde de ce compte ? ». Les réponses viennent des outils MCP, avec les identifiants et données enregistrés.

L'assistant local comprend ces intentions limitées sans fournisseur externe. Le mode OpenAI est facultatif et demande une clé configurée par l'administrateur système. L'assistant n'exécute aucune écriture.

## Téléphone et clavier

Le bouton de menu ouvre la navigation sur téléphone. Échap ferme les dialogues ; `/` place le curseur dans la recherche. Les champs et boutons disposent de libellés accessibles. Les erreurs sont affichées dans leur formulaire, avec la possibilité de corriger puis réessayer.

## Vérifier le projet

`scripts/Test-Project.ps1` démarre une installation isolée dans `.run/`, exécute les tests navigateur puis redémarre pour vérifier la persistance. Arrêter d'abord l'instance normale. Les tests nécessitent Node.js 20+ et Chrome/Edge ; l'utilisation normale de la plateforme ne dépend pas de npm.

Le stockage normal se trouve dans `.local/`. Les tests isolés n'y ajoutent aucun utilisateur de test.
