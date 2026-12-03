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
