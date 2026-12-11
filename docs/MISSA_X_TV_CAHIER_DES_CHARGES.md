# MISSA X TV — cahier des charges détaillé

Ce document décrit **ce que l'utilisateur voit et peut faire**, écran par écran.
Il complète `docs/MISSA_X_TV_PLAN.md` (le moteur, le contrat avec les extensions).
**Apparence : `docs/MISSA_X_TV_DESIGN_PASTILLES.md` prime sur les sections 1 et 4 ci-dessous.**

> **RÈGLE D'APPARENCE POUR TOUT CE DOCUMENT (toutes les sections, y compris 5.x, 13, 17, 18)** :
> interface moderne, épurée, **sans excès de pastilles**. Une pastille = uniquement l'état
> actif ou l'action principale. Partout où ce document parle de « puces », « onglets »,
> « filtres », « bandeau des jours », « choix du sport », « boutons » secondaires : les
> dessiner en **texte + soulignement de la couleur d'accent**, en icône, en lien discret ou
> dans un menu / panneau « Filtres » — jamais en rangée de pastilles. Pas de bordure sur
> les cartes au repos, une seule action pleine par zone, en-têtes de 240 dp, dégradés
> légers. En cas de doute : `docs/MISSA_X_TV_DESIGN_PASTILLES.md` a toujours raison.

Tout ce qui est décrit ici existe déjà dans MISSA TV 360 PLUS (sauf mention « NOUVEAU ») :
s'inspirer de son comportement (code dans `app/src/main/java/com/lagradost/cloudstream3/ui/`),
mais le réécrire en Compose dans `com.missax`, plus simple et plus rapide.

> **Règle de conduite pour l'agent** : enchaîner les étapes de la section 14 **sans s'arrêter**.
> À la fin de chaque étape : compiler l'APK release, l'installer s'il y a un appareil ADB,
> commiter, pousser, écrire 5 lignes de bilan, **puis passer à l'étape suivante**.
> Ne s'arrêter que si tout est fini, ou si une décision appartient vraiment au propriétaire
> (dans ce cas, poser la question précise et continuer sur ce qui ne dépend pas d'elle).

---

## 1. Identité et design

- Nom affiché : **MISSA X TV**. Logo texte « MISSA » blanc + « X » jaune.
- Thème sombre par défaut, variante AMOLED (noir pur). Pas de thème clair.
- Couleurs (reprises de l'ancienne appli) : accent **jaune** (`missaYellowPrimary`) pour la
  sélection et les boutons principaux ; **vert** (`missaGreenNavigation`) pour l'anneau de
  focus TV (3 dp, un seul style partout) ; **rouge** (`missaRedLive`) pour les badges « EN DIRECT ».
- Police : Google Sans (déjà dans `app/src/main/res/font`).
- Langues : français (par défaut) et anglais.
- Trois tailles d'écran : téléphone, tablette, TV. Sur TV, **tout** doit se faire à la
  télécommande (flèches, OK, retour, CH+/CH−, chiffres, lecture/pause, micro).
- Animations courtes (≤ 200 ms) ; aucune en mode appareil léger.
- Chargement : squelettes gris animés (shimmer), jamais d'écran blanc.

## 2. Navigation générale

- **Barre d'univers** en haut (TV et tablette) ou barre du bas + bouton « Univers »
  (téléphone), dans cet ordre :
  Accueil · Films & Mangas · Séries · Docs & Live · Courts · Enfants · TV Direct · Sports ·
  Musiques · Podcasts · Radio · Jeux — plus Rechercher, Téléchargements, Paramètres, Profil.
- Le bouton Retour remonte d'un écran ; depuis un univers, il revient à l'Accueil ;
  depuis l'Accueil, il demande « Quitter MISSA X TV ? ».
- Un **mini-lecteur** reste en bas de l'écran tant qu'un son (radio, musique, podcast) joue.

## 3. Démarrage

1. Écran de lancement (logo, < 1 s).
2. Vérification de la licence (section 12) en arrière-plan : on n'attend **jamais** le
   réseau pour afficher l'accueil.
3. **Choix du profil** si plusieurs profils (section 11), sinon directement l'Accueil.
4. Première ouverture seulement : **accueil en 3 étapes** :
   - « Bienvenue sur MISSA X TV » : présentation des 11 univers ;
   - « Région, audio et économie de données » : interrupteur Économie de données ;
   - « Essai gratuit 12 h, puis abonnement » ; boutons Retour / Continuer / Passer.
5. L'accueil s'affiche **depuis la base locale** (contenu de la dernière fois), puis se met
   à jour en arrière-plan avec la mention « Mis à jour à l'instant / il y a N min ».

## 4. Modèle d'un écran d'univers (commun à presque tous)

De haut en bas :
1. **Carrousel « À la une »** (5 à 8 diapositives) : grande image, titre, année, genres,
   résumé court, boutons **Regarder** (ou « Regarder le direct » / « Écouter ») et
   **Plus d'infos**. Défilement automatique toutes les 8 s, arrêté en Économie de données
   et quand le carrousel a le focus.
2. **Reprendre la lecture** (ou « Reprendre l'écoute ») : barre de progression sur chaque
   vignette ; appui long → Retirer (avec « Annuler ») ou « Tout effacer ».
3. **Puces de catégories** (« Tout », puis les catégories de l'univers, « Plus… »).
4. **Filtre de sources** : « Sources : Toutes (N) », liste à cocher avec recherche, nombre
   de titres par source, mention « recherche seulement » pour les sources sans accueil.
5. **Tri** : Recommandés · A–Z · Mieux notés.
6. **Rangées** de vignettes par catégorie, avec « Voir tout » (grille complète) et
   « Afficher plus de catégories (+N) ».
7. Badge « N sources » quand un même titre existe dans plusieurs extensions.

États obligatoires (avec bouton d'action) :
- aucune extension → « Aucune source vidéo configurée » → Démarrer la configuration ;
- univers vide → « Aucun contenu dans « X » » → Actualiser le catalogue ;
- hors connexion → « Connexion indisponible » → Réessayer ;
- filtre sans résultat → Réinitialiser les filtres.

Vignettes : affiches verticales (films, séries, enfants) ; tuiles horizontales ou logos
(TV, sports, radio). Sur TV, la vignette focalisée grossit légèrement (1,05) avec l'anneau vert.

## 5. Les univers, un par un

Catégories : reprendre exactement `MissaCategory` (`MediaUniverseClassifier.kt`) et les
libellés `missa_cat_*` / `missa_chip_*` de `app/src/main/res/values-b+fr/strings.xml`.
L'affectation d'une extension à un univers vient de `extensions/config.json` (« univers »),
le classement fin des titres de `MediaUniverseClassifier` (genres, durée, mots-clés).

### 5.1 Accueil
Carrousel des tendances (TMDB, comme `MissaTrending.kt`), Reprendre, **cartes
« Explorer les univers »** (11 cartes avec icône et sous-titre), puis rangées : Tendances &
Nouveautés · Films & Mangas à l'affiche · Séries incontournables · En direct : TV & Sports ·
Jeunesse & Famille · Musiques, Podcasts & Radio · Sélection Cinéma & Séries · Favoris.

### 5.2 Films & Mangas
À la une & Nouveautés · Mangas, Animes & OAV · Action · Comédie · Sci-Fi · Drame ·
Thriller · Animation · Catalogue. Clic → fiche (section 6).

### 5.3 Séries
Séries tendances & Nouveautés · Drames & Séries internationales · Catalogue (+ genres).
La source préférée d'une série est **mémorisée** et reprise automatiquement.

### 5.4 Docs & Live (YouTube via NewPipe, `MissaDocsProviders.kt`)
À la une · Directs & chaînes live · Nature · Histoire · Sciences · Enquêtes · Catalogue.

### 5.5 Courts (≤ 40 min)
Très courts (≤ 15 min) · Animation · Courts documentaires · Sélection.

### 5.6 Enfants (YouTube Kids via NewPipe + extensions, `MissaKidsProviders.kt`)
Films en famille · Dessins animés · Comptines & Chansons · Apprendre · Aventure & Magie.
**Contrôle parental** : code PIN à 4 chiffres pour **sortir** de l'univers Enfants et pour
ouvrir les Paramètres quand le profil est un profil enfant. Pas de contenu adulte.

### 5.7 TV Direct (`tv/chaines.m3u`, ≈ 11 600 chaînes)
- Onglets : **Toutes · Favoris · Récentes · Catégories · Pays** + champ de recherche
  « Chaîne, catégorie ou pays ».
- Pays francophones en premier (France, Belgique, Suisse, Canada…) : application généraliste,
  contenus d'abord en français (demande du propriétaire, décembre 2026).
- Petites tuiles logo + nom + numéro de chaîne (CH N).
- TV : la chaîne focalisée lance un **aperçu** dans un cadre (son coupé) après 1 s ;
  OK → plein écran. « Reprendre la dernière chaîne : X » en haut.
- Appui long / OK maintenu → ajouter ou retirer des favoris.
- « Mettre à jour la liste » ; chaînes souvent en panne marquées « Souvent indisponible ».
- En plein écran : zapping (fait à l'étape 1), bandeau d'info, **liste des chaînes en
  surimpression** (flèche gauche), **guide des programmes** (NOUVEAU, section 9).

### 5.8 Sports
- Onglet **Programme** : matchs du jour et des jours suivants depuis l'API publique ESPN
  (`MissaSportsSchedule.kt`) : Football (ligues suivies en Afrique francophone), Basket,
  Combat, F1. Logos et couleurs des équipes, heure locale, score et minute en direct.
- Onglet **Directs** : flux sportifs des extensions et chaînes sport de la liste TV.
- Clic sur un match → cherche sa diffusion dans les extensions et les chaînes, propose
  les résultats (« Source 1 sur N… »).

### 5.9 Musiques (YouTube via NewPipe, `MissaMusicProviders.kt`)
Nouveautés · Chanson & variété française · Urbain & Rap · Club & Électro ·
Pop & Gospel · Jazz & Acoustique · Clips · Albums & Playlists. Types : clip, titre, album,
playlist. Clic → lecture immédiate en audio (mini-lecteur), bouton « Voir le clip » pour la vidéo.
File d'attente, suivant / précédent, lecture en arrière-plan, écran verrouillé.

### 5.10 Podcasts (iTunes + flux RSS, `MissaPodcastProviders.kt`)
Rangées À la une · Société · Culture (émissions en français). Clic sur une émission → liste des
épisodes (téléchargée à l'ouverture) → lecture audio avec reprise à la seconde près,
vitesse 0,75–2×.

### 5.11 Radio (Radio Browser, `MissaRadioProviders.kt`, 51 000 stations)
- Onglets : **À la une · Favoris · Pays · Thèmes · Rechercher**.
- Pays rangés par continent (pays francophones d'abord) ; thèmes : Actualités,
  Débats, Musiques africaines, Afrobeats, Gospel, Chrétien, Islam, Zouk & Kompa, Reggae,
  Hip-hop, R&B, Jazz, Pop, Rock, Électro, Chanson française, Classique, Rétro, Détente,
  Sport, Enfants.
- « Sélection MISSA », « Les plus écoutées », « Depuis vos extensions ».
- Tuiles logo chargées page par page. Appui long → favori.
- **Ajouter une radio** (nom + adresse M3U8/MP3/AAC).
- **Minuterie** d'arrêt (15, 30, 45, 60, 90 min) ; « Arrêt dans N min ».
- Lecture dans le service média : notification, écran verrouillé, mini-lecteur.

### 5.12 Jeux (module à part)
Catalogue `game/catalogue.json` (bannières, logos) ; le moteur Neo Geo, le BIOS et les
jeux sont téléchargés à la demande depuis `game/` (voir `game/README.md`,
`NeoGeoPlayerActivity.kt`). Manette, télécommande ou manette tactile.
Peut arriver en dernier, mais **l'univers doit exister** (au moins le catalogue).

## 6. Fiche d'un contenu

- Grande image de fond floutée + affiche, titre, année, durée, note, genres, statut
  (en cours / terminée), résumé, acteurs (photos), bande-annonce (YouTube via NewPipe).
- Boutons : **Regarder / Reprendre** (avec position), **Télécharger**, **Favori**,
  **Partager**, « Rechercher dans d'autres extensions », choix de la **source** quand le
  titre existe dans plusieurs extensions (« Choisir une source pour « X » »).
- Séries : sélecteur de **saison**, liste des **épisodes** (vignette, numéro, titre, durée,
  barre de progression, déjà vu), « Télécharger tout ».
- Rangée « Titres similaires » (`MissaSimilar.kt`).

## 7. Lecteur vidéo

- Media3 + FFmpeg (fait). Contrôles : lecture/pause, ±10 s (double tape sur téléphone),
  barre de progression avec **aperçu d'image**, titre et épisode.
- Gestes téléphone : glisser à gauche = luminosité, à droite = volume, horizontal = avancer.
- Menus : **Sources** (liste des liens, qualité, serveur ; « Recharger les liens »),
  **Qualité**, **Pistes audio**, **Sous-titres** (intégrés, en ligne via OpenSubtitles /
  Subdl, fichier ; délai ± ms ; taille, couleur, contour, fond, position), **Vitesse**,
  **Format** (ajuster / remplir / zoom).
- **Passer l'intro / le récap / le générique** quand l'information existe.
- **Épisode suivant** automatique avec compte à rebours en fin d'épisode.
- Reprise à la position sauvegardée ; progression enregistrée toutes les 10 s.
- **Bascule automatique** sur la source suivante si une source échoue (fait).
- Image dans l'image (PiP), Chromecast, verrouillage de l'écran tactile.
- TV : OK = afficher les contrôles ; gauche/droite = avancer/reculer ; haut/bas en direct = zapping.

## 8. Recherche

- Une seule recherche (fait à l'étape 1) — à compléter : résultats **groupés par type**
  (Films, Séries, Chaînes TV, Radios, Musique, Podcasts, Enfants), recherches récentes,
  **recherche vocale** (bouton micro, et touche micro de la télécommande), progression
  « N/M sources interrogées ».

## 9. NOUVEAU — Guide des programmes (EPG)
Lire l'adresse `x-tvg-url` en tête de `tv/chaines.m3u` (XMLTV gzippé), associer par
`tvg-id`. Afficher « Maintenant / Ensuite » dans le bandeau de zapping et une grille
horaire par chaîne. Télécharger au plus une fois toutes les 12 h, en arrière-plan,
uniquement en Wi-Fi si Économie de données est actif.

## 10. Téléchargements
Liste des contenus téléchargés (affiche, taille, progression), **file d'attente**
(pause, reprise, annuler), nombre de téléchargements simultanés, dossier de stockage,
lecture hors connexion, suppression multiple.

## 11. Profils
Jusqu'à 6 profils : nom, avatar, couleur de fond, **PIN facultatif**, profil **Enfant**
(ne voit que l'univers Enfants). Chaque profil a ses favoris, son historique, sa reprise.
Option « Ne pas demander le profil au démarrage ».

## 12. Licence, abonnement, compte
Même serveur et même logique que `ui/activation/` :
- essai gratuit 12 h (décision du propriétaire, décembre 2026), puis abonnement payé avec **SebPay** ; le serveur décide ;
- 3 jours de fonctionnement hors connexion ;
- écran de blocage clair (« Votre essai est terminé ») avec **QR code** et lien
  `missatv.pages.dev/activer` + code de l'appareil ;
- **Mon abonnement** : état, date de fin, appareils liés (détacher un appareil) ;
- annonces du serveur (`/announcement`) affichées une fois ;
- rapports de plantage anonymes (`/crash`) ;
- mise à jour de l'appli (`/version`) : notification « Nouvelle version disponible »,
  téléchargement et installation depuis l'appli.

## 13. Paramètres (un seul écran, par sections)
- **Général** : langue, thème (sombre / AMOLED), Économie de données, appareil léger (auto).
- **Lecteur** : qualité préférée, langue audio et sous-titres préférées, apparence des
  sous-titres, durée de saut, lecture auto de l'épisode suivant, lecteur externe.
- **Contrôle parental** : PIN, profil enfant.
- **Extensions** (protégé par le **code administrateur**) : liste, priorité, univers de
  chaque extension, mettre à jour, « Exporter la configuration », « Ne plus synchroniser
  les extensions sur cet appareil », réglages propres à chaque extension (`openSettings`).
- **Téléchargements** : dossier, nombre simultané.
- **Compte** : Mon abonnement, code de l'appareil.
- **Aide et contact** : formulaire (Problème avec l'appli · Paiement · Un contenu ·
  Suggestion · Autre), envoyé à `/support` avec le code de l'appareil ; QR code e-mail.
- **À propos** : version, mentions légales, licences libres.

## 14. Étapes (à enchaîner sans s'arrêter)

| Étape | Contenu | Fini quand |
|---|---|---|
| 1 ✅ | Noyau : extensions, accueil, recherche, fiche, lecteur, TV + zapping | fait (afe5ca5) |
| 2 | Design final (sections 1, 2, 4) : barre d'univers, carrousel, puces, filtres, tri, états vides ; **les 11 univers** branchés sur la récolte (5.1 à 5.6) ; fiche complète (6) | chaque univers affiche ses rangées |
| 3 | Lecteur complet (7) ; base Room pour favoris / historique / reprise ; Reprendre la lecture | une série se reprend au bon épisode et à la bonne seconde |
| 4 | Audio : service média unique, mini-lecteur, Musiques, Podcasts, Radio (5.9 à 5.11) | radio en arrière-plan, écran verrouillé |
| 5 | TV Direct complet (5.7) + EPG (9) + Sports (5.8) | « Maintenant / Ensuite » visible en zappant |
| 6 | Profils (11), Enfants + PIN (5.6), démarrage + accueil en 3 étapes (3) | un profil enfant ne sort pas sans PIN |
| 7 | Licence / SebPay / annonces / plantages / mise à jour (12), Paramètres (13), Téléchargements (10) | même comportement que MISSA TV 360 PLUS |
| 8 | Jeux (5.12), finitions, mesures (`docs/PERF_MESURES.md`) | APK final |

## 15. Objectifs de performance (à mesurer en release)
- Démarrage à froid < 1,5 s jusqu'à l'accueil affiché (depuis la base).
- 0 « Skipped frames » visible en défilant l'accueil sur une box 1 Go.
- Zapping : image de la chaîne suivante en < 2 s quand le flux répond.
- APK universel < 35 Mo.
- Mémoire (PSS) < 250 Mo après avoir parcouru tous les univers.

## 16. Logo et icônes (fournis plus tard par le propriétaire)

Ne pas créer de logo ni d'icônes d'univers définitifs : le propriétaire va les fournir.
En attendant, garder l'icône actuelle et préparer le code pour les recevoir :
- **Deux logos** : le logo normal et un logo de **décembre** (avec chapeau de Père Noël).
  L'appli choisit toute seule selon la date : logo de décembre du 1er au 31 décembre,
  logo normal le reste de l'année (écran de démarrage, en-tête, et si possible icône de
  l'appli via deux `activity-alias`, l'un activé selon la période).
- **Une icône par univers** (Accueil + 11 univers) : prévoir un emplacement unique par
  univers (un fichier par univers, même nom partout) pour pouvoir les remplacer d'un coup.

## 17. Réglage « Couleur du thème » (demandé par le propriétaire)

Dans **Paramètres → Général**, ajouter **Couleur du thème**, en plus du choix Sombre / AMOLED.
Cette couleur remplace partout le jaune (onglet actif, action principale, liseré de
sélection, barre de progression, curseur…). Choix proposés, chacun avec une pastille d'aperçu :

| Nom | Couleur | Texte posé dessus |
|---|---|---|
| Jaune MISSA (par défaut) | `#FACC15` | noir |
| Rouge | `#EF4444` | blanc |
| Vert | `#22C55E` | noir |
| Bleu | `#3B82F6` | blanc |
| Violet | `#A855F7` | blanc |
| Orange | `#F97316` | noir |

Règles :
- Une seule variable de couleur d'accent dans `Theme.kt` ; aucun jaune écrit en dur ailleurs.
- Changement **immédiat**, sans redémarrer l'appli ; choix enregistré **par profil**.
- Le badge « EN DIRECT » reste rouge. Si l'accent est Rouge, le badge passe en blanc sur
  fond rouge foncé pour rester distinct. Si l'accent est Vert, les éléments « positifs »
  (en direct, succès) passent en turquoise `#2DD4BF` pour ne pas se confondre avec l'accent.
- Le focus TV reste toujours bien visible (contraste vérifié pour chaque couleur).
- Le logo ne change pas de couleur.

## 18. Univers Sports : deux onglets toujours visibles (demandé par le propriétaire)

Remplace et précise la section 5.8. Comme dans MISSA TV 360 PLUS
(`MissaSportsTabs.kt`, `SportsScheduleFragment.kt`), mais plus abouti.

En haut de l'univers, **toujours** les deux onglets (texte + soulignement de la couleur
d'accent, selon la consigne « pastilles ») :
**Matchs en direct (N)** · **Toutes les diffusions**. N = nombre de matchs en cours, mis
à jour en direct. L'univers s'ouvre sur « Matchs en direct » ; le dernier onglet choisi
est retenu. Les deux onglets restent accessibles à la télécommande (flèche haut).

### Onglet « Matchs en direct » (programme ESPN, `MissaSportsSchedule.kt`)
- Bandeau des jours : Hier · **Aujourd'hui** · Demain · jours suivants (7 jours).
- Sport : Tous · Football · Basket · Combat · F1 / autres (onglets texte).
- Filtre (liste discrète) : Tous · En cours · À venir · **Avec diffusion** · Terminés
  (comme l'ancienne appli).
- Rangée « À la une » : les matchs en cours les plus importants.
- Puis les matchs **groupés par compétition** (logo et nom de la ligue), dans l'ordre :
  en cours, à venir (heure locale, compte à rebours quand < 1 h), terminés (score final).
- Carte de match : logos et couleurs des deux équipes, score, minute de jeu avec point
  rouge clignotant « EN DIRECT », petite icône quand une diffusion a été trouvée.
- Scores **rafraîchis automatiquement** toutes les 60 s pendant que l'écran est affiché
  (rien quand l'appli est cachée), plus « Actualiser ».
- **NOUVEAU — Mes équipes / Mes compétitions** : étoile sur une équipe ou une ligue →
  ses matchs remontent en tête.
- **NOUVEAU — Rappel** : sur un match à venir, « Me prévenir » → notification 15 min avant.
- Clic sur un match → panneau **« Où regarder »** : diffusions trouvées dans les
  extensions **et** chaînes TV correspondantes (noms d'équipes, compétition, chaîne
  détentrice), classées de la plus fiable à la moins fiable, avec **Regarder** sur la
  première. Si rien n'est trouvé : « Aucune diffusion trouvée pour l'instant » + bouton
  « Voir toutes les diffusions » (bascule sur l'autre onglet, filtré sur ce sport).

### Onglet « Toutes les diffusions »
- En haut : **« En direct maintenant »** (flux des extensions marqués en direct + chaînes
  sport qui répondent), avec aperçu au focus (TV) et OK = plein écran.
- Rangées : Football · Basketball · Sports de combat · Tennis, Rugby, F1 & autres ·
  **Chaînes sportives** (catégorie sport de `tv/chaines.m3u`, par pays, francophones d'abord) ·
  Événements des extensions · Rediffusions & temps forts.
- Recherche dans les sports, filtre par source (consigne « pastilles » : un seul filtre
  visible, le reste dans « Filtres »).
- En plein écran sur une chaîne sportive : **zapping limité aux chaînes sportives**.
- Les flux souvent en panne sont marqués « Souvent indisponible » et placés en fin de liste.

## 19. Gestionnaire d'extensions complet (demandé par le propriétaire)

Remplace l'écran actuel « Extensions » des Paramètres, qui ne montre que les extensions
déjà chargées. Le propriétaire doit pouvoir **construire et modifier une configuration
complète depuis l'appli** (dépôts + extensions + univers), puis la diffuser à tous les
appareils via `extensions/config.json`. Reprendre tout ce que fait MISSA TV 360 PLUS
(`ui/settings/extensions/ExtensionsScreen.kt`, `PluginsFragment`,
`plugins/RepositoryManager.kt`, `plugins/PluginManager.kt`, `MissaExtensionGroups.kt`),
dans le style moderne sans pastilles (listes, texte, icônes, menus « ⋮ »).

Accès : **Paramètres → Extensions**, protégé par le **code administrateur** (même
mécanisme que l'ancienne appli). Trois onglets texte : **Dépôts · Installées · Configuration**.

### Onglet « Dépôts »
- Liste des dépôts : icône, nom, adresse, « N extensions · M installées ».
- **Ajouter un dépôt** : champ adresse acceptant une URL `repo.json`, un lien GitHub
  (converti en lien brut, `convertRawGitUrl`) ou un **code court** (`parseRepoUrl`) ;
  aperçu du dépôt (nom, description, nombre d'extensions) avant de confirmer.
  Saisie possible à la télécommande ; **NOUVEAU** : sur TV, un QR code permet de taper
  l'adresse depuis le téléphone.
- Par dépôt (menu ⋮) : Actualiser · Tout installer · Tout mettre à jour · Copier l'adresse ·
  **Retirer le dépôt** (confirmation : ses extensions sont désinstallées).
- **Ouvrir un dépôt** → toutes ses extensions : icône, nom, version, langue, types
  (films, séries, direct, anime…), taille, état (**Installer** · Installée ·
  **Mettre à jour** · Hors service). Recherche, filtres Langue et Type dans « Filtres ».
  Installer / désinstaller **sans redémarrer** l'appli, avec la vérification SHA-256 déjà en place.

### Onglet « Installées »
Pour chaque extension : icône, nom, dépôt, version, nombre de sources, et :
- **Activer / désactiver** (interrupteur) ;
- **Univers** : choix des univers de l'extension entière **et**, si elle contient
  plusieurs sources, source par source (« Toute l'extension » / hérité / Auto / Aucun) ;
- **Prioritaire** (chargée en premier) ;
- **Réglages** propres à l'extension (`Plugin.openSettings`) ;
- **Tester** : lance le test des sources (accueil, recherche, lien vidéo) et affiche
  le résultat ✓ / ✗ avec le message d'erreur ;
- Mettre à jour · Désinstaller.
En haut : « Tout mettre à jour », recherche, tri (nom, dépôt, état), filtre « Avec erreurs ».

### Onglet « Configuration » (diffusion à tous les appareils)
- État : « Cet appareil suit la configuration MISSA (dernière vérification il y a N min) »
  ou « Synchronisation désactivée sur cet appareil ».
- Interrupteur **« Synchroniser avec la configuration MISSA »** (l'actuel « Ne plus
  synchroniser »). **Quand le propriétaire ajoute ou retire un dépôt / une extension alors
  que la synchronisation est active**, prévenir : « Cette modification sera annulée au prochain
  démarrage par la configuration MISSA. Désactiver la synchronisation sur cet appareil ? »
  (Oui / Non) — sinon ses ajouts disparaissent tout seuls (`"exclusif": true`).
- **Exporter la configuration** (fichier `missa_extensions_config_<date>.json`, même
  format que `extensions/config.json`, avec les univers) + **Partager** (feuille de partage
  Android) pour l'envoyer facilement.
- **NOUVEAU — Comparer** avec la configuration MISSA en ligne : liste des différences
  (+ ajouté, − retiré, univers modifiés) avant d'exporter.
- **NOUVEAU — Importer une configuration** (fichier ou adresse) pour l'appliquer à cet appareil.
- **Revenir à la configuration MISSA** : réactive la synchronisation et l'applique.

Écrans testés à la télécommande (émulateur TV) et au doigt (téléphone).

## 20. Démarrage : écran de chargement, langue, coordonnées (demandé par le propriétaire)

Remplace et précise la section 3. Ordre à la **première ouverture** :
**Écran de chargement → Choix de la langue → Coordonnées → Accueil en 3 étapes → Profil → Accueil**.
Aux ouvertures suivantes : **Écran de chargement → Profil → Accueil**.

### 20.1 Écran de chargement
- Image plein écran fournie par le propriétaire (**il enverra ses images d'accueil** : ne
  pas en créer). Prévoir le dossier `missax/src/main/res/drawable-nodpi/` avec des noms
  fixes `demarrage_1`, `demarrage_2`… ; s'il y en a plusieurs, en choisir une au hasard
  à chaque ouverture. Variante de décembre (`demarrage_noel_*`) utilisée du 1er au 31
  décembre, comme le logo (section 16). Image adaptée au format : recadrée sans
  déformation en paysage (TV) et en portrait (téléphone).
- Par-dessus, en bas, sur un léger dégradé : logo, **barre de progression fine** de la
  couleur d'accent et une ligne de texte qui suit le vrai travail :
  « Chargement des extensions… 12/39 » → « Préparation du catalogue… » → « Prêt ».
  Pas de pastille, pas de bouton.
- Pendant cet écran : chargement des extensions, lecture de la base locale, licence,
  annonces. **Durée** : on passe dès que l'accueil peut s'afficher depuis la base
  (au plus 3 s) ; ce qui reste continue en arrière-plan. Première installation (extensions
  à télécharger) : on reste tant qu'il faut, avec la progression, puis « Continuer ».
- **NOUVEAU (facultatif)** : comme la liste des chaînes, les images peuvent être mises à
  jour sans nouvel APK depuis le dépôt (`design/demarrage/`), celles de l'APK servant hors connexion.

### 20.2 Choix de la langue (première ouverture)
- Deux grands choix : **Français** · **English**, sélection présélectionnée selon la
  langue du téléphone, OK / toucher pour valider. Texte de l'écran dans les deux langues.
- Changement **immédiat** de toute l'appli ; modifiable ensuite dans Paramètres → Général.
- La langue choisie est aussi envoyée au serveur avec les coordonnées (20.3).

### 20.3 Coordonnées : e-mail ou WhatsApp (première ouverture)
But : permettre au propriétaire d'envoyer des messages personnalisés aux utilisateurs.
- Titre : « Restons en contact » ; une phrase : « Recevez les nouveautés, les offres et
  l'aide de MISSA X TV. »
- Deux onglets texte : **WhatsApp** (par défaut) · **E-mail**.
  - WhatsApp : choix du pays (celui de l'appareil par défaut, sinon la France)
    + numéro ; vérification du format (longueur du pays, chiffres seulement).
  - E-mail : vérification du format.
- Case **obligatoire** à cocher pour envoyer : « J'accepte de recevoir des messages de
  MISSA X TV » + lien vers la politique de confidentialité.
- Bouton plein **Valider** ; lien texte **Plus tard**. Si « Plus tard » : redemander au
  plus 2 fois (3 jours puis 7 jours après), puis plus jamais.
- **Sur TV** : saisir un e-mail à la télécommande est pénible → afficher en plus un
  **QR code** qui ouvre sur le téléphone une page du site (`/contact-appareil?code=<code
  appareil>`) où l'on saisit ses coordonnées ; l'écran TV se valide tout seul quand le
  serveur les a reçues.
- Modifiable ou supprimable plus tard : **Paramètres → Compte → Mes coordonnées**.
- Hors connexion : garder la saisie et l'envoyer dès que le réseau revient.

### 20.4 Serveur et administration (dossier `cloudflare/`) — FAIT dans la session cloud, ne pas modifier
- Table `user_contacts` : `device_id`, `type` (`whatsapp` | `email`), `value`,
  `country`, `lang`, `consent` (1), `created_at`, `updated_at`, `source` (`app` | `qr`).
  Ajouter la création de table à `cloudflare/schema.sql`.
- `POST /api/contact` : enregistre ou met à jour (un contact par appareil) ;
  `DELETE /api/contact` : supprime (droit de retrait). Limite de fréquence par appareil.
- Page du site `/contact-appareil` pour le QR code (20.3).
- Dans l'administration (`site/admin` et MISSA Admin) : liste des contacts avec filtres
  (type, pays, langue, abonné ou non, date), **export CSV**, et pour chaque numéro un
  lien **WhatsApp direct** (`https://wa.me/<numéro>`) et `mailto:` pour l'e-mail.
- Mettre à jour `site/confidentialite.html` : données collectées (e-mail / WhatsApp,
  langue), finalité (messages de MISSA X TV), consentement, comment les retirer.
- Ces ajouts ne doivent rien casser pour MISSA TV 360 PLUS (mêmes routes existantes).

## 21. Images fournies par le propriétaire : où et comment les utiliser

Remplace les emplacements provisoires des sections 16 et 20.1. Tout est prêt dans
`design/missax/android/res/` (déjà aux formats Android) : **copier ce dossier tel quel
dans `missax/src/main/res/`** (mêmes noms de dossiers), puis brancher le code ci-dessous.
Les originaux sont dans `design/missax/sources/` (ne pas les mettre dans l'APK).
Poids total ajouté à l'APK : environ 1 Mo.

### 21.1 Logos

> **Choix du propriétaire : ne jamais poser les logos sur un fond noir.** Quand un logo a besoin
> d'un fond à lui (icône, bannière, carte, écran sans image), utiliser le **dégradé jaune → vert**
> (`#FDE047` en haut à gauche → `#22C55E` en bas à droite). Dans
> l'interface sombre, le logo détouré se pose directement, sans pavé derrière.
| Fichier | Contenu | Où l'afficher |
|---|---|---|
| `drawable-nodpi/logo_mx.webp` | « MX TV » détouré, fond transparent, contour blanc | En-tête de l'appli (32 dp de haut), écran Langue, écran Coordonnées, notifications du lecteur |
| `drawable-nodpi/logo_mx_noel.webp` | Le même avec bonnet de Père Noël | **À la place de `logo_mx`** du 1er au 31 décembre |
| `drawable-nodpi/logo_missax_complet.webp` | « MISSA X TV » complet | Paramètres → À propos, écran de blocage licence, page « Mon abonnement » |

- Une seule fonction `Brand.logo()` renvoie `logo_mx_noel` en décembre (date locale),
  sinon `logo_mx` ; tous les écrans passent par elle, aucun nom de fichier en dur ailleurs.
- Les logos ont été détourés (fond blanc retiré) et leur contour blanc reconstruit, pour
  que les lettres noires restent lisibles sur le fond sombre de l'appli.

### 21.2 Icône de l'appli et bannière Android TV
| Fichier | Rôle |
|---|---|
| `mipmap-*/ic_launcher*` + `mipmap-anydpi-v26/ic_launcher.xml` | Icône normale (adaptative Android 8+, et ancienne pour Android 6–7) |
| `mipmap-*/ic_launcher_noel*` + `mipmap-anydpi-v26/ic_launcher_noel.xml` | Icône de Noël |
| `mipmap-*/ic_launcher_fond.webp` | Fond de l'icône adaptative : **dégradé jaune → vert** (`#FDE047` → `#22C55E`, en diagonale), choix du propriétaire |
| `drawable-xhdpi/banniere_tv.webp` / `banniere_tv_noel.webp` | Bannière du menu Android TV (320×180 dp), fond dégradé jaune → vert |

- Deux `activity-alias` dans le manifeste : `.LanceurNormal` (icône + bannière normales,
  activé par défaut) et `.LanceurNoel` (icône + bannière de Noël, désactivé). Au passage
  en arrière-plan de l'appli, si la période a changé (1er décembre / 1er janvier), activer
  l'un et désactiver l'autre (`setComponentEnabledSetting`, `DONT_KILL_APP`).
  **Au plus 2 bascules par an.**
- Attention : certains lanceurs retirent le raccourci de l'écran d'accueil quand l'icône
  change. Ajouter dans Paramètres → Général l'interrupteur **« Icône de Noël en décembre »**
  (activé par défaut) ; s'il est coupé, garder toujours `.LanceurNormal`. Le logo de
  décembre **dans** l'appli (21.1) ne dépend pas de ce réglage.

### 21.3 Icônes des univers (12 fichiers, blancs sur fond transparent)
`drawable-nodpi/ic_univers_<id>.webp`, où `<id>` est l'identifiant de `XUniverse` :
`home`, `films`, `series`, `documentaries`, `shorts`, `kids`, `live_tv`, `sports`,
`music`, `podcasts`, `radio`, `games`.
- Remplacer les émojis provisoires de `Universes.kt` par ces icônes (un champ `icon`
  par univers).
- Où : cartes « Explorer les univers » de l'Accueil (48 dp), menu « Plus… » des univers
  sur téléphone, navigation basse / latérale (24 dp), en-têtes d'univers (28 dp à gauche
  du titre), écran « Univers » des réglages d'extension (section 19).
- Couleur : les icônes sont blanches ; les **teinter** selon l'état — inactif
  `#94A3B8`, actif = couleur d'accent (section 17). **Exception** : `ic_univers_documentaries`
  contient un badge rouge « LIVE » : ne pas la teinter (sinon le rouge disparaît), seulement
  baisser son opacité à 70 % quand elle est inactive.
- Dans la barre d'univers en haut (TV / tablette), garder les **onglets texte** (consigne
  « pastilles ») ; l'icône peut précéder le texte en 20 dp, sans fond ni cadre.

### 21.4 Écrans de démarrage (section 20.1)
| Fichier | Quand |
|---|---|
| `drawable-nodpi/demarrage_portrait.webp` (941×1672) | Écran plus haut que large (téléphone en portrait) |
| `drawable-nodpi/demarrage_paysage.webp` (1672×941) | Écran plus large que haut (TV, tablette, téléphone couché) |

- Afficher en **recadrage sans déformation** (`ContentScale.Crop`), centré.
- Ces images contiennent déjà le logo, le slogan et les univers : **ne rien ajouter
  par-dessus**, sauf, tout en bas (dans les 8 % inférieurs, sur un dégradé noir léger
  de 55 %), la barre de progression fine (couleur d'accent) et la ligne d'état
  « Chargement des extensions… 12/39 » en blanc 14 sp.
- Les images sont en français : en anglais, utiliser les mêmes en attendant une
  version anglaise (le propriétaire pourra fournir `demarrage_*_en.webp` plus tard : si
  ces fichiers existent, les prendre quand la langue est l'anglais).
- Pas d'image de démarrage de Noël pour l'instant : en décembre, garder ces images
  (si `demarrage_*_noel.webp` est fourni plus tard, le prendre en décembre).
- Résolution : nette sur téléphone et TV Full HD, un peu douce sur TV 4K (acceptable).
- Remplacer l'écran de démarrage système Android 12+ (`SplashScreen`) par un fond
  `#0B0F17` sans icône, pour enchaîner directement sur cette image sans « double » écran.

## 22. Avant la sortie publique (points oubliés, vérifiés dans le code)

### 22.1 DÉCISION DU PROPRIÉTAIRE — Repartir de zéro, ancienne appli arrêtée définitivement
L'`ANDROID_ID` dépend de la clé de signature : MISSA X TV est un **nouvel appareil** pour le
serveur (nouvel essai de 12 h). C'est voulu : **pas de transfert d'abonnement dans l'appli**,
pas d'écran « J'ai déjà un abonnement », pas de mise à jour de MISSA TV 360 PLUS.
- Le seul abonné payant est reporté à la main par l'administrateur (`/api/admin/carry-over`).
- Le jour de la sortie, l'administrateur arrête **définitivement** MISSA TV 360 PLUS
  (`/api/admin/retire-old-app`) : tout appareil connu avant cette date est bloqué, même s'il
  se présente comme MISSA X TV, et la protection des contenus passe à « on » pour toujours.
- Conséquence pour l'appli : **chaque** requête de MISSA X TV vers `/api/*` envoie
  `app=missax` (paramètre d'adresse `?app=missax` **et** champ `"app":"missax"` dans les
  corps JSON), et **chaque** demande de contenu (`/tv/`, `/extensions/`, `/jeux/`, `/game/`)
  envoie l'en-tête `X-Missa-Token` reçu de `/api/licence` (renouvelé avant expiration, 12 h).
  Sans ce jeton, les contenus sont refusés (401) après l'arrêt.
- Si `/api/licence` répond `retired: true` (appareil de test apparu avant l'arrêt) : écran
  de blocage avec le `message` reçu ; l'administrateur peut ajouter une exception.
- Tout le côté serveur est **déjà fait** dans la session cloud (`cloudflare/lib/missax.js`).

### 22.2 BLOQUANT — La mise à jour intégrée téléchargerait l'ancienne appli
`Updater.kt` interroge `/api/version`, qui décrit l'APK de **MISSA TV 360 PLUS**
(`com.missatv.app`). MISSA X TV doit avoir **son propre canal** : `/api/version?app=missax`
(même format, fichier et numéro de version de MISSA X TV), et l'Updater doit refuser un
APK dont le nom de paquet n'est pas `com.missax.tv`. Ne pas changer la réponse sans
paramètre (l'ancienne appli l'utilise).

### 22.3 Distribution et serveur
- Site : page de téléchargement de MISSA X TV (lien `/dl?app=missax`), statistiques de
  téléchargement séparées.
- Toutes les requêtes de MISSA X TV vers `/api/*` envoient `app=missax` et sa version :
  dans l'administration, pouvoir filtrer appareils, plantages, annonces et contacts
  **par appli** (une annonce peut viser l'une, l'autre ou les deux).
- Mentions légales et confidentialité du site : ajouter MISSA X TV.

### 22.4 Construction et clé de signature
- Workflow GitHub Actions `missax.yml` : construit l'APK release signé (clé dans les
  secrets du dépôt, comme pour MISSA TV 360 PLUS) et le publie dans une Release
  `missax-v<version>`.
- **Sauvegarder la clé de signature de MISSA X TV en lieu sûr (2 copies hors du PC)** :
  si elle est perdue, plus aucune mise à jour ne pourra s'installer par-dessus.

### 22.5 Passage des utilisateurs de l'ancienne appli
Rien à faire dans l'appli : le site présente MISSA X TV, l'ancienne appli affiche son écran
d'arrêt avec le lien du site. Pas de transfert de favoris ni d'historique (départ à zéro).

### 22.6 Recette avant publication
Liste à cocher, sur **un vrai téléphone, une vraie box Android TV bon marché (1–2 Go)
et un émulateur sur PC** : installation, démarrage, langue, coordonnées, chaque univers,
lecture film / série / chaîne / radio, zapping, téléchargement, profil enfant + PIN,
essai → blocage → paiement → déblocage, jeton de contenu envoyé partout (22.1), mise à jour
intégrée (22.2), Noël (changer la date de l'appareil au 1er décembre), couleurs du thème.
Consigner les résultats dans `docs/RECETTE_MISSAX.md`.

## 23. Logo dans l'appli et bannières publicitaires (demandé par le propriétaire)

### 23.1 Logo toujours visible
- En haut à gauche de l'accueil et de chaque univers : `Brand.logo()` (logo simplifié MX,
  version Noël du 1er au 31 décembre), hauteur 28 dp téléphone / 36 dp TV, jamais sur fond
  noir uni (posé sur le dégradé du haut de l'écran ou sur le fond de l'appli).
- Écran « À propos » et écran de blocage : logo complet `logo_missax_complet`.
- Pas de pastille autour du logo ; il n'est pas focalisable sur TV.

### 23.2 Bannières publicitaires dans le carrousel d'accueil
Créées par le propriétaire dans l'administration web ; le serveur est prêt.
- Lecture : `GET /api/promos?app=missax&lang=<fr|en>&state=<trial|active|grace|blocked>`
  → `{promos:[{id, title, subtitle, cta, textInImage, action, actionValue, universes[],
  position, image, imageMobile}]}`. Mise en cache 5 min ; échec réseau = aucune bannière.
- `universes` : `home`, `films`, `series`, `documentaries`, `shorts`, `kids`, `live_tv`,
  `sports`, `music`, `podcasts`, `radio`, `games`. **Décision du propriétaire (11 décembre
  2026) :** les pubs ne s'affichent que sur la bannière de l'**Accueil**, quels que soient les
  univers listés (celles qui listent `home` passent en premier). Sans pub, la bannière montre
  les contenus mis en avant, comme d'habitude. Un profil enfant n'a pas d'Accueil : aucune pub.
- `position` (1 à 8) : place dans le carrousel, mêlée aux contenus ; si le carrousel est plus
  court, à la fin. Au plus 2 bannières par carrousel (les premières reçues).
- Image : `image` (16:9) sur TV et tablette paysage, `imageMobile` si présente sur
  téléphone portrait, sinon `image` recadrée au centre. URL absolue à charger avec Coil.
- `textInImage = true` : ne rien écrire par-dessus (le texte est dans l'image) ;
  sinon titre, sous-titre et bouton `cta` comme un héros normal.
- Petite mention discrète « Publicité » / « Sponsored » (10 sp, couleur secondaire) en haut
  à droite. Pas d'autre pastille.
- Action au clic (bouton ou OK de la télécommande) :
  `none` rien · `url` ouvre le navigateur · `universe` ouvre l'univers `actionValue` ·
  `search` lance la recherche `actionValue` · `channel` ouvre la chaîne TV dont le nom
  ou l'id vaut `actionValue` · `subscribe` ouvre l'écran d'abonnement.
- Statistiques : `POST /api/promo-event {"id":<id>,"kind":"view"}` une fois par bannière
  et par jour quand elle est réellement affichée ≥ 1 s ; `"kind":"click"` à chaque clic.
  Envoi en tâche de fond, sans réessai.
- Mode appareil léger : pas de bannière animée, image 16 bits comme les autres.
