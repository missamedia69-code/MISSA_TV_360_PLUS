# MISSA X TV — clé de signature (section 22.4)

Toutes les versions de MISSA X TV doivent être signées avec **la même clé**. Si elle est
perdue, plus aucune mise à jour ne pourra s'installer par-dessus l'appli déjà installée :
chaque utilisateur devrait désinstaller (et perdre ses réglages).

> **Mise à jour.** Depuis le commit 04ff3dbf, les versions **publiées** par GitHub Actions sont
> signées avec la clé de **MISSA TV 360 PLUS** (secrets `MISSA_*`), pour que l'appareil garde son
> code MISSA et son abonnement. C'est **cette clé-là** qu'il faut sauvegarder en priorité. La clé
> `missax.jks` décrite plus bas est l'ancienne : ne pas publier avec elle, Android refuserait la
> mise à jour par-dessus l'appli installée.

## L'ancienne clé (gardée pour mémoire)

- Sur le PC : `D:\Android_Studio\cles_MISSA_X\` (`missax.jks` et `missax-signing.properties`,
  qui contient les mots de passe). **Jamais dans le dépôt Git.**
- Certificat (information publique, pour vérifier une copie ou un APK) :
  - DN : `CN=MISSA X TV, O=MISSA, C=CM`
  - SHA-256 : `fabe6a33140e924bb96bd49cc060ccaa7b88f484ce6113ab639f3266e9cf21a5`

## À faire par le propriétaire : 2 copies hors du PC

Copier la clé de MISSA TV 360 PLUS (le fichier et ses mots de passe), puis, pour mémoire, le
dossier `cles_MISSA_X` :

1. sur une **clé USB** (ou un disque externe) rangée ailleurs que le PC ;
2. dans un **espace en ligne personnel** (Google Drive, OneDrive…), de préférence dans une
   archive protégée par un mot de passe (7-Zip, chiffrement AES-256), mot de passe noté à part.

Vérifier chaque copie. Pour l'ancienne clé, la commande suivante doit afficher le SHA-256
ci-dessus ; pour la clé de publication, il doit être celui d'un APK déjà publié (`apksigner
verify --print-certs MISSA-X-TV.apk`).

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -list -v -keystore "E:\cles_MISSA_X\missax.jks"
```

## Publication automatique (GitHub Actions, `.github/workflows/missax.yml`)

Le workflow lit ces secrets du dépôt (Settings → Secrets and variables → Actions) :

| Secret | Valeur |
|---|---|
| `MISSA_KEYSTORE_BASE64` | le fichier de la clé de MISSA TV 360 PLUS, encodé en base64 |
| `MISSA_KEYSTORE_PASSWORD` | le mot de passe du fichier |
| `MISSA_KEY_ALIAS` | le nom de la clé |
| `MISSA_KEY_PASSWORD` | le mot de passe de la clé |

Puis publier : pousser l'étiquette `missax-v1.0.0` (même numéro que `versionName` dans
`missax/build.gradle.kts`), ou lancer le workflow à la main avec la version. Le workflow
refuse un APK signé avec la clé de debug ou dont le paquet n'est pas `com.missax.tv`.
