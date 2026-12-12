# Sécurité de MISSA X TV — lot 1 (1.0.6)

## Ce qui protège quoi

| Protection | Où | Ce qu'elle empêche |
|---|---|---|
| Licence signée (ECDSA P-384 / SHA-384) | serveur `cloudflare/lib/security.js` → appli `core/security/Security.kt` (`LicenceVerifier`) | faux serveur, proxy, fichiers de l'appli retouchés pour se donner un abonnement ; rejeu d'une ancienne réponse « abonné » (nonce) |
| Clé d'appareil (Keystore Android, EC P-256, non exportable) | appli `DeviceKey` → serveur `checkDeviceProof`, table `device_keys` | recopier l'identifiant d'un abonné dans une autre appli ; rejouer une demande captée ; partager un abonnement entre deux box qui se font passer pour la même |
| Coffre chiffré (AES-256-GCM, clé Keystore) | appli `SecureStore` ; appli admin `TokenVault` | lecture ou retouche de la licence, du jeton de contenu et du jeton administrateur sur l'appareil |
| HTTPS forcé vers `missatv.pages.dev`, autorités du système seulement | `res/xml/network_security_config.xml` | interception en clair ou avec un certificat ajouté par l'utilisateur |
| R8 durci | `missax/proguard-rules.pro` | lecture de la structure du code (tout dans le paquet `x`), journaux de mise au point dans la version publiée |

La clé d'appareil reste en P-256 : c'est la seule courbe que le Keystore des box Android 6 gère
de façon fiable. Elle ne signe que des demandes à durée de vie courte ; la clé qui fait autorité
(licence) est en P-384.

Rien n'est inviolable côté appareil : la vraie barrière reste le serveur, qui ne donne le jeton
de contenu (`X-Missa-Token`) qu'aux appareils en essai, abonnés ou en grâce. Vérifier que la
variable GitHub `MISSA_CONTENT_GATING` vaut **`on`** (sinon les contenus sont servis à tous).

## Règles de la clé d'appareil (serveur)

- Ancienne appli sans clé : acceptée tant que l'appareil n'a jamais présenté de clé.
- Une fois une clé enregistrée : toute demande sans signature valide → `401`.
- Horodatage signé croissant (30 s de tolérance) : une demande captée ne se rejoue pas.
- Nouvelle clé (réinstallation) : acceptée si l'ancienne est muette depuis 15 min, et au plus
  une fois toutes les 6 h (la première fois est libre). Sinon `409 device_key_conflict`.
- La colonne `device_keys.changes` montre les appareils qui changent souvent de clé
  (partage probable).

## Mise en service — dans cet ordre

1. **Créer la paire de clés** (une seule fois, sur votre PC) :
   ```
   node outils-admin/securite/generer_cle_licence.mjs
   ```
   - clé privée → `%USERPROFILE%\missax-cle-licence.json` (hors du dépôt) ;
   - clé publique → écrite dans `missax/.../core/security/LicenceKey.kt`.
2. **GitHub → Settings → Secrets → Actions** : nouveau secret `MISSA_LICENCE_SIGNING_KEY` =
   contenu du fichier `missax-cle-licence.json`. Ranger ensuite ce fichier hors de l'ordinateur
   (clé USB, gestionnaire de mots de passe).
3. **Déployer le site** (workflow « site-cloudflare ») : la table `device_keys` est créée, le
   secret est envoyé à Cloudflare, les licences sont signées.
4. Vérifier : `POST /api/licence` d'un appareil MISSA X TV renvoie `licence` et `licenceSig`.
5. **Seulement ensuite**, publier l'appli 1.0.6 (avec la clé publique).

Si l'appli avec clé publique sort avant le serveur : ses licences non signées sont ignorées ;
la dernière licence valable reste en vigueur 3 jours, puis l'écran « hors connexion » bloque.

## Retour en arrière

- Serveur : supprimer le secret `MISSA_LICENCE_SIGNING_KEY` → plus de signature (les
  appareils 1.0.6 avec clé publique se bloqueraient au bout de 3 jours : republier une version
  avec `PUBLIC_KEY = ""`).
- Clé d'appareil : `DELETE FROM device_keys WHERE id = '<appareil>'` débloque un appareil
  coincé (box réinitialisée, Keystore perdu).

## Lot suivant (non fait)

Contrôle d'intégrité (empreinte du certificat de signature envoyée et vérifiée par le serveur),
détection root / débogueur / Frida signalée au serveur, mise à jour : SHA-256 obligatoire et
manifeste signé, code administrateur vérifié par le serveur.

## Basculement vers la 1.0.6 (version minimale)

MISSA Admin → **Mise à jour** → « Exiger la version 1.0.6 » (route `POST /api/admin/min-version`,
`lib/minversion.js`). À faire **après** avoir publié l'APK 1.0.6 sur le site :

- toute version de MISSA X TV plus ancienne affiche « installez la version 1.0.6 depuis
  missatv.pages.dev » et ne reçoit plus de jeton de contenu ;
- un appareil qui installe la 1.0.6 retrouve son essai ou son abonnement tel quel ;
- les appareils qui ont un abonnement payé **en cours au moment du basculement** (et leur
  second appareil) gardent leur ancienne version jusqu'à l'échéance de cet abonnement — un
  renouvellement ne prolonge pas l'exception ; la liste s'affiche dans le même panneau ;
- les statistiques de MISSA X Admin recommencent à zéro à partir du basculement.

Annulable depuis le même panneau (les anciennes versions refonctionnent ; la date de départ des
statistiques reste celle du basculement).

### Repartir de zéro (appareils de test)

Même écran de MISSA Admin → « Repartir de zéro » (`/api/admin/fresh-start`) : aperçu, puis
confirmation en tapant `REPARTIR DE ZERO`. Supprime les appareils MISSA X TV **sans abonnement
en cours** (et leurs clés d'appareil, infos, contacts, messages) ; garde les abonnés en cours,
les appareils de MISSA TV 360 PLUS, les paiements et les clés Chariow utilisées ; remet les
statistiques à zéro. Un appareil supprimé qui se reconnecte reçoit un nouveau code et un essai.
