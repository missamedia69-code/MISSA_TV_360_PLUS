# MISSA X TV — recette avant publication (section 22.6)

À cocher sur **un vrai téléphone**, **une vraie box Android TV bon marché (1–2 Go)** et
**un émulateur sur PC**. ✅ fait et bon · ⚠️ fait avec réserve · ❌ problème · ⬜ à faire.

Émulateur : Android TV 720p (API 36), APK release signé avec la clé MISSA X TV,
décembre 2026. Les mesures détaillées sont dans `PERF_MESURES.md`.

| Point | Émulateur PC | Téléphone | Box TV 1–2 Go |
|---|---|---|---|
| Installation de l'APK release (com.missax.tv, clé MISSA X) | ✅ | ⬜ | ⬜ |
| Démarrage à froid (cible 1,5 s) | ✅ 0,54 – 0,66 s jusqu'à l'image de chargement | ⬜ | ⬜ |
| Écran de chargement : image, « Chargement des extensions… n/N », « Continuer » | ✅ | ⬜ | ⬜ |
| Langue à la première ouverture, changement immédiat | ✅ | ⬜ | ⬜ |
| Coordonnées : case obligatoire, numéro selon le pays, QR code TV, « Plus tard » | ⚠️ contrôles bons ; envoi non testé (`/api/contact` pas encore en ligne) | ⬜ | ⬜ |
| Chaque univers s'ouvre (parcours des 11 univers) | ✅ | ⬜ | ⬜ |
| Lecture film / série | ⚠️ lancement vu, lecture complète à refaire | ⬜ | ⬜ |
| Lecture chaîne TV (aperçu et plein écran) | ✅ aperçu Sports (ADO TV) | ⬜ | ⬜ |
| Lecture radio | ⬜ | ⬜ | ⬜ |
| Zapping | ⬜ | ⬜ | ⬜ |
| Téléchargement (file d'attente, lecture hors ligne) | ⚠️ file vue, lecture hors ligne non testée | ⬜ | ⬜ |
| Profil enfant + code PIN | ⬜ | ⬜ | ⬜ |
| Essai → écran de blocage | ✅ (essai de 24 h terminé sur l'émulateur) | ⬜ | ⬜ |
| Paiement → déblocage | ⬜ (paiement réel : propriétaire) | ⬜ | ⬜ |
| `app=missax` sur `/api/*` et jeton `X-Missa-Token` sur les contenus (22.1) | ✅ journal `MissaXNet` | ⬜ | ⬜ |
| Mise à jour intégrée (22.2) : canal `?app=missax`, refus d'un autre paquet | ⚠️ code et refus vérifiés ; le serveur sert encore l'APK 360 PLUS sur ce canal | ⬜ | ⬜ |
| Noël : logo à bonnet, icône et bannière du lanceur (date au 1er décembre) | ✅ (émulateur au 5 décembre) | ⬜ | ⬜ |
| Couleurs du thème (6 couleurs, par profil, immédiat) | ✅ | ⬜ | ⬜ |
| Sports : deux onglets, « Où regarder », favoris | ✅ | ⬜ | ⬜ |
| Gestionnaire d'extensions (ajout de dépôt, installation, test) | ✅ | ⬜ | ⬜ |
| Bannières publicitaires (affichage, clic, « Publicité ») | ⚠️ testé avec des bannières factices ; `/api/promos` pas encore en ligne | ⬜ | ⬜ |
| Android 6 (API 23) | ⚠️ lint sans erreur `NewApi`, racines Let's Encrypt ajoutées ; pas d'image API 23 pour le lancer | ⬜ | ⬜ |
| Mémoire sur box 1 Go | ⚠️ mode léger renforcé (tampon, images, requêtes) ; PSS 467 Mo en mode normal sur émulateur | — | ⬜ |
| Télécommande : flèches toujours actives (clavier Gboard de l'émulateur à surveiller) | ⚠️ | ⬜ | ⬜ |

## Points ouverts côté serveur (autre session)

- `/api/version?app=missax` sert encore l'APK de MISSA TV 360 PLUS (l'appli le refuse).
- `/api/promos`, `/api/promo-event`, `/api/contact` et la page `/contact-appareil` répondent
  `not_found` en production (code présent dans `cloudflare/`, pas encore déployé).
- `extensions/config.json` : la copie de secours sur GitHub répond 404.

## Points ouverts côté propriétaire

- 2 copies de la clé de signature hors du PC (`MISSAX_CLE_SIGNATURE.md`).
- Secrets GitHub `MISSAX_*` pour le workflow `missax.yml`.
- Essai de 12 h : la durée vient du serveur. Mettre la variable GitHub `MISSA_TRIAL_MINUTES` à `720`
  (recopiée en `TRIAL_MINUTES` sur Cloudflare). Attention : elle vaut pour tous les appareils du serveur,
  MISSA TV 360 PLUS compris, tant que le serveur ne distingue pas `app=missax`.
- Recette sur un vrai téléphone et une vraie box.
