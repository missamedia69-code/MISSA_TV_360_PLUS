# Audit de sécurité — MISSA TV 360 PLUS 4.9.8

Périmètre : application Android, serveur (Cloudflare Pages Functions + base D1), page /admin/
du site, application MISSA Admin, paiements, extensions. Lecture du code de la branche de
travail 4.9.8 (30 novembre 2026).

Légende : **Critique** (à traiter avant tout), **Élevé**, **Moyen**, **Faible**.
« Corrigé » = corrigé dans cette version ; « À décider » = demande un choix du responsable.

## Ce qui est déjà solide

- **Paiements** : notifications KPay et SasPay vérifiées par signature HMAC en temps constant,
  horodatage SasPay limité à 5 min (pas de rejeu), et état du paiement **relu auprès de
  SasPay** avant d'activer quoi que ce soit. Prix fixés par le serveur, jamais par l'appli.
- **Administration** : jeton comparé en temps constant ; la page /admin/ et MISSA Admin
  affichent les données des utilisateurs (modèle, messages, plantages) en texte brut
  (`textContent`), donc pas d'injection de code possible par un faux modèle d'appareil.
- **Codes d'appareil** : 6 caractères aléatoires (environ un milliard de possibilités) et au
  plus 10 essais ratés par heure pour l'association d'un 2e appareil.
- **Sauvegardes Android** : licence, jetons de connexion et catalogues exclus des sauvegardes
  cloud et des transferts d'appareil.
- **Navigateur intégré** : pas d'accès aux fichiers ; le pont « ajouter un dépôt » n'est
  branché que sur les écrans qui en ont besoin, pas sur les pages ouvertes par un lien.
- **Données personnelles** : empreinte de l'appareil hachée (l'identifiant Android brut ne
  quitte jamais l'appareil), aucun identifiant dans les rapports de plantage.

## Failles et risques

### 1. Critique — Les contenus protégés sont aussi publics sur GitHub
La liste des chaînes (`tv/chaines.m3u`) et la configuration des extensions
(`extensions/config.json`) sont dans le dépôt GitHub, qui est **public**. L'application les
lit d'abord sur le site (protégé par jeton), puis **sur GitHub en secours**. N'importe qui
peut donc les lire sans payer, ce qui rend la protection des contenus en partie inutile.
**À décider** : ne plus servir ces fichiers que par le site protégé (ou un stockage R2
privé), retirer le secours GitHub de l'application, et rendre le dépôt privé ou y retirer
ces fichiers (attention : l'historique Git les garde).

### 2. Élevé — Protection des contenus en mode « observation » seulement
Le serveur sert les contenus à tous et se contente de compter : en 7 jours, 224 accès sur 417
sans jeton. Le serveur ne note pas d'où ils viennent.
**Fait** : blocage d'un appareil précis depuis MISSA Admin (plus de jeton, message dans
l'appli). **Prochaine étape** : noter la version de l'appli des accès sans jeton, puis passer
la variable `MISSA_CONTENT_GATING` à `on` quand les anciennes versions auront disparu.

### 3. Élevé — Extensions installées et mises à jour sans vérification
Les extensions viennent de dépôts tiers et se mettent à jour toutes seules. Si l'auteur d'un
dépôt (ou quelqu'un qui pirate son compte) publie une version malveillante, elle est
installée chez **tous** les utilisateurs au prochain démarrage, avec les droits de
l'application. **À décider** : figer chaque extension sur une version et son empreinte
SHA-256 dans `config.json`, l'appli refusant tout fichier dont l'empreinte diffère. Les mises
à jour passeraient alors par vous (nouveau `config.json`).

### 4. Moyen — Essai gratuit renouvelable par une appli modifiée
L'essai est lié à une empreinte calculée par l'appli. Une copie modifiée de l'appli peut
envoyer une empreinte au hasard à chaque fois et obtenir un nouvel essai. Une limite par
adresse IP pénaliserait les vrais utilisateurs (les opérateurs mobiles partagent souvent une
même adresse entre beaucoup de clients). **À décider** ; piste raisonnable : avec la
protection des contenus activée (point 2), un essai « volé » ne donne que 24 h.

### 5. Moyen — Jeton d'administration sans limite d'essais
Aucune limite de tentatives sur les pages `/api/admin/...`. Le risque dépend de la longueur
du jeton. **Recommandé** : jeton aléatoire d'au moins 32 caractères (vous pouvez en changer
dans Cloudflare › Variables), et une règle de limitation Cloudflare (WAF › Rate limiting)
sur `/api/admin/*` (par exemple 20 requêtes par minute et par adresse).

### 6. Moyen — Faux codes d'appareil sur le formulaire de contact du site — **Corrigé**
La limite de 5 messages par jour et par appareil se contournait en inventant un code à chaque
envoi. Les codes inconnus comptent maintenant dans la limite commune des messages sans code.
Le formulaire de l'application, lui, est retiré (contact par e-mail).

### 7. Faible — Rapports de plantage anonymes sans limite par appareil
Au plus 300 rapports par heure pour tout le serveur, 1 000 gardés : quelqu'un pourrait noyer
les vrais rapports. Impact limité (diagnostic seulement). À surveiller.

### 8. Faible — Trafic HTTP non chiffré autorisé
`usesCleartextTraffic="true"` : nécessaire car beaucoup de chaînes TV et d'extensions sont
en `http://`. Les échanges avec le serveur MISSA, eux, sont tous en HTTPS. Accepté.

### 9. Faible — Jeton de contenu valable 12 h après un blocage
Un appareil bloqué garde l'accès jusqu'à l'expiration de son dernier jeton (12 h au plus).
Accepté ; on peut raccourcir la durée du jeton si besoin.

## Résumé des actions

| # | Sujet | Gravité | État |
|---|-------|---------|------|
| 1 | Contenus publics sur GitHub | Critique | À décider |
| 2 | Protection des contenus en observation | Élevé | Blocage par appareil fait ; activation à planifier |
| 3 | Extensions non vérifiées | Élevé | À décider |
| 4 | Essai renouvelable (appli modifiée) | Moyen | À décider |
| 5 | Jeton d'administration | Moyen | Réglage Cloudflare recommandé |
| 6 | Faux codes (contact) | Moyen | Corrigé |
| 7 | Rapports de plantage | Faible | À surveiller |
| 8 | HTTP non chiffré | Faible | Accepté |
| 9 | Jeton 12 h après blocage | Faible | Accepté |
