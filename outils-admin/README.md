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
  import et publication d'une configuration d'extensions (JSON exporté depuis MISSA TV),
  export CSV des appareils dans « Téléchargements », page web, déconnexion.

Pour publier une configuration d'extensions, exportez d'abord le JSON depuis **MISSA TV →
Paramètres → Extensions → menu ⋮ → Exporter la configuration**. Dans MISSA Admin, ouvrez
**Plus → Configuration des extensions**, sélectionnez le fichier, vérifiez le nombre d'extensions
et de dépôts, puis confirmez. Le serveur publie le fichier `extensions/config.json` sur GitHub ;
les appareils le récupèrent à leur prochaine synchronisation.

Prérequis serveur : le secret GitHub Actions `MISSA_GITHUB_CONFIG_TOKEN` doit être un jeton
*fine-grained* limité au dépôt MISSA TV avec **Contents: Read and write**. Le jeton est conservé
côté serveur et n'est jamais intégré à l'APK.

Courbes et histogrammes dessinés par l'appli (LineChartView, BarChartView), sans bibliothèque.

Construction : workflow « Application MISSA Admin (APK) » (`.github/workflows/admin-app.yml`),
lancé à chaque changement de ce dossier. Lien privé de l'APK dans le résumé de l'exécution.
Signée avec la même clé que MISSA TV. Version : `versionCode` / `versionName` dans
`build.gradle.kts`.
