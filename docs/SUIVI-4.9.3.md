# MISSA TV 360 PLUS : suivi des améliorations (mise à jour du 24/11/2026)

Ce document résume tout ce qui a été demandé, fait ou laissé en attente pendant la session de
travail du 21 au 24 novembre 2026. Il sert de point de départ pour la prochaine session.

## Où on en est

| Élément | État |
|---|---|
| Version en ligne (site et mise à jour intégrée) | **4.9.7** (code 89), publiée le 25/11/2026 |
| Contenu | 4.9.3 (jeton d'accès), 4.9.4, 4.9.5 (rapports box, téléphone, audit TV, accueil, Sports, écran pivoté), 4.9.6 (chargement par univers, chaînes fusionnées, rappels de mise à jour), 4.9.7 (Android 6) ; MISSA Admin 2.2 |
| Dépôt « AMSC French » | retiré de la configuration publiée |
| Application administrateur | **MISSA Admin 2.1** (dossier `outils-admin/`, workflow « Application MISSA Admin (APK) ») |
| Dépôt GitHub | privé depuis le 21/11/2026 |

---|---|
| Version en ligne (site et mise à jour intégrée) | **4.9.2** (code 84), publiée le 24/11/2026 |
| Version suivante | **4.9.3** (code 85), prête, **pas encore fusionnée ni publiée** |
| Branche de travail | `ccr-b413e096-ec1f1e` |
| Demande de fusion de la 4.9.3 | **#69** (compilation, tests et lint au vert) |
| Dépôt GitHub | privé depuis le 21/11/2026 |

**Pour publier la 4.9.3 :** fusionner la demande #69, puis lancer le workflow « Publier une
version (APK) » avec la version `4.9.3`.

---

## 1. Améliorations demandées et faites

### Version 4.9.2 (publiée)
- **Jeux sur box TV et téléviseurs** : mode d'image « fluide » automatique (sans filtre de
  netteté), image calculée en 720p au plus (540p sous 1,3 Go), priorité d'affichage, mode
  « performances soutenues ». Menu pause : **Qualité d'image** (Automatique / Fluide / Nette).
- **Écran de chargement au premier lancement** : écran plein avec vrai pourcentage
  (configuration, installation des sources, chargement), tactile et télécommande bloqués
  jusqu'à 100 %, bouton « Continuer quand même » sans réseau ou après 4 min.
- **Chaînes TV** : format réel du flux détecté pour les adresses sans extension ;
  **63 chaînes mortes retirées** (1 092 → 1 029) ; vérification automatique chaque lundi
  (workflow « Vérifier les chaînes TV »).
- **Suivi des désinstallations** : signe de vie quotidien en arrière-plan ; /admin/ affiche
  « ont encore l'application », « sans nouvelles 3 à 7 jours », « probablement désinstallée ».
- **Extensions** : MegaProvider retiré (il réinstallait tous les dépôts à chaque démarrage).
- **CI** : le quota de stockage plein de GitHub (dépôt privé, 500 Mo) ne fait plus échouer
  les contrôles.

### Version 4.9.3 (prête, demande #69)
- **Contenus protégés par un jeton d'accès** : le serveur ne sert la liste des chaînes, la
  configuration des extensions et les jeux qu'aux appareils en essai, abonnés ou en délai de
  grâce. Une application modifiée ne reçoit plus rien.
  - Démarre en mode **surveillance** (`log`) : tout est servi mais compté.
  - /admin/ → « Protection des contenus » : % de demandes avec jeton et versions en circulation.
  - **Quand le % approche 95 %** : GitHub → Settings → Secrets and variables → Actions →
    Variables → `MISSA_CONTENT_GATING` = `on`, puis relancer « Site vitrine (Cloudflare Pages) ».
    Pour revenir en arrière : mettre `log` (ne pas supprimer la variable).
- **84 nouvelles chaînes gratuites et officielles** (1 029 → 1 113) : ORTB, RTB, Espoir TV,
  BFM TV, RMC Découverte, L'Équipe, Medi 1 TV, AL24 News, TV5Monde Europe, Noovo, chaînes
  régionales belges et suisses… Écartées : chaînes payantes et 16 rediffusions par des tiers
  (M6, France 3, Gulli, CNews, LCP…).
- **Jeux qui rament sur box et télé** : cause probable = écran réglé en **50 Hz** (les jeux
  tournent à 60 images/s). La 4.9.3 passait l'écran en **60 Hz** pendant le jeu ; **retiré en
  4.9.5** (sur téléviseur, les jeux restaient bloqués sur « Lancement… »). Réglage manuel
  possible : Paramètres de la box → Affichage → 60 Hz.
- **Musique et podcasts** :
  - plantage à l'ouverture d'un podcast corrigé (flux RSS limité à 1,5 Mo, erreurs rattrapées) ;
  - erreurs de chargement en arrière-plan rattrapées dans Musique, Radio, Documentaires,
    Jeunesse (plus de fermeture de l'application) ;
  - **un lecteur par univers** : un podcast n'apparaît pas dans Musiques et inversement ; lancer
    une musique arrête le podcast (et inversement) ; mini-lecteur du bas masqué dans Musiques
    et Podcasts.

### Version 4.9.4 (en cours, branche `ccr-623bf990-iyphlg`, au-dessus de la 4.9.3)
- **Bloc FR « pjoejspro » retiré** (278 chaînes, 1 113 → 835) et fichier source supprimé du dépôt.
- **Enfants et Docs & Live : enchaînement automatique** : à la fin d'une vidéo, le lecteur passe
  à la suivante de la même rangée, puis aux autres rangées (40 vidéos au plus). La vidéo suivante
  est préparée vers 90 % de la vidéo en cours. Boutons « suivant / précédent » du lecteur actifs.
- **Écran noir au démarrage** : le catalogue gardé sur l'appareil était effacé tant que les
  extensions n'étaient pas chargées. Il reste maintenant affiché pendant ce temps.
- **Plantages remontés au serveur** (anonymes) : /admin/ → « Plantages de l'application ».
  Sur Android 11 et plus, les fermetures par Android faute de mémoire sont aussi remontées.
  Sert à trouver la cause du plantage de l'univers Séries sur la télé.
- **Mises à jour plus légères** : chaque publication produit l'APK complet (site, GitHub,
  s'installe partout) et un APK par processeur. La mise à jour intégrée prend celui du
  processeur de l'appareil (Android le donne exactement), sinon l'APK complet. Le site garde
  l'APK complet : le navigateur ne permet pas de connaître le processeur à coup sûr.

### Version 4.9.5 (en test sur la box S96 Mini)
D'après le rapport de mesure en usage réel (box S96 Mini, Android 10, 2 Go, 24/11/2026) :
- **Jeux bloqués sur « Lancement… »** : depuis la 4.9.3, une accolade mal placée faisait que
  la fonction qui démarre le jeu n'était jamais appelée (moteur jamais chargé). Corrigé. Le
  passage automatique de l'écran en 60 Hz est aussi retiré ; un jeu sans image au bout de 45 s
  affiche un message.
- **« L'application ne répond pas » (ANR)** : le tri du catalogue tournait sur le fil de
  l'interface et recalculait des expressions régulières à chaque comparaison. Il tourne
  maintenant en arrière-plan, une seule fois par titre.
- **Catalogue retraité à chaque retour à l'accueil** (après 5 min) : gardé maintenant tant
  que les copies des extensions sont valables (3 h en Wi-Fi).
- **Radio bloquée sur « Connexion au flux audio… »** : l'erreur d'une station morte était
  écrasée ; corrigé, et une station muette passe en erreur au bout de 20 s.
- **Recherche des liens vidéo sans fin** : limitée à 45 s ; sans lien, un message s'affiche.
- **Image dans l'image** : plus d'appel (ni d'erreur) sur les box qui ne la gèrent pas.

Puis d'après le rapport sur téléphone (Galaxy S22 Ultra, APK de test `ac156f…`) — jeux et
absence d'ANR confirmés :
- **Radio ou musique qui continue pendant un jeu** : mise en pause à l'ouverture du jeu, et le
  jeu prend la priorité audio d'Android.
- **Chargements du catalogue qui se chevauchent / se relancent** : la liste des extensions est
  comparée sans tenir compte de leur ordre de chargement ; une récolte en cours n'est plus
  annulée et recommencée ; au démarrage, l'accueil vérifie lui-même toutes les 3 s si les
  extensions sont prêtes.
- **Téléchargement qui échoue sans message** : « Échec du téléchargement » s'affiche.
- **Faux « Aucun lien trouvé »** quand un lien existe mais ne se lit pas : remplacé par
  « Lecture impossible : la source ne répond pas correctement… ».

Puis, toujours d'après le rapport sur téléphone, les points restants :
- **Écran éteint** : le catalogue ne se charge plus quand l'application est cachée (Android lui
  coupait le réseau et toutes les extensions échouaient). Il reprend au retour à l'écran, et une
  extension qui a échoué pendant la mise en veille est réessayée une fois.
- **Extensions toujours en panne** (Yakmov…) : après 2 échecs de suite, mises de côté 2 h, puis
  6 h, puis 24 h ; une seule réussite efface tout ; « Tirer pour actualiser » réessaie tout.
  Le dépôt « AMSC French » (Coflix, Wiflix, 1Jour1Film, Frembed…) est retiré de la configuration.
- **Processeur et mémoire** : le catalogue intermédiaire est retrié toutes les 5 s (au lieu de
  2 s) après les 3 premiers affichages ; une table de sources qui ne se vidait jamais est bornée.
- **Fermeture du lecteur** : l'image est détachée avant l'arrêt du décodeur (fin des erreurs
  « slot not owned » et des gels à chaque fermeture) ; idem à l'arrêt d'un clip musical.
- **Bande-annonce YouTube** qui se lançait en même temps que le film : plus chargée quand la fiche
  est ouverte pour lancer directement la lecture.
- **Chaînes en direct** : plus d'aperçus de navigation (le générateur interrogeait le flux en même
  temps que le lecteur) ; erreur « index hors limites » du générateur corrigée.
- **Yacine TV** : caractères invisibles retirés des en-têtes (« Referer ») au lieu d'un refus.
- **Démarrage sur téléphone** : plus de requêtes aux services Android TV (seulement sur télé/box,
  et hors du fil d'affichage).
- **Images** : logos SVG affichés ; miniatures YouTube « _custom » remplacées par une miniature
  qui existe toujours ; position des messages appliquée sur Android 11+.

Puis d'après le test sur télé 512 Mo (APK de test `34f148…`) :
- **Accueil « en vrac »** : la liste des films et séries les plus regardés de la semaine puis
  les plus populaires du moment (TMDB) est lue toutes les 12 h. « Tendances & Nouveautés »
  ne montre plus que ces titres (du plus au moins populaire), complétés par les sorties de
  l'année ; le grand bandeau les présente d'abord ; dans l'Accueil, Films et Séries, chaque
  rangée commence par les titres en vogue, puis les plus récents.
- **Dépôt « AMSC French » toujours présent** : l'APK lit la configuration publiée sur le site,
  qui n'est mise à jour qu'après passage sur `main`.

Puis d'après l'audit sur télé 512 Mo (MediaTek, Android 9, sans services Google), points
traités :
- **Recherche piégée à la télécommande** (P2) : « Bas » depuis le champ mène aux catégories
  puis aux résultats affichés ; après validation, le focus quitte le champ.
- **Recherche lente et gels** (P1/P4) : 3 extensions à la fois sur appareil léger (8 sinon),
  12 s au plus chacune ; résultats au fil des réponses.
- **Fiche bloquée sur le squelette** (P3) : erreur avec « Réessayer » au bout de 25 s.
- **Image dans l'image / Chromecast** (P11) : PiP abandonnée après le premier refus de
  l'appareil ; Chromecast jamais initialisé sans services Google.
- **Libellés** (P9) : « Aucune trace trouvée » → « Pas de résumé disponible » ; bouton liste
  « Aucun » → « Ma liste ».
- **Contenu** (P13) : titres surtout en arabe/chinois/coréen après les autres et jamais en tête
  du bandeau ; une même série une seule fois par rangée ; accroche publicitaire des sites
  retirée des résumés.

Puis le reste de l'audit :
- **Faux contours de focus** (P6) : le contour vert ne réapparaît plus sur un ancien élément
  (« Accueil ») ; onglets et loupe restylés quand le curseur part ; champ de recherche avec
  contour ; pendant le chargement d'une fiche, le curseur ne va plus sur le mini-lecteur, et
  va sur « Réessayer » en cas d'échec.
- **Accueil noir 4 à 7 s** (P7) : la dernière mise en page de l'univers est réaffichée tout de
  suite, puis remplacée par la nouvelle.
- **Rangée collée en bas** (P8) : une rangée qui arrive dans le dernier tiers remonte à ~1/5
  de l'écran ; la hauteur du mini-lecteur est retirée de la zone visible.
- **Barre d'onglets** (P10) : en remontant du contenu, le curseur arrive sur l'onglet actif ;
  marges élargies pour que « Accueil » ne soit plus coupé par le fondu.
- **Mémoire / affiches vidées** (P5) : cache d'images gardé (15 % du tas sur appareil léger) ;
  images TMDB « originales » ramenées à 780 px.
- **Lettres en gras** (P12) : ligatures et variantes contextuelles de la police désactivées.
- **Finitions** (P14) : bouton « Écouter / Pause » selon la lecture ; touche Recherche de la
  télécommande → écran de recherche.

Non fait (volontairement) : noms d'extensions nettoyés dans la recherche (le nom sert de clé au
bouton « Voir plus ») ; premier OK du lecteur (changement de comportement à valider) ; bouton
« Film » des chaînes WITV (l'extension les déclare comme films).

Puis, à la demande (captures d'une autre application de sport) :
- **Programme des matchs** (univers Sports → bouton « Programme des matchs ») : carrousel
  « À la une » de grandes cartes aux couleurs des équipes qui défile tout seul ; choix du sport
  (Football, Basket, Combat, F1) et de l'état (Tous, En direct, À venir, Terminés) avec le nombre
  de matchs ; matchs jour par jour avec compétition, heure locale, logos, score, minute de jeu
  ou temps restant avant le début. Source : tableau des scores public d'ESPN (sans clé, non
  officiel : peut changer). Compétitions de football suivies : Ligue des champions, CAN,
  CDM et qualifications Afrique, Ligue des champions CAF, grands championnats européens,
  Ligue 1/2, coupes nationales… Un appui cherche la diffusion dans les extensions (les deux
  équipes citées) ; sinon, proposition de recherche.
- **« Football en direct » sans football américain** (NFL, NCAA) : rangé avec les autres sports.

- **Affiches de films en paysage à l'accueil** : un seul titre « direct » dans une rangée la
  faisait passer entièrement en paysage. Le format suit maintenant la majorité des titres.

- **Tuiles « Explorer les univers »** : nombres en vert, même hauteur pour toutes les tuiles
  (titres alignés), icône dans une pastille ; Docs & Live et Jeunesse affichent leurs vidéos,
  Podcasts ses émissions (avant : aucune valeur, tuile plus basse).

- **Sports, après essai** : l'onglet Sports s'ouvre directement sur le programme des matchs
  (les rangées de vidéos des extensions sont dans « Toutes les diffusions ») ; chaque match est
  relié à ses diffusions (deux équipes citées, « live » d'abord pour un match en cours) :
  « ▶ Regarder » lance la meilleure directement, même avant le début (page d'attente de la
  source), appui long pour en choisir une autre, sinon « Lien bientôt » ; filtre « Avec lien » ;
  cartes « À la une » et cartes de match plus petites, petites pastilles alignées, noms courts
  des équipes (« Celtics »).

- **Écran pivoté / tablettes** : téléphone à l'horizontale (moins de 480 dp de haut) et écrans
  très larges (840 dp et plus) : menu principal en colonne à gauche (icônes) au lieu de la barre
  du bas, logo « MISSA TV » masqué ; contenu, barre des univers et mini-lecteur décalés.
  Programme des matchs : à l'horizontale, sports, filtres et boutons sur une seule ligne ; matchs
  sur 2 colonnes à partir de 600 dp de large (3 à partir de 1 100 dp).

### Version 4.9.6 (publiée le 25/11/2026)
- **Chargement** : à l'ouverture, le catalogue gardé sur l'appareil s'affiche et n'est plus
  retraité tant qu'il est récent (6 h en Wi-Fi, 12 h en données mobiles) et que les extensions
  n'ont pas changé. Un rechargement ne retélécharge que les extensions de l'univers affiché ;
  les autres reprennent leur copie (ou attendent qu'on ouvre leur univers). Changer d'univers
  interrompt le chargement en cours (ce qui a été lu reste gardé). Sports et TV Direct : copies
  de 30 min ; « Actualiser » du programme des matchs relit aussi les extensions de sport.
  Tirer pour actualiser recharge l'univers affiché. Non fait : rechargement de nuit en
  arrière-plan (il faudrait charger les extensions application fermée).
- **Logos du programme des matchs** : club sans logo chez ESPN (CR Belouizdad, AS Douanes…) →
  écusson aux initiales (« CRB », « DOU ») au lieu du logo d'une autre équipe resté sur la
  carte recyclée (Galatasaray, Aston Villa). Logo de compétition absent : rien.
- **TV Direct : une seule tuile par chaîne** : les doublons (liste du dépôt + extensions, ou
  plusieurs extensions : « beIN Sports 1 » ×3-4) sont fusionnés d'après le nom normalisé
  (sans HD/FHD/1080p/FR/[Geo-blocked]…, le numéro reste : beIN Sports 1 ≠ 2 ; mêmes noms de
  pays différents dans la liste du dépôt restent séparés). Pastille « N sources ». Au clic, le
  lecteur essaie les sources dans l'ordre : celle qui a marché la dernière fois, puis la liste
  du dépôt, puis les extensions de la plus fiable à la moins fiable. Erreur ou pas d'image en
  12 s → source suivante (« Source 2 sur 4… ») ; toutes en échec → « Chaîne indisponible pour
  le moment ». Automatique pour toute source ajoutée plus tard dans `extensions/config.json`.
  Noms comparés mot à mot dans n'importe quel ordre : « beIN SPORTS 3 France » = « beIN France
  3 », « beIN SPORTS XTRA 1 » = « beIN XTRA 1 » ; FR / French / France = même version.
- **Logos radio de l'accueil en miniature** (cartes paysage « Musiques, Podcasts & Radio ») :
  marges du logo calculées avec la taille finale de la carte (et non celle de la carte
  recyclée), cadrage de l'image recalculé, logo décodé à la taille du cadre. Nom affiché sous
  la carte (téléphone) : logo centré.
- **Rappels de mise à jour, sans insister** : à l'ouverture, une nouvelle version est proposée
  **une seule fois** (même si on ferme la fenêtre) ; ensuite l'appli n'insiste plus. Les
  rappels suivants viennent de l'administrateur : MISSA Admin › Outils › « Envoyer un rappel »
  → notification sous 24 h (signe de vie quotidien) et fenêtre réaffichée une fois à la
  prochaine ouverture, même après « Ignorer ». À partir de la 4.9.6.
- **Appareils** : l'appli envoie aussi la version d'Android ; le serveur garde le pays de
  connexion (Cloudflare, sans l'adresse IP). Politique de confidentialité mise à jour.

### MISSA Admin 2.2
- **Liste des appareils** (Outils › Voir la liste, ou toucher un chiffre du tableau de bord) :
  code, modèle, Android, pays, version, installée / vue, état (abonné, essai, bloqué), fin
  d'abonnement, nombre d'appareils et payeur. Filtres : tous, abonnés, en essai, bloqués,
  sans nouvelles, pas à jour ; recherche par code ou modèle ; « Offrir des jours » au toucher.
- **Rappel de mise à jour** : part des appareils à jour, « Voir les appareils pas à jour »,
  « Envoyer un rappel ». Nouvelles adresses serveur : `/api/admin/devices`,
  `/api/admin/update-reminder` (actives après publication du site depuis `main`).

### Version 4.9.7 (publiée le 25/11/2026)
- **Android 6** : le tri de l'accueil (titres surtout non latins en dernier, 4.9.5) utilisait
  Character.UnicodeScript, absent avant Android 7 : risque de plantage de l'accueil sur Android 6.
  Remplacé par un test des plages Unicode latines. Relevé par Android Lint (contrôle
  « Artifact Build », qui échouait aussi faute de référence d'API de la bibliothèque à jour).
- **SasPay** (serveur) : un essai refusé par l'opérateur ne clôt plus le paiement ; un
  2e essai réussi sur la même page active bien l'abonnement.

### Site et administration
- Dépôt passé en **privé** ; mentions légales : code source (GPL-3.0) fourni sur demande.
- **Pixel Meta** (identifiant 1949482769368544) avec bandeau d'accord ; événement Lead sur
  « Télécharger l'APK ». Vérifié : le site envoie bien PageView et Lead à Meta.
- **Provenance des téléchargements** sans cookie : liens `?src=facebook`, `?src=whatsapp`…
- **/admin/** : statistiques en langage simple, détail par heure / jour / pays / provenance /
  modèle d'appareil.
- Mot de passe administrateur (`MISSA_ADMIN_TOKEN`) changé le 23/11/2026.

---

## 2. En attente de décision

1. **Publier la 4.9.3** (demande #69), après la fin des tests sur appareils.
2. ~~Bloc FR « pjoejspro »~~ : **retiré en 4.9.4**. À remplacer plus tard par d'autres chaînes.
3. **Chaînes de sport** : pas de lien officiel gratuit pour les grands matchs (droits exclusifs).
   Proposé : chaînes sportives gratuites et officielles (Red Bull TV, chaînes de clubs…) et une
   rangée « Directs officiels » YouTube des fédérations dans l'univers Sport.
4. **Activer le blocage des contenus** (`MISSA_CONTENT_GATING = on`) après publication de la
   4.9.3, quand /admin/ montre ~95 % de demandes avec jeton.

---

## 3. Idées d'amélioration proposées (non commencées)

- **Taille de l'APK (72 Mo)** : x86 gardé dans l'APK du site ; APK par processeur pour les
  mises à jour (fait en 4.9.4). La compression du code (R8) est déconseillée : elle casserait
  des extensions.
- **Alléger le démarrage sur petits appareils** (512 Mo) : charger moins d'extensions, ou les
  charger à l'ouverture de l'univers concerné.
- **Mise à jour des outils** : wrangler 3 → 4, actions GitHub en Node 20.
- **Autres plateformes** (ordre conseillé) : 1) application web installable (PC, iPhone,
  navigateurs) avec TV, radio, podcasts ; 2) « MISSA TV Lite » pour Android 4.4–5 ;
  3) application PC native ; 4) iPhone sur l'App Store (sans extensions ni chaînes non
  autorisées, règles d'Apple).

---

## 4. Publicité Meta (pour mémoire)

- Compte publicitaire : **MISSA Business** ; page : **MISSA MEDIA**.
- Réglages conseillés : objectif Trafic (vues de la page de destination), Android uniquement
  (version 6.0 minimum), Facebook + Instagram + WhatsApp (Fils, Stories / Statut / Reels), sans
  Audience Network ni Messenger ; budget global ; lien `https://missatv.pages.dev/?src=facebook`.
- Pays conseillés : Cameroun, Côte d'Ivoire, Sénégal, Gabon ; ensuite Bénin, Togo, Congo.
- Textes : mettre en avant radios, podcasts, chaînes gratuites, jeux ; **pas** d'affiches de
  films ni de logos de chaînes payantes (risque de refus Meta).
- Adspirer (outil pour gérer les pubs depuis Claude) : relié au compte, mais ne voit pas la
  page MISSA MEDIA. À reconnecter depuis adspirer.ai/connections en cochant la page.

---

## 5. Pour la prochaine session

Commencer par : « Lis `docs/SUIVI-4.9.3.md` sur la branche `ccr-b413e096-ec1f1e` (ou sur
`main` si elle a été fusionnée), puis continuons. » Ensuite, donner les nouveaux problèmes
constatés pendant les tests, un par un.
