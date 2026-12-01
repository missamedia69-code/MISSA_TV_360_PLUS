# Univers TV en direct de MISSA TV

L'univers **TV en direct** de l'application affiche les chaînes du fichier
[`chaines.m3u`](chaines.m3u) de ce dossier.

## Comment l'application s'en sert

1. À **chaque démarrage**, elle demande `tv/chaines.m3u` à GitHub (branche `main`).
   Si le fichier n'a pas changé depuis la dernière fois, rien n'est téléchargé.
2. La liste est gardée sur l'appareil : l'univers fonctionne aussi hors connexion.
3. Au tout premier lancement, l'application affiche la copie de la liste rangée dans l'APK,
   le temps de télécharger la dernière version.
4. Dans l'univers, le bouton **« Mettre à jour la liste »** force une vérification.

**Changer les chaînes = modifier `chaines.m3u` sur `main`.** Aucune nouvelle version de
l'application n'est nécessaire : les utilisateurs voient la nouvelle liste au prochain
démarrage (GitHub peut mettre jusqu'à 5 minutes à servir la nouvelle version).

## Format du fichier

Un M3U classique, comme ceux des lecteurs IPTV :

```
#EXTM3U
#EXTINF:-1 tvg-id="CRTV.cm" tvg-logo="https://exemple.org/crtv.png" tvg-country="CM" group-title="Généraliste",CRTV
https://exemple.org/crtv/playlist.m3u8
```

| Élément | Rôle dans l'application |
|---|---|
| nom (après la virgule) | nom de la chaîne sous sa tuile |
| `tvg-logo` | logo de la tuile (sinon, les initiales de la chaîne) |
| `group-title` | onglet **Catégories** (plusieurs catégories : séparez-les par `;`) |
| `tvg-country` | onglet **Pays** (code ISO à 2 lettres : `CM`, `CI`, `SN`...) |
| `tvg-quality` | qualité mesurée : `HD` (720p et plus) ou `SD` (400p à 719p), affichée dans le menu de la chaîne |
| `http-referrer`, `http-user-agent` ou `#EXTVLCOPT:` | en-têtes envoyés au serveur de la chaîne |

Limites : 20 000 chaînes et 16 Mo au plus. Une liste qui ne contient aucune chaîne valide
est ignorée (l'application garde la précédente).

## Liste actuelle (1er décembre 2026)

L'ancienne liste a été **entièrement supprimée** et remplacée par la playlist publique
complète du projet [iptv-org](https://github.com/iptv-org/iptv) :
<https://iptv-org.github.io/iptv/index.m3u>, importée par `outils/importer_iptv_org.py`.

- **11 577 chaînes**, **181 pays** (les doublons d'adresse sont retirés).
- **Pays** (`tvg-country`) : d'après l'identifiant de la chaîne (`CRTV.cm` → `CM`), sinon le
  pays où iptv-org la range.
- **Catégories** (`group-title`) traduites en français ; une chaîne peut en avoir plusieurs.
  Les chaînes sans catégorie chez iptv-org sont rangées dans « Autres ».
- **Qualité** (`tvg-quality`) d'après la résolution annoncée par iptv-org (non mesurée).
- **Tri** : Cameroun, puis Afrique francophone, Haïti, Maghreb, France, Belgique, Suisse,
  Canada ; ensuite les autres pays par ordre alphabétique ; dans chaque pays, par
  catégorie puis par nom.

Pour reprendre la dernière version d'iptv-org : `python3 tv/outils/importer_iptv_org.py`
(attention : le fichier est écrasé, les ajouts manuels sont perdus).

Les flux n'ont pas été testés un par un : certains peuvent être hors ligne ou bloqués hors de
leur pays. Le workflow « Vérifier les chaînes TV » produit un rapport chaque lundi.

**N'ajoutez que des chaînes que vous avez le droit de diffuser** (flux publics officiels,
chaînes partenaires) : pas de bouquets payants piratés.
