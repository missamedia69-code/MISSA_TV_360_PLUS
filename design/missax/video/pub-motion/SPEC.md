GOAL:    Le spectateur retient « toute la télé, le sport, la musique, la radio et les jeux dans une seule appli, 1 000 FCFA par mois, 24 h gratuites » et télécharge MISSA X TV.
OUTPUT:  HyperFrames, 3 fichiers racine : index.html 1920x1080 (site, YouTube), vertical.html 1080x1920 (Reels, Stories, pubs Meta), square.html 1080x1080 (fil Facebook/Instagram), 30 fps.
TIME:    38,0 s x 30 = 1140 images. Horloge = la voix off (assets/audio/pub.wav, 36,5 s), mots horodatés dans assets/audio/pub.transcribe.json.
LOOK:    Deux mondes qui s'opposent, puis la marque.
         - « Avant » : sol noir pur #000, écrans gris désaturés identiques, texte jaune #FFD60A.
         - « MISSA » : sol jaune marque #FFD60A plein, sans dégradé ; encre noire #000 ; l'appli (écrans réels sombres) dans une TV et un téléphone dessinés en CSS (cadre noir 14 px, ombre portée 0 40px 60px rgba(0,0,0,.35)).
         - « Offre » : sol vert marque #1FC02A, encre noire, tampon jaune.
         Titres : Montserrat 900 italique, -3 % d'interlettrage, 7-9 % de la hauteur ; lignes calmes Inter 700, 3,2 % de la hauteur.
         Accent : vert seulement pour l'offre ; jaune = la marque.
OBJECTS: une TV (écran 16:9, cadre fin noir, pied central), un téléphone (coins 9 % de la largeur, cadre noir), le logo MISSA X TV officiel (PNG), les vrais écrans de l'appli 1.0.5.
MOTION:  arrivée expo.out / power4.out 0,5-0,7 s ; caméra power2.inOut 0,6 s ; sortie/zoom-through power3.in 0,35 s ;
         ressort logo back.out(1.6) (≈ amortissement 0,7) ; changements d'écran = whip horizontal 0,28 s avec flou 14 px ;
         mot roulant (machine à sous) 0,22 s par changement.
SHOTS:
  0,00-3,40  Accroche. « STOP » jaune géant déjà à l'image 0, frappe ; 6 écrans gris identiques s'allument un par un (la même chose) ; ligne « Chaque mois. La même chose. » à 1,4 s.
  3,40-5,10  Révélation. Iris jaune depuis le centre (3,40) ; logo complet arrive en ressort sur « Missa » (3,84) ; zoom à travers le logo (4,75).
  5,10-15,25 Preuve. La TV arrive en grand ; l'écran change sur chaque mot dit (films 5,12 / séries 6,16 / chaînes 7,20 / sport 9,12 / musique 9,92 / podcasts 10,72 / radio 11,68 / jeux 12,56 / enfants 13,52) ; mot roulant à côté ; « 11 577 chaînes » (chiffre réel de l'appli) ; le téléphone rejoint la TV au sport (9,12) et suit les mêmes univers.
  15,28-17,0 Paiement. Les univers convergent dans l'écran, qui devient l'accueil ; titre « Une seule appli. ».
  17,04-19,8 Recherche. Gros plan sur le vrai champ de recherche de TV Direct, « Africa » se tape, la ligne Africa 24 s'allume.
  19,84-23,8 Fluidité. Le téléphone au centre joue RFI Monde ; les barres de réseau tombent de 4 à 1 (21,6), la lecture continue ; « Fluide, même en petit débit ».
  23,84-27,0 Essai. Inondation verte ; « 24 h » compte de 0 à 24 ; « d'essai gratuit ».
  27,04-31,5 Prix. « 1 000 FCFA / mois » (27,84) puis « 10 000 FCFA / an » (29,68).
  31,6-32,6  « 2 mois offerts » tamponné sur le prix annuel.
  32,72-38,0 Fin. Iris jaune ; logo en ressort ; bouton « Télécharger » + missatv.pages.dev ; « Ton écran mérite mieux. » tenu jusqu'à la fin (≥ 2,5 s).
BANNED:  vide bleu nuit avec petits éléments flottants ; lueurs, particules ; dégradés violets ; logo calé dans un coin ; trois cartes en ligne ; titres qui dérivent après être posés ; tout qui glisse vers le haut en fondu ; boutons ou écrans inventés.
QA:      0,0 (vignette non vide), 2,8 (écrans gris), 4,2 (logo), 7,8 (11 577 chaînes), 10,2 (TV + téléphone), 16,4 (une seule appli), 18,6 (recherche), 22,5 (barres réseau), 25,5 (24 h), 30,4 (deux prix), 32,2 (tampon), 36,5 (fin).
