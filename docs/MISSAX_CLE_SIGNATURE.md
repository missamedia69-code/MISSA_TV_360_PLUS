# MISSA X TV — clé de signature (section 22.4)

Toutes les versions de MISSA X TV doivent être signées avec **la même clé**. Si elle est
perdue, plus aucune mise à jour ne pourra s'installer par-dessus l'appli déjà installée :
chaque utilisateur devrait désinstaller (et perdre ses réglages).

## Où elle est

- Sur le PC : `D:\Android_Studio\cles_MISSA_X\` (`missax.jks` et `missax-signing.properties`,
  qui contient les mots de passe). **Jamais dans le dépôt Git.**
- Certificat (information publique, pour vérifier une copie ou un APK) :
  - DN : `CN=MISSA X TV, O=MISSA, C=CM`
  - SHA-256 : `fabe6a33140e924bb96bd49cc060ccaa7b88f484ce6113ab639f3266e9cf21a5`

## À faire par le propriétaire : 2 copies hors du PC

Copier **le dossier entier** `cles_MISSA_X` (les deux fichiers) :

1. sur une **clé USB** (ou un disque externe) rangée ailleurs que le PC ;
2. dans un **espace en ligne personnel** (Google Drive, OneDrive…), de préférence dans une
   archive protégée par un mot de passe (7-Zip, chiffrement AES-256), mot de passe noté à part.

Vérifier chaque copie : la commande suivante doit afficher le même SHA-256 que ci-dessus.

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -list -v -keystore "E:\cles_MISSA_X\missax.jks"
```

## Publication automatique (GitHub Actions, `.github/workflows/missax.yml`)

Ajouter une fois ces secrets dans le dépôt (Settings → Secrets and variables → Actions) :

| Secret | Valeur |
|---|---|
| `MISSAX_KEYSTORE_BASE64` | le fichier `missax.jks` encodé en base64 |
| `MISSAX_KEYSTORE_PASSWORD` | `storePassword` de `missax-signing.properties` |
| `MISSAX_KEY_ALIAS` | `keyAlias` |
| `MISSAX_KEY_PASSWORD` | `keyPassword` |

Encoder le fichier (PowerShell) :

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("D:\Android_Studio\cles_MISSA_X\missax.jks")) | Set-Clipboard
```

Puis publier : pousser l'étiquette `missax-v1.0.0` (même numéro que `versionName` dans
`missax/build.gradle.kts`), ou lancer le workflow à la main avec la version. Le workflow
refuse un APK signé avec la clé de debug ou dont le paquet n'est pas `com.missax.tv`.
