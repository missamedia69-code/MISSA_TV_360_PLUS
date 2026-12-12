# Essai de 24 h, abonnement et paiements SebPay

## Comment ça marche

1. **Premier lancement** : l'application envoie au serveur une empreinte de l'appareil
   (jamais l'identifiant brut) et le modèle. Le serveur note la date : c'est le début de
   l'essai gratuit de **24 h**. Réinstaller l'application ne relance pas l'essai.
2. **Fin de l'essai** : blocage immédiat. L'écran affiche le code de l'appareil
   (ex. `MISSA-7K2Q9P`) et :
   - sur **TV**, un QR code à scanner avec le téléphone ;
   - sur **téléphone / tablette**, un bouton « Payer et activer ».
   Les deux ouvrent `https://missatv.pages.dev/activer/?code=…`.
3. **Paiement** : de **1 à 9 mois** à 1 000 FCFA le mois (30 jours par mois payé), ou
   **1 an** (365 jours) pour 10 000 FCFA ; au-delà de 9 mois, c'est la formule 1 an. Le
   client paie sur la page sécurisée de SebPay (il choisit son pays, son opérateur Mobile
   Money et saisit son numéro ; après un refus, il peut réessayer sur la même page pendant
   30 minutes). Un nouveau paiement s'ajoute à la date de fin de l'abonnement en cours.
4. **Activation automatique** : SebPay prévient le serveur (webhook signé), le serveur
   relit la session chez SebPay avant d'activer (le webhook seul ne suffit pas), l'écran de
   blocage vérifie toutes les 5 s et se ferme tout seul.
5. **2 appareils par abonnement** : sur la page « Activer » du 2ᵉ appareil, rubrique
   « J'ai déjà un abonnement », on entre le code de l'appareil qui a payé. Un appareil
   inactif depuis 30 jours libère sa place.
6. **Expiration** : 1 jour de grâce (rappel à l'ouverture), puis blocage.
7. **Hors connexion** : l'application fonctionne 3 jours sans vérification, puis demande
   une connexion.

Tant que le blocage n'est pas activé (étape 4 ci-dessous), **l'application reste libre**,
même si le serveur est en ligne.

## Mise en service (une seule fois)

Le serveur (dossier `cloudflare/`) est publié avec le site par le workflow
« Site vitrine (Cloudflare Pages) ». La base de données D1 `missatv` est créée
automatiquement.

1. **SebPay** (`https://app.sebpay.africa`), page **API développeur** :
   - générez vos clés : clé publique `pk_test_…` / clé secrète `sk_test_…` sur le serveur
     de test (sandbox), puis `pk_live_…` / `sk_live_…` sur le live (KYC validé exigé).
     La clé secrète n'est affichée qu'une fois : copiez-la aussitôt ;
   - générez le **secret de signature des webhooks** (`whsec_…`), affiché une seule fois ;
   - rien d'autre à demander : le checkout hébergé n'a besoin ni d'autorisation « API
     directe », ni d'adresse IP déclarée. L'adresse du webhook
     (`https://missatv.pages.dev/api/sebpay-webhook`) est envoyée par le serveur à chaque
     paiement ;
   - si vous limitez la clé publique à certains sites, ce n'est pas gênant : le serveur
     envoie toujours les deux clés.
2. **GitHub → Settings → Secrets and variables → Actions → New repository secret** :
   | Nom | Valeur |
   |---|---|
   | `SEBPAY_PUBLIC_KEY` | clé publique SebPay (`pk_test_…` ou `pk_live_…`) |
   | `SEBPAY_SECRET_KEY` | clé secrète SebPay (`sk_test_…` ou `sk_live_…`) |
   | `SEBPAY_WEBHOOK_SECRET` | secret de signature des webhooks (`whsec_…`) |
   | `MISSA_ADMIN_TOKEN` | (facultatif) un long mot de passe à vous, pour offrir des jours |

   Le serveur choisit tout seul le serveur SebPay d'après la clé publique : `pk_live_…` →
   `https://newapi.sebpay.bj/api/v1`, sinon la sandbox `https://api.sandbox.sebpay.bj/api/v1`.
   Le secret facultatif `SEBPAY_API_URL` remplace cette
   adresse si SebPay vous en donne une autre.
3. **Tester** avec les clés de test : onglet **Actions → Site vitrine (Cloudflare
   Pages) → Run workflow**, puis ouvrez `https://missatv.pages.dev/activer/?code=…` avec le
   code affiché par l'application.
4. **Activer le blocage** : même écran GitHub, onglet **Variables** → **New repository
   variable** `MISSA_LICENCE_ENFORCED` = `1`, puis relancez le workflow. Pour tout libérer
   (panne, promotion), mettez `0` et relancez.
5. Passez aux clés live quand SebPay a validé votre KYC : mettez à jour les **trois**
   secrets (les clés et le secret webhook du live sont différents de ceux du test) et
   relancez le workflow.

KPay (ancien prestataire, paiements `MTV-…`) est retiré du code : ses paiements restent
dans la base pour la comptabilité. Les secrets `KPAY_*` du dépôt GitHub et de Cloudflare ne
servent plus et peuvent être supprimés.

## Clients hors d'Afrique : clés de licence Chariow (carte bancaire)

L'Afrique paie par Mobile Money (SebPay). Ailleurs (Europe, Amérique…), le client achète
une **clé de licence** sur la boutique Chariow « Missa Media »
(`https://toebdnww.mychariow.com`), payée par carte, puis la saisit :

- dans l'appli : écran de blocage → pastille **« Second appareil ou clé de licence »** →
  il tape la clé (`XXXX-XXXX-XXXX-XXXX`) ; l'appli reconnaît seule une clé d'un code
  `MISSA-XXXXXX` ;
- ou sur la page `https://missatv.pages.dev/activer/?code=…` → **« J'ai une clé de licence »**.

Le serveur (`POST /api/redeem`) relit la clé chez Chariow (`GET /v1/licenses/{clé}`),
refuse une clé inconnue, expirée, révoquée ou déjà utilisée sur un autre appareil, puis
ajoute les jours du produit à l'abonnement (2 appareils, comme SebPay). Chaque clé ne sert
qu'une fois (table `chariow_redemptions`) ; une ligne `CHW-…` est ajoutée aux paiements pour
les statistiques.

| Produit Chariow | Identifiant | Prix | Jours |
|---|---|---|---|
| MISSA X TV – Abonnement 1 mois | `prd_18iclles` | 1 250 FCFA (≈ 1,90 €) | 30 |
| MISSA X TV – Abonnement 3 mois | `prd_l470a059` | 3 700 FCFA (≈ 5,60 €) | 90 |
| MISSA X TV – Abonnement 6 mois | `prd_fkxec1pt` | 7 350 FCFA (≈ 11,20 €) | 180 |
| MISSA X TV – Abonnement 1 an | `prd_7tpisuty` | 12 200 FCFA (≈ 18,60 €) | 365 |

Prix calculés pour toucher le même montant qu'avec SebPay après la commission Chariow
(15 %) et ~3 % de frais de retrait.

Mise en service :

1. Chariow → **Settings → API** (ou Développeurs) : créez une clé API `sk_live_…`.
2. GitHub → **Secrets and variables → Actions → New repository secret** :
   `CHARIOW_API_KEY` = cette clé. Relancez le workflow « Site vitrine (Cloudflare Pages) ».
3. Testez avec une vraie clé (achat à petit prix ou produit de test), puis **publiez** les
   4 produits sur Chariow.

Nouveau produit (par exemple 2 ans) : son nom suffit s'il contient « N mois » ou « 1 an » ;
sinon ajoutez la variable `MISSA_CHARIOW_PRODUCTS` = `prd_xxx:730` (plusieurs produits
séparés par des virgules).


## Clients payeurs

À chaque paiement SebPay réussi, le serveur garde le nom, l'e-mail et le téléphone saisis
par le client sur la page SebPay (table `payment_customers`), rattachés à l'appareil. Ils
s'affichent dans MISSA Admin (2.5 et plus) sur la fiche de l'appareil, et dans l'export CSV.
Recherche par nom, numéro ou e-mail. Les paiements faits avant cet enregistrement se
complètent avec :

```bash
curl -X POST https://missatv.pages.dev/api/admin/sebpay-customers -H "Authorization: Bearer VOTRE_MISSA_ADMIN_TOKEN"
```

## Support : offrir des jours à un client

```bash
curl -X POST https://missatv.pages.dev/api/admin/grant -H "Authorization: Bearer VOTRE_MISSA_ADMIN_TOKEN" -H "content-type: application/json" -d '{"code":"MISSA-7K2Q9P","days":30}'
```

## Avant d'activer le blocage

- Relire la politique de confidentialité (FR et EN, section « Essai et abonnement ») : l'application envoie
  désormais au serveur une empreinte de l'appareil et son modèle, et le serveur garde les
  paiements (référence SebPay, montant, date).
- Ajouter les conditions d'abonnement (prix, durée, 2 appareils, pas de remboursement ou
  votre règle) dans les conditions d'utilisation.

## Limites connues

- Un utilisateur qui bloque l'adresse du serveur **dès l'installation** n'est jamais
  bloqué (choix volontaire : une panne du serveur ne doit pas bloquer tout le monde).
- Reculer l'horloge du téléphone de plus d'une heure force une nouvelle vérification.
