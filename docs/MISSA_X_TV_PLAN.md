# MISSA X TV — plan de construction

Étude du code de MISSA TV 360 PLUS 4.9.8 (décembre 2026) et des 38 extensions réellement
installées par `extensions/config.json`. Objectif : une nouvelle application, séparée,
plus légère et plus rapide, qui lit les mêmes extensions sans changement.

## 1. Le contrat avec les extensions (mesuré, pas supposé)

Les 38 fichiers `.cs3` ont été téléchargés et leur code compilé (`classes.dex`) analysé.
Voici **tout** ce qu'elles appellent en dehors d'elles-mêmes.

### Dans le module `library` (repris tel quel)
`MainAPI`, `TvType`, `ExtractorLink`, `ExtractorApi`, `LoadResponse` et ses variantes,
`SearchResponse` et ses variantes, `Episode`, `Score`, `Actor`, `SubtitleFile`,
`Qualities`, `M3u8Helper`, `JsUnpacker`, `AppUtils.toJson`, `api.Log`, `ParCollections`,
`WebViewResolver`, `TmdbProvider`, une dizaine d'extracteurs (`Voe`, `DoodLa`,
`VidHidePro`, `FilemoonV2`, `StreamWish`, `VidStack`, `Vidmoly`, `Uqload`, `LuluStream`,
`GDMirrorbot`).

### Dans l'application (à recréer **à l'identique**, même paquet, mêmes noms)
| Élément | Utilisé par |
|---|---|
| `MainActivityKt.getApp()` (client HTTP NiceHttp) | 37 / 38 |
| `plugins.Plugin` (constructeur, `resources`) | 37 / 38 |
| `CommonActivity.activity`, `showToast` | 14 |
| `CloudStreamApp.context`, `CloudStreamApp.setKey` | 10 |
| `utils.DataStore.getSharedPrefs` | 10 |
| `MainActivity.reloadHomeEvent` + `utils.Event.invoke` | 7 |
| `network.CloudflareKiller` | 5 |
| `utils.UiText.asString` | 1 |
| `syncproviders.AccountManager.simklApi`, `SyncRepo`, `SyncAPI` | 1 (CineStream) |

Soit une quinzaine de symboles : le reste de l'application (≈ 100 000 lignes) peut être
réécrit librement dans un autre paquet.

### Bibliothèques que les extensions utilisent directement (à garder)
OkHttp / NiceHttp (37), Jackson (29), kotlinx.serialization (28), kotlinx.coroutines,
org.json (23), **AppCompat / Fragment / Material / RecyclerView** (15 : écrans de réglages
des extensions), Jsoup (15), WebView (7), Rhino (5), Gson (2).

**Inutilisées par les extensions** : fuzzywuzzy, ksoup, zipline, conscrypt, torrent.

## 2. Ce que fait l'application actuelle (à garder)

- Chargement des extensions : `PluginManager` (PathClassLoader sur les `.cs3`),
  `RepositoryManager`, synchronisation avec `extensions/config.json` toutes les 15 min.
- 11 univers alimentés par la « récolte » des pages d'accueil de toutes les extensions,
  dédupliquée et classée (`MediaUniverseViewModel`, `MediaUniverseClassifier`).
- Musique, Enfants, Documentaires : YouTube via NewPipeExtractor (**à garder**).
- Radio : annuaire Radio Browser (51 000 stations) + service Media3.
- TV en direct : `tv/chaines.m3u` (≈ 11 600 chaînes, iptv-org) ; l'en-tête contient déjà
  une adresse de guide des programmes (`x-tvg-url`) **jamais utilisée** par l'appli.
- Lecteur : Media3 + décodeurs FFmpeg (nextlib), sous-titres, PiP, Chromecast,
  basculement automatique de source (`MissaSourceFallback`, déjà présent).
- Serveur `missatv.pages.dev/api` : licence (essai 24 h, SebPay), annonces, plantages,
  appareils, version, support. Identifiant appareil = ANDROID_ID haché.
- Déjà présents : recherche vocale, chaînes Android TV (`TvChannelUtils`), profils.

## 3. Ce qui ralentit l'application actuelle

1. **R8 impossible à activer** : la règle `-keep class com.lagradost.cloudstream3.** { public *; }`
   protège toute l'application, puisqu'elle vit dans le même paquet que l'API des
   extensions. → Dans MISSA X TV, le code de l'appli vit dans `com.missax.*` : R8 élague
   et optimise tout, sauf la quinzaine de symboles du contrat.
2. **Deux systèmes d'affichage** (XML : 183 écrans + Compose) et du code en double
   (anciens réglages, ancien accueil CloudStream encore référencé).
3. **Fichiers géants** : `MainActivity` 3 300 lignes, moteur des univers 3 250 lignes,
   lecteur 2 900 + 2 100 lignes.
4. **5 gestionnaires de lecture audio** séparés (radio, musique, enfants, docs, podcasts).
5. **Stockage** des catalogues et de l'historique en JSON dans les SharedPreferences.
6. 80 dossiers de langues, 8 thèmes, synchronisations AniList / MAL / Kitsu / Simkl,
   torrent, ksoup, zipline, fuzzywuzzy.
7. 15 appels `GlobalScope` / `runBlocking`.

## 4. Architecture de MISSA X TV

```
:library          inchangé (API des extensions)
:xcompat          les ~15 symboles du contrat, en com.lagradost.cloudstream3 (fins, sans UI)
:app (com.missax) tout le reste, 100 % Compose, une seule activité
   core/plugins   chargement des .cs3, dépôts, config.json
   core/catalog   récolte → déduplication → univers, stockés en base Room
   core/player    UN seul moteur Media3 (vidéo, direct, radio, musique, podcasts)
                  dans un MediaSessionService ; mini-lecteur commun
   core/licence   client de missatv.pages.dev/api (même serveur, mêmes comptes)
   core/youtube   NewPipe
   ui/            accueil, univers, fiche, recherche, lecteur, TV en direct,
                  radio, téléchargements, réglages (un seul écran), profils
```

- Identifiant `com.missax.tv` : s'installe à côté de MISSA TV 360 PLUS.
- R8 + élagage des ressources actifs, profil de démarrage (Baseline Profile).
- 2 langues (FR, EN), 2 thèmes (sombre, AMOLED).
- Jeux Neo Geo : hors de l'appli de base (module téléchargé plus tard).

## 5. Nouveautés prévues
- Zapping TV : haut / bas = chaîne suivante / précédente, bandeau d'info, numéro de chaîne.
- Guide des programmes (EPG) à partir du `x-tvg-url` de la liste.
- Recherche unique sur tout (films, séries, chaînes, radios, musique).
- Démarrage instantané depuis la base, mise à jour en arrière-plan.

## 6. Étapes
1. Noyau : extensions, accueil, recherche, fiche, lecteur unique, TV en direct + zapping → APK.
2. Radio, musique, podcasts, favoris, historique, téléchargements, réglages → APK.
3. Licence / SebPay, enfants + PIN, sports, EPG, chaînes Android TV, jeux → APK.

## 7. Précisions (à respecter aussi)

### L'esprit
« La Ferrari » : MISSA X TV doit être nettement plus rapide, plus légère et plus fiable que
MISSA TV 360 PLUS, sur téléphone, tablette **et** Android TV (télécommande d'abord).
Ce n'est pas une copie nettoyée : c'est une réécriture complète, qui reprend la logique de
l'ancienne appli mais pas son code d'interface.

### À garder obligatoirement
- Les 11 univers : Films & Mangas, Séries, Documentaires, Courts métrages, Enfants (PIN),
  TV en direct, Sports, Musiques, Podcasts, Radio, Jeux (module à part).
- NewPipeExtractor (YouTube pour Musique, Enfants, Documentaires).
- AppCompat, Fragment, Material, RecyclerView, WebView, Jsoup, Jackson, Gson, Rhino,
  org.json, kotlinx.serialization, NiceHttp/OkHttp : utilisés directement par les extensions.
- Un minimum de Simkl (`AccountManager.simklApi`, `SyncRepo`, `SyncAPI`) pour CineStream.
- Mode **appareil léger** (`MissaDeviceProfile` : moins de 1,3 Go de RAM → pas d'animation,
  images 16 bits, moins de requêtes, lecteur limité à 720p) et mode **économie de données**.
- Synchronisation des extensions avec `extensions/config.json` (toutes les 15 min), code
  administrateur pour les réglages des extensions, export de la configuration, option
  « ne plus synchroniser les extensions sur cet appareil ».
- Liste `tv/chaines.m3u` rangée dans l'APK (fonctionne hors connexion) puis remplacée par
  la version GitHub ; logos SVG.
- Serveur `missatv.pages.dev/api` : `/licence` (essai 24 h, SebPay, 3 jours hors connexion),
  `/ping`, `/announcement`, `/crash`, `/version` (mise à jour intégrée de l'appli),
  `/devices`, `/support`, rappel de mise à jour. Identifiant appareil = ANDROID_ID haché,
  calculé comme dans `MissaLicence.deviceId`.
- Profils avec PIN, reprise de lecture, favoris, historique, téléchargements, sous-titres,
  Chromecast, PiP, basculement automatique de source, recherche vocale, chaînes Android TV.

### À retirer
AniList, MyAnimeList, Kitsu (et Simkl hormis le minimum ci-dessus), torrent, ksoup,
zipline, fuzzywuzzy, fichiers « filler » d'animés, 78 des 80 langues, 6 des 8 thèmes,
ancien accueil CloudStream, anciens écrans de réglages en double.

### Points à vérifier
- L'extension **« Aia2tv 2 »** (dépôt 3rabi) n'a pas pu être analysée : son adresse contient
  une espace. Encoder l'URL (`%20`) au téléchargement, puis vérifier qu'elle n'utilise rien
  d'autre que le contrat de la section 1.
- Relancer cette analyse des extensions (lecture des `classes.dex`) à chaque changement de
  `extensions/config.json`.

### Règles de travail
- Ne pas toucher à MISSA TV 360 PLUS : MISSA X TV est un projet à part dans le même dépôt
  (dossier ou module séparé), sur une branche `claude/...`.
- Signature : clé propre à MISSA X TV, toujours la même, pour que les mises à jour
  s'installent par-dessus.
- Livrer un APK à la fin de chaque étape. Tester l'APK **release** (le debug est beaucoup
  plus lent), si possible sur un vrai téléphone et une vraie box TV via ADB.
