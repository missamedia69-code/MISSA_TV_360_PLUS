# Mesurer avant / après (section 7 du rapport d'audit)

Toutes les actions A1 → A13 ont été appliquées en aveugle côté mesure : le rapport est
statique et ce dépôt n'a ni émulateur ni appareil. **Les chiffres doivent être relevés sur
un vrai téléphone ou une vraie Android TV**, sinon on ne saura pas si les gains sont réels.

## Règle d'or

Mesurer **deux fois le même appareil**, dans les mêmes conditions, avec **l'APK release**
(jamais le debug : une application debuggable tourne sans les optimisations d'ART, donc
plus lentement — c'est tout l'objet de A1).

## Installer les deux versions

Le paquet de la variante release est `com.missatv.app.prerelease`.

```bash
# 1. AVANT : le code tel qu'il était au commit de référence 97a4869
git worktree add ../MISSA_AVANT 97a4869
cd ../MISSA_AVANT && ./gradlew :app:assemblePrereleaseRelease
adb install -r app/build/outputs/apk/prerelease/release/app-prerelease-release.apk
# -> mesurer, noter les chiffres, puis désinstaller
adb uninstall com.missatv.app.prerelease

# 2. APRÈS : la branche courante
cd ../MISSA_TV_360_PLUS && ./gradlew :app:assemblePrereleaseRelease
adb install -r app/build/outputs/apk/prerelease/release/app-prerelease-release.apk
# -> mesurer les mêmes choses
```

Les APK sont aussi publiés par la CI (`missa-tv-360-prerelease-release`), conservés 7 jours.

## Les quatre mesures

### 1. Démarrage à froid

```bash
adb shell am force-stop com.missatv.app.prerelease
adb shell am start -W -n com.missatv.app.prerelease/com.lagradost.cloudstream3.ui.account.AccountSelectActivity2
```

→ relever `TotalTime` (ms). Refaire **3 fois** et garder la médiane : la première mesure
est toujours faussée par le chargement des bibliothèques.

### 2. Fluidité au défilement

Ouvrir l'accueil, puis **défiler lentement sur toute la page** (et recommencer dans
Films, Musiques, Enfants) :

```bash
adb shell dumpsys gfxinfo com.missatv.app.prerelease reset   # avant de défiler
# ... défiler ...
adb shell dumpsys gfxinfo com.missatv.app.prerelease
```

→ relever **Janky frames** (le pourcentage) et le nombre d'images à plus de 8 ms.

### 3. Freezes (le vrai symptôme : l'image qui se fige)

```bash
adb logcat | grep -E "Skipped [0-9]+ frames|Davey|ANR|Slow "
```

→ compter les `Skipped … frames` pendant 2 minutes d'usage. **C'est la mesure la plus
parlante** : les actions A2, A3, A4 et A5 visent précisément à les faire disparaître.

### 4. Mémoire

```bash
adb shell dumpsys meminfo com.missatv.app.prerelease
```

→ relever `TOTAL PSS` après avoir parcouru les 9 univers (les catalogues Radio, Musique et
Enfants sont les plus gros).

### 5. Taille de l'APK

```bash
ls -l app/build/outputs/apk/prerelease/release/*.apk
```

→ A5 (catalogues sortis de `rebuild_preference`) et A8 (R8 activé) doivent la faire baisser.

## Tableau à remplir

| Mesure | Avant (97a4869) | Après (branche) | Ce qui doit bouger |
|---|---|---|---|
| Démarrage à froid — `TotalTime` (ms) | | | A6 (plus de refresh réseau forcé) |
| `Skipped frames` sur 2 min d'usage | | | A2, A3, A4, A5 |
| Janky frames (%) au défilement | | | A3, A4, A7 |
| `TOTAL PSS` après les 9 univers (Mo) | | | A5, A7 |
| Taille de l'APK release (Mo) | | | A5, A8 |

## Ce qui peut ne rien changer (et pourquoi)

- **A1, A9, A10, A11, A12** ne sont pas des optimisations de vitesse : sécurité,
  sauvegarde, permissions et économiseur de données. Ils ne doivent rien bouger dans ce
  tableau, à part la taille de l'APK pour A9/A11 (négligeable).
- **A8 (R8)** peut rendre l'apparemment *légèrement* plus lente au premier lancement
  (le code est réorganisé) mais réduit nettement la taille. Si une extension se met à
  planter, c'est A8 : dire quelle extension et `adb logcat` le message d'erreur.

## Mode « appareil léger » (TV et box 512 Mo / 1 Go)

`MissaDeviceProfile.isLowRam()` est vrai quand Android signale un appareil à faible
mémoire, quand le tas autorisé à l'application est de 96 Mo ou moins, ou quand l'appareil a
moins de 1,3 Go de RAM au total. Dans ce cas :

| Poste | Normal | Appareil léger |
|---|---|---|
| Animations (sélecteur, cartes, scintillement, carrousel) | oui | non |
| Images | 32 bits, fondu 200 ms | 16 bits (RGB 565) pour les images opaques, sans fondu |
| Catalogues Radio / Musique / Enfants / Podcasts au démarrage | en parallèle | l'un après l'autre, 6 s après l'ouverture |
| Moteur YouTube préchauffé au démarrage | oui | non (à la première recherche) |
| Requêtes simultanées (extensions, recherche, radio, podcasts) | 5–6 / 4 | 2–3 / 2 |
| Fiches détaillées chargées (enrichissement) | 6 + 24 | 3 + 16 |
| Lecteur vidéo | qualité libre, 30 s de vidéo déjà vue gardée | 720p au plus, rien de gardé derrière, 15–30 s d'avance, 16 Mo |

Rappel : **toujours tester l'APK release** sur ces appareils. L'APK debug de la CI tourne
sans les optimisations d'ART et rame beaucoup plus sur une petite TV.

---

# MISSA X TV (`missax/`) — mesures de l'APK release 1.0.0 (étape 8)

Objectifs : cahier des charges MISSA X TV, section 15. Mesures du 4 décembre 2026, APK
release signé (`missax-release.apk`), sur l'émulateur Android TV 720p (API 36, 4 cœurs,
2 Go) et un Samsung Galaxy S22 Ultra (Android 16, 1440×3088, 120 Hz).
**Aucune box 1 Go n'était disponible** : les chiffres « box » restent à relever (section 22.6).

| Objectif | Cible | Émulateur TV | Téléphone | État |
|---|---|---|---|---|
| Démarrage à froid jusqu'à l'accueil | < 1,5 s | 1,0 – 1,2 s (après les correctifs ; 2,7 – 3,0 s avant) | 0,2 – 0,3 s | atteint (à vérifier sur box) |
| Images sautées en défilant l'accueil | 0 sur box 1 Go | fil principal ~2 ms/image ; le GPU émulé (~180 ms/image) fait sauter des images | fil principal ~2 ms, GPU ~21 ms/image à 1440p (dégradés, héros) | à mesurer sur box |
| Zapping (image de la chaîne suivante) | < 2 s | 2,6 – 8,3 s | — | non atteint : temps réseau des sources (voir plus bas) |
| Taille de l'APK universel | < 35 Mo | 24,5 Mo | | atteint |
| Mémoire (PSS) après tous les univers | < 250 Mo | 260 Mo juste après le parcours, 216 Mo quelques secondes plus tard | | limite |

## Ce qui a été corrigé pendant les mesures
- **Démarrage** : extensions, 11 600 chaînes, guide, YouTube et podcasts chargés *après* la
  première image (l'accueil ne lit que le catalogue et les univers en cache) ; Conscrypt
  seulement avant Android 10.
- **Reclassement des univers** : pendant une actualisation du catalogue, l'accueil gardait
  son cache mais tous les univers étaient reclassés à chaque envoi partiel (1 à 3 s de calcul
  et 40 Mo de mémoire à chaque fois, pendant 40 s). Désormais : affichage progressif seulement
  quand rien n'est en cache, et reclassement seulement si les listes ont vraiment changé.
- **Zapping** : le lecteur démarre dès 1 s d'image en mémoire (2,5 s par défaut).
- **Mémoire** : cache d'images en mémoire borné à 48 Mo (24 Mo en mode appareil léger) ;
  avec `largeHeap`, Coil l'aurait laissé grossir vers 100 Mo.
- **Liste des chaînes** : 3 Mo, téléchargement autorisé jusqu'à 90 s (20 s ne suffisaient pas
  sur l'émulateur : la liste n'était jamais mise à jour).

## Zapping : où passe le temps
Le journal `MissaXZap` donne le temps entre la demande de chaîne et la première image
(nom de la chaîne seulement, jamais l'adresse du flux). Sur l'émulateur, l'essentiel est le
temps de réponse des serveurs des chaînes (liste de lecture HLS puis premier segment) ;
plusieurs chaînes du début de la liste sont en panne chez leur source (403, 404, connexion
refusée). À refaire sur une vraie box en Wi-Fi.

```bash
adb logcat -s MissaXZap        # puis CH+ / CH- dans le lecteur
```

## Refaire les mesures
```bash
adb shell am force-stop com.missax.tv
adb shell am start -W -n com.missax.tv/com.missax.XActivity      # TotalTime, 5 fois
adb shell dumpsys gfxinfo com.missax.tv reset                     # puis défiler l'accueil
adb shell dumpsys gfxinfo com.missax.tv                           # Janky frames, percentiles
adb shell dumpsys meminfo com.missax.tv | grep "TOTAL PSS"        # après tous les univers
```

## MISSA X TV — après la refonte « sans pastilles » (étape b, décembre 2026)

Émulateur Android TV 720p (API 36), APK release 1.0.0, seul émulateur lancé.

| Mesure | Valeur |
|---|---|
| Démarrage à froid (5 essais) | 467 – 507 ms |
| Mémoire (PSS) juste après le parcours des 11 univers | 272 Mo |
| Mémoire (PSS) 20 s plus tard | 242 Mo |
| Zap TV Direct (aperçu, CRTV News / ACN TV) | 3,7 – 9,9 s (selon le réseau) |

Avec un deuxième émulateur (téléphone) lancé en même temps, les mesures montent à 2,9 – 4,9 s
et 335 Mo : ne pas mesurer avec deux émulateurs ouverts.

## MISSA X TV — gestionnaire d'extensions (étape c, décembre 2026)

Émulateur Android TV 720p (API 36), APK release, émulateur redémarré à froid avant la mesure.

| Mesure | Valeur |
|---|---|
| Démarrage à froid, premier lancement (5 essais) | 456 – 583 ms |
| Démarrage à froid, extensions déjà installées | 570 – 630 ms (1 135 ms au 1er essai) |
| Mémoire (PSS) juste après le parcours des 11 univers | 281 Mo |

Après 4 h d'émulateur (mémoire en swap, charge 3,5), les mêmes mesures montaient à
1,2 – 2,4 s : redémarrer l'émulateur avant de mesurer.

## MISSA X TV — couleur du thème (étape d, décembre 2026)

Même émulateur, APK release. L'essai de cet émulateur est terminé : l'appli s'ouvre sur
l'écran de blocage (QR code de paiement dessiné au démarrage).

| Mesure | Valeur |
|---|---|
| Démarrage à froid sur l'écran de blocage (5 essais) | 803 – 1 018 ms |

Le changement de couleur est immédiat (aucun redémarrage) ; captures :
`captures/theme_jaune_tv.png`, `theme_rouge_tv.png`, `theme_choix_tv.png`.

## MISSA X TV — univers Sports, deux onglets (étape e, décembre 2026)

Même émulateur, APK release (écran de blocage au démarrage : essai terminé).

| Mesure | Valeur |
|---|---|
| Démarrage à froid sur l'écran de blocage (5 essais) | 862 – 1 130 ms |
| Mémoire (PSS) après le parcours des 11 univers | 311 Mo |
| Premier affichage des matchs (8 jours, 4 sports) | ≈ 20 s sur l'émulateur, ensuite immédiat (cache) |

Scores rafraîchis toutes les 60 s seulement quand l'écran Sports est affiché (aujourd'hui
uniquement). Captures : `captures/sports_matchs_tv.png`, `sports_ou_regarder_tv.png`,
`sports_diffusions_tv.png`.

## MISSA X TV — logos et icônes fournis (étape f, décembre 2026)

Même émulateur (en route depuis plusieurs heures, lent), APK release, écran de blocage.

| Mesure | Valeur |
|---|---|
| Démarrage à froid sur l'écran de blocage (5 essais) | 1 166 – 1 218 ms (1 992 ms une fois) |
| Poids de l'APK | 25,1 Mo (+0,6 Mo d'images) |

Émulateur ralenti (les commandes adb mettaient plusieurs minutes) : à remesurer après un
redémarrage à froid. Captures : `captures/logo_accueil_tv.png`, `banniere_lanceur_tv.png`,
`logo_a_propos_tv.png`, `logo_blocage_tv.png`.

## MISSA X TV — logo toujours visible (étape g, décembre 2026)

Émulateur redémarré à froid, APK release, écran de blocage au démarrage.

| Mesure | Valeur |
|---|---|
| Démarrage à froid (5 essais) | 506 – 639 ms |
| Mémoire (PSS) après le parcours | 406 Mo (extensions chargées, fenêtre d'une extension tierce ouverte) |

Logo MX : 36 dp dans l'en-tête TV/tablette, 28 dp sur téléphone, jamais focalisable,
présent en haut de l'accueil et de chaque univers (l'en-tête ne se masque pas).

## MISSA X TV — bannières publicitaires du carrousel (étape h, décembre 2026)

Même émulateur (1 h après le redémarrage à froid), APK release, écran de blocage.

| Mesure | Valeur |
|---|---|
| Démarrage à froid (5 essais) | 877 – 1 576 ms |
| Mémoire (PSS) après le parcours | 507 Mo (extensions chargées, fenêtres d'extensions tierces) |

Les bannières ne s'affichent que dans l'accueil et les univers listés, 2 au plus ; aucune
requête au démarrage (chargées à l'ouverture d'un univers, cache 5 min). Le serveur de
production ne sert pas encore `/api/promos` (`not_found`) : aucune bannière, sans erreur.
Testé avec deux bannières factices (retirées) : captures `captures/pub_banniere_texte_tv.png`,
`pub_banniere_image_tv.png`, `pub_action_abonnement_tv.png`.

Icône de Noël vérifiée : l'émulateur est passé au 5 décembre, l'appli mise en arrière-plan
active `LanceurNoel` (`captures/banniere_lanceur_noel_tv.png`).

À surveiller (étape k) : la mémoire monte avec le temps sur l'émulateur (281 → 507 Mo).

## MISSA X TV — chargement, langue, coordonnées (étape i, décembre 2026)

Même émulateur, APK release ; données de l'appli effacées pour rejouer la première ouverture.

| Mesure | Valeur |
|---|---|
| Démarrage à froid jusqu'à l'image de chargement (5 essais) | 537 – 663 ms |
| Ouvertures suivantes : passage à l'accueil | dès que l'accueil est prêt (0,7 s au moins, 3 s au plus) |
| Mémoire (PSS) après le parcours | 300 Mo |

Première ouverture vérifiée à la télécommande : image + « Chargement des extensions… 12/39 »,
« Continuer », langue (English présélectionné sur un émulateur en anglais, passage immédiat
en français), « Restons en contact » (case obligatoire, numéro vérifié selon le pays, QR code
sur TV), « Plus tard », puis l'accueil en 3 étapes. Captures `captures/demarrage_*.png`.
Non envoyé pour de vrai : le serveur de production ne sert pas encore `/api/contact`
(`not_found`) ni la page `/contact-appareil` ; la saisie serait gardée et renvoyée plus tard.
Android 12+ : écran de démarrage système sans icône, fond `#0B0F17`.

## Étape k — Android 6 et box 1 Go (décembre 2026)

Audit du code (Android 6 = API 23) et `lintRelease` : **aucune erreur `NewApi`** (aucun appel
qui planterait sur Android 6) ; 4 avertissements `InlinedApi` sans danger (codes de touches
diagonales copiés dans le code, émulateur de jeux). Corrigé :

- Android 6 à 7.0 : racines Let's Encrypt (ISRG Root X1/X2) ajoutées au client HTTP partagé
  (`ExtraRoots`), sinon tout site en Let's Encrypt échoue (extensions, logos, radios, flux).
- Mode léger (box ≤ 1,3 Go, détecté tout seul) : tampon vidéo 30 s et 24 Mo au plus (50 s
  avant), images sans transparence en RGB_565, 4 requêtes à la fois au lieu de 12 (catalogue)
  et 8 (recherche), YouTube et podcasts démarrés 20 s après l'accueil ou à l'ouverture d'un univers.
- Logos décodés à ~300 px de haut au plus (le logo du coin pesait 2,3 Mo décodé, 2,5 Mo à Noël).

| Mesure (émulateur TV 720p, API 36, 2 Go, après redémarrage) | Résultat |
|---|---|
| Démarrage à froid jusqu'à l'image de chargement | 0,94 – 1,10 s (émulateur en échange mémoire : 460 Mo de swap) |
| Mémoire (PSS) après les 11 univers, mode normal | 467 Mo (507 Mo avant) |

Le démarrage plus lent qu'à l'étape i (0,54 – 0,66 s) a été mesuré sur un émulateur saturé
(swap) ; rien ne change avant la première image. À remesurer sur une vraie box.
Non testé : Android 6 réel (pas d'image système API 23 sur le PC) et le mode léger sur box 1 Go.
