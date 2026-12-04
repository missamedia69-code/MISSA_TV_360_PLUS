# MISSA X TV — Améliorations pour réduire les pastilles

## Objectif

Alléger l’interface de Missa TV sans supprimer de fonctionnalité. L’application contient trop de pastilles : univers, filtres, boutons, cartes, options du lecteur et actions secondaires. Cette charge visuelle fatigue l’œil et casse la hiérarchie.

## Règle d’or

**Une pastille ne doit représenter qu’un état actif ou une action principale.**

Tout le reste doit devenir :
- du texte ;
- un soulignement ;
- une icône ;
- un lien discret ;
- une option dans un menu ou un panneau.

Le jaune `#FACC15` ne doit jamais être utilisé partout. Il est réservé à l’état actif et à l’action principale.

---

## 1. Header et navigation

### Problème

Les univers, le téléchargement, le profil et les paramètres sont affichés sur la même ligne, avec le même style de pastille. L’utilisateur ne distingue plus la navigation des actions personnelles.

### Améliorations

- Remplacer les pastilles des univers par des onglets texte.
- Onglet actif : soulignement jaune de 2 px, sans pastille jaune.
- Téléchargements, Profil et Paramètres : zone distincte à droite, en icônes seules.
- Séparer les utilitaires de la navigation par un filet vertical.
- Sur mobile, regrouper les univers secondaires dans un menu « More ».
- Conserver les logos des univers uniquement s’ils améliorent la compréhension, sans les enfermer dans des boutons.

---

## 2. Filtres

### Problème

Deux rangées de pastilles mélangent genres, sources et tris. Tout semble avoir la même importance.

### Améliorations

- Limiter la barre visible à 3 contrôles :
  1. filtre actif ;
  2. bouton « Filters » ;
  3. listes « Source » et « Sort ».
- Déplacer les genres, langues, années et sources détaillées dans un panneau latéral ou une modale.
- N’afficher comme pastilles supprimables que les filtres réellement appliqués.
- Une seule pastille visible sur la page : le filtre actif.
- Les listes Source et Sort restent des menus discrets, sans cadre épais.

---

## 3. Boutons et actions

### Problème

« Watch » et « More info » sont deux pastilles concurrentes. « See all », « Update list » et « Télécharger » sont également traités comme des boutons pleins.

### Améliorations

- Une seule action pleine par zone : « Watch ».
- « More info », « See all » et « Update list » deviennent des liens texte.
- « Télécharger » peut rester un bouton discret avec icône, mais sans pastille jaune.
- Ne pas utiliser le jaune pour plusieurs actions simultanées.
- Sur le lecteur, « Suivant » reste en texte, « Télécharger » et « Options » en boutons discrets.

---

## 4. Cartes, affiches et grilles

### Problème

Chaque affiche, chaîne ou filtre ajoute une bordure. L’écran devient une accumulation de boîtes.

### Améliorations

- Supprimer les bordures et fonds de carte au repos.
- Conserver un survol ou un focus clavier léger.
- Pour Live TV, utiliser une grille de logos sans encadrement individuel.
- Laisser respirer les affiches avec un espacement régulier.
- Réduire légèrement la taille des tuiles de films et d’affiches d’environ 10 à 15 %, sans les rendre trop petites.
- Conserver le ratio 2:3 des affiches et un espacement régulier entre les tuiles.
- Ne pas ajouter de badge ou de pastille sur chaque carte sauf information essentielle.

---

## 5. Univers Live TV

### Problème

La grille actuelle encadre chaque chaîne et multiplie les pastilles de filtres et d’actions.

### Améliorations

- Layout en deux colonnes :
  - liste des chaînes à gauche, environ 340 px ;
  - lecteur d’aperçu à droite.
- Sur mobile, la liste devient un panneau repliable au-dessus du lecteur.
- Recherche par nom, catégorie ou pays.
- Filtres Pays et Catégorie via deux listes déroulantes.
- Onglets texte : All, Favourites, Recent.
- Chaînes regroupées par pays ou catégorie avec en-têtes repliables.
- Chaque ligne : logo, nom, pays/catégorie, bouton favori.
- Sélection : liseré jaune à gauche uniquement, sans cadre.
- Clic simple sur une chaîne : charger l’aperçu à droite.
- Double-clic sur une chaîne : ouvrir le lecteur en plein écran.
- Bouton plein écran accessible pour le tactile.
- Afficher le nom, la catégorie, le pays et le nombre de spectateurs sous le lecteur.

---

## 6. Options du lecteur

### Problème

Les onglets Sources, Qualité, Audio et Sous-titres sont des pastilles. Chaque source est également une boîte, y compris les doublons.

### Améliorations

- Remplacer les onglets pastilles par une navigation verticale à gauche.
- Onglet actif : liseré jaune de 2 px, sans fond.
- Sur mobile, les onglets passent en défilement horizontal.
- Afficher chaque source sous forme de ligne :
  - radio ;
  - nom ;
  - hébergeur ;
  - qualité.
- Source active : liseré jaune à gauche + radio remplie, sans grande boîte jaune.
- Regrouper les doublons d’un même hébergeur et afficher le nombre de liens disponibles.
- Ajouter un état de chargement pendant le rechargement.
- « Recharger les liens » et « Télécharger » deviennent des liens texte avec icône.

---

## 7. Bannières, heroes et traitement des images

### Problème

Les bannières et heroes sont trop hauts dans plusieurs univers. Ils repoussent les contenus sous la ligne de flottaison. L’effet estompe est aussi trop fort et masque les couleurs des images.

### Améliorations

- Réduire la hauteur des heroes et bannières de 350 px à environ 240 px pour tous les univers, pas seulement les films.
- Sur mobile, viser une hauteur de 220 à 240 px.
- Garder une seule action principale « Watch » ou l’action propre à l’univers.
- « More info » reste un lien texte.
- Réduire sensiblement l’effet estompe et le voile sombre sur les images.
- Remplacer le dégradé très opaque par un dégradé localisé derrière le texte, avec une opacité d’environ 55 à 65 %.
- Alléger le dégradé bas de bannière pour laisser apparaître les couleurs de l’image.
- Éviter le flou sur l’image ; privilégier un léger ombrage localisé si nécessaire pour la lisibilité.
- Ne pas ajouter de pastille « Featured » si une simple typographie suffit.

---

## 8. Adaptation mobile

### Améliorations

- Header simplifié : logo, recherche et profil.
- Univers en onglets texte avec défilement horizontal.
- Utilitaires dans les icônes d’en-tête ou la navigation basse.
- Navigation basse : Home, Recherche, Téléchargements, Profil.
- Filtres secondaires derrière le bouton « Filters ».
- Liste Live TV repliable.
- Lecteur prioritaire sur toute la largeur.

---

## 9. Style et tokens

> La couleur d'accent est réglable par l'utilisateur : voir la section 17 du cahier des charges. Partout où ce document dit « jaune », lire « couleur d'accent ».

### Couleurs

- Jaune : `#FACC15` — état actif et action principale uniquement.
- Noir : `#0B0F17`.
- Surface : `#111827`.
- Blanc : `#F8FAFC`.
- Texte secondaire : `#94A3B8`.
- Vert : `#22C55E` ou `#34D399` pour les éléments live ou positifs.

### Espacements

- Grille de base : 8 px.
- Header : 64 px.
- Espacement entre sections : 32 px.
- Rayons : 10–14 px pour les contrôles, 18–24 px pour les panneaux.

### Typographie

- Titre principal : 48–64 px.
- Titre de section : 28–36 px.
- Titre de carte : 16–18 px.
- Corps et navigation : 12–14 px.

---

## 10. Checklist de validation

- [x] Une seule pastille jaune visible par zone.
- [x] Les univers sont reconnus comme une navigation, pas comme des boutons.
- [x] Les utilitaires sont séparés des univers.
- [x] La barre de filtres affiche 3 contrôles maximum.
- [x] Les genres sont dans un panneau.
- [x] Une seule action pleine par carte ou section.
- [x] Les cartes n’ont pas de bordure au repos.
- [x] Live TV fonctionne en clic simple et double-clic.
- [x] Les sources du lecteur sont des lignes, pas des cartes.
- [x] Les doublons de sources sont regroupés.
- [x] Les tuiles de films sont réduites d’environ 10 à 15 %.
- [x] Tous les heroes et bannières font environ 240 px, pas seulement ceux des films.
- [x] L’effet estompe est réduit et les couleurs des images restent visibles.
- [x] Le rendu mobile reste lisible et sans entassement.

### Vérification (MISSA X TV 1.0.0, décembre 2026)

Testé à la télécommande (émulateur Android TV 720p) et au doigt (émulateur Pixel 8) ;
captures avant / après dans `docs/captures/` (`avant_*`, `apres_*`, `*_tel.png` pour le téléphone).

| Point | Où / comment |
|---|---|
| Une seule pastille jaune par zone | « Regarder » seul bouton plein ; filtre actif seule pastille ; onglets soulignés |
| Univers = navigation | Onglets texte soulignés (2 dp), sans fond |
| Utilitaires séparés | Filet vertical puis icônes Recherche, Téléchargements, Réglages, Profil |
| Barre de filtres ≤ 3 contrôles | Filtre actif · « Filtres » · listes Source et Tri |
| Genres dans un panneau | Boîte « Filtres » (lignes radio, nombre de titres) |
| Une action pleine par zone | Fiche : « Regarder » plein, le reste en liens (Favori, Bande-annonce, Source…) |
| Cartes sans bordure au repos | Contour 2 dp et agrandissement 1,05 au focus seulement |
| Live TV clic / double-clic | Téléphone : appui = aperçu, double appui ou « Plein écran » = plein écran ; TV : focus 1 s = aperçu, OK = plein écran |
| Sources en lignes | Menu du lecteur : radio, nom, hébergeur, qualité ; onglets verticaux |
| Doublons regroupés | Une ligne par hébergeur avec « N liens », liens détaillés sous la source en cours |
| Tuiles −12 % | Affiches 128 → 112 dp, vignettes 220 → 194 dp, ratio 2:3 gardé |
| Heroes ≈ 240 dp partout | Carrousels 240 dp (230 sur téléphone) ; fond de fiche en bandeau 240 dp |
| Estompe réduite | Voile localisé 62 → 45 % derrière le texte, dégradé bas léger, plus de flou |
| Mobile lisible | En-tête logo / recherche / profil, onglets + « Plus… », barre basse à 4 entrées, liste TV repliable |

Nombre de spectateurs (section 5) : aucune source ne le fournit ; le programme en cours (guide)
est affiché à la place sous l'aperçu.

---

## Prompt global à donner à Claude

Adapte l’interface Missa TV pour supprimer l’excès de pastilles, sans changer la structure du contenu ni les fonctionnalités.

RÈGLE GÉNÉRALE
Une pastille ne doit représenter qu’un état actif ou une action principale. Tout le reste doit être du texte, un soulignement, une icône ou un menu.

HEADER
- Remplace les pastilles des univers par des onglets texte.
- L’onglet actif garde uniquement un soulignement jaune de 2 px.
- Place Téléchargements, Profil et Paramètres à droite, en icônes séparées.
- Sur mobile, regroupe les univers secondaires dans « More ».

FILTRES
- Limite la barre à 3 contrôles : filtre actif, bouton « Filters », listes « Source » et « Sort ».
- Déplace les genres dans un panneau latéral ou une modale.
- N’affiche comme pastilles supprimables que les filtres appliqués.

BOUTONS
- Une seule action pleine par zone : « Watch ».
- « More info », « See all » et « Update list » deviennent des liens texte.

CARTES ET GRILLES
- Supprime les bordures et fonds de carte au repos.
- Conserve un survol ou un focus clavier léger.
- Réduis légèrement la taille des tuiles de films et d’affiches d’environ 10 à 15 %.
- Pour Live TV, utilise une grille de logos sans encadrement individuel.

LIVE TV
- Liste des chaînes à gauche, lecteur d’aperçu à droite.
- Recherche et filtres Pays/Catégorie.
- Chaînes regroupées avec en-têtes repliables.
- Clic simple : charger l’aperçu.
- Double-clic : plein écran.

LECTEUR
- Onglets Sources, Qualité, Audio, Sous-titres en navigation verticale.
- Sources en lignes avec radio, nom, hébergeur et qualité.
- Source active : liseré jaune et radio remplie.
- Regroupe les doublons par hébergeur.
- Recharger et Télécharger en liens texte.

BANNIÈRES, HEROES ET IMAGES
- Réduis la hauteur de tous les heroes et bannières de 350 px à environ 240 px, pas seulement ceux des films.
- Garde une seule action principale par univers.
- Réduis l’effet estompe et l’opacité du voile sombre à environ 55–65 %.
- Utilise un dégradé localisé derrière le texte, sans flouter l’image.
- Allège le dégradé bas pour mieux faire ressortir les couleurs de l’image.

STYLE
- Espacement basé sur une grille de 8 px.
- Header : 64 px.
- Rayons : 10–14 px pour les contrôles, 18–24 px pour les panneaux.
- Jaune #FACC15 réservé à l’état actif et à l’action principale.
- Fond #0B0F17, surfaces #111827, texte #F8FAFC, texte secondaire #94A3B8.

LIVRABLE
Modifie directement les composants existants, garde toutes les fonctionnalités, et fournis une capture avant/après des pages Movies, Live TV et du lecteur.

---

## 11. Adaptations pour MISSA X TV (à appliquer avec ce qui précède)

Ce document **prime sur la section 1 et la section 4 du cahier des charges** pour tout ce
qui touche à l'apparence. Les fonctionnalités du cahier des charges restent toutes.

- **Langue** : les libellés de ce document sont en anglais pour l'exemple. Dans l'appli,
  garder le français (et l'anglais en seconde langue) : Regarder, Plus d'infos, Voir tout,
  Filtres, Source, Tri, Mettre à jour la liste, Toutes, Favoris, Récentes, Plus…
- **Couleurs** : remplacer les jetons de `missax/.../ui/Theme.kt` par ceux de la section 9
  (jaune `#FACC15`, fond `#0B0F17`, surface `#111827`, texte `#F8FAFC`, secondaire `#94A3B8`,
  vert `#22C55E` pour le direct et les états positifs). Le rouge reste pour le badge
  « EN DIRECT ». En AMOLED, seul le fond passe au noir pur.
- **Focus à la télécommande** : les cartes n'ont plus de bordure au repos, mais l'élément
  qui a le focus doit **toujours** se voir de loin sur une TV : léger agrandissement (1,05)
  + contour fin clair (2 dp, blanc à 80 %) ou liseré jaune selon le cas. Ne jamais laisser
  un écran TV sans focus visible.
- **Clic simple / double-clic (TV Direct)** : sur TV il n'y a pas de double-clic.
  Téléphone et tablette : appui = aperçu à droite, double appui ou bouton plein écran =
  plein écran. TV : le focus sur une chaîne lance l'aperçu après 1 s, **OK** = plein écran.
- **Nombre de spectateurs** (TV Direct, section 5) : aucune source ne le fournit. Ne pas
  l'inventer ; afficher à la place le programme en cours (guide des programmes) s'il existe.
- **Heroes à 240 dp** : partout (Accueil et tous les univers), 220 à 240 dp sur téléphone.
  Actuellement 340 dp / 260 dp dans `UniverseScreen.kt`.
- **Tuiles** : réduire d'environ 12 % la largeur actuelle des affiches, ratio 2:3 conservé.
- **Badges** : retirer le badge « N sources » des cartes ; l'information reste dans la fiche.
  Garder seulement « EN DIRECT » et la barre de progression de reprise.
- **Captures avant / après** : prendre les captures (pages Films, TV Direct, lecteur) sur
  l'appareil connecté en ADB (`adb exec-out screencap -p > capture.png`) ou sur
  l'émulateur, et les ranger dans `docs/captures/` (avant = commit actuel, après = nouveau).
- Tester chaque écran **à la télécommande** (émulateur Android TV) et au doigt (téléphone)
  avant de pousser. La checklist de la section 10 doit être entièrement cochée.
