# MISSA Admin (application native)

Application Android de l'administrateur de MISSA TV, branchée sur l'API d'administration du
site (`/api/admin/...`, mêmes données que la page /admin/).

- **Connexion** : mot de passe administrateur, vérifié auprès du serveur, gardé sur le téléphone
  (stockage privé de l'appli). Déconnexion dans « Plus ».
- **Accueil** : chiffres du jour, courbe des 30 derniers jours (téléchargements et
  installations), parc d'appareils (encore installée, sans nouvelles, désinstallée), abonnements,
  revenus, versions en circulation, protection des contenus.
- **Statistiques** : courbes sur 30 jours ou 48 heures, revenus par jour, heures de
  téléchargement, pays, provenance, modèles d'appareils, derniers téléchargements. Un doigt posé
  sur une courbe ou une barre affiche les chiffres.
- **Tickets** : demandes à traiter ou toutes, réponse par WhatsApp ou e-mail en un appui,
  « Marquer traité » / « Rouvrir ». Pastille du nombre de tickets ouverts sur l'onglet.
- **Plantages** : résumé sur 14 jours par type, liste, trace complète (copiable).
- **Plus** : annonce dans l'appli (publier, remplacer, arrêter), jours offerts à un appareil,
  export CSV des appareils dans « Téléchargements », page web, déconnexion.

Courbes et histogrammes dessinés par l'appli (LineChartView, BarChartView), sans bibliothèque.

Construction : workflow « Application MISSA Admin (APK) » (`.github/workflows/admin-app.yml`),
lancé à chaque changement de ce dossier. Lien privé de l'APK dans le résumé de l'exécution.
Signée avec la même clé que MISSA TV. Version : `versionCode` / `versionName` dans
`build.gradle.kts`.
