# MISSA Admin

Petite application Android pour l'administrateur : elle ouvre directement
https://missatv.pages.dev/admin/ en plein écran (mot de passe mémorisé si « Se souvenir » est
coché, bouton « Actualiser », écran « Pas de connexion », fichier CSV des appareils enregistré
dans « Téléchargements »).

Construction : workflow « Application MISSA Admin (APK) » (`.github/workflows/admin-app.yml`),
lancé à chaque changement de ce dossier ou à la main. Le lien privé de l'APK est dans le résumé
de l'exécution. Signée avec la même clé que MISSA TV.

Pour changer de version : `versionCode` / `versionName` dans `build.gradle.kts`.
