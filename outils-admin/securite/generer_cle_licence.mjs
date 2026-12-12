// Crée la paire de clés qui signe les licences de MISSA X TV (voir cloudflare/lib/security.js).
//
//   node outils-admin/securite/generer_cle_licence.mjs [fichier de la clé privée]
//
// - La clé PRIVÉE est écrite HORS du dépôt (par défaut : %USERPROFILE%\missax-cle-licence.json).
//   Copiez son contenu dans le secret GitHub MISSA_LICENCE_SIGNING_KEY, puis rangez ce fichier
//   en lieu sûr (clé USB, gestionnaire de mots de passe). Ne le commitez jamais.
// - La clé PUBLIQUE est écrite dans missax/.../core/security/LicenceKey.kt (elle n'est pas secrète).
//
// Ordre de mise en service : 1) secret GitHub + déploiement du site, 2) seulement ensuite,
// publication de l'appli qui contient la clé publique. L'inverse bloquerait les appareils
// (licence non signée → refusée) au bout de 3 jours.

import { webcrypto } from "node:crypto";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { join, dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..");
const ktFile = join(repo, "missax", "src", "main", "java", "com", "missax", "core", "security", "LicenceKey.kt");
const privateFile = resolve(process.argv[2] || join(homedir(), "missax-cle-licence.json"));

if (privateFile.startsWith(repo + "\\") || privateFile.startsWith(repo + "/")) {
  console.error("Refusé : la clé privée ne doit pas être écrite dans le dépôt.");
  process.exit(1);
}
if (existsSync(privateFile)) {
  console.error(`Refusé : ${privateFile} existe déjà (une clé en service ne se remplace pas par erreur).`);
  process.exit(1);
}

const pair = await webcrypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-384" }, true, ["sign", "verify"]);
const jwk = await webcrypto.subtle.exportKey("jwk", pair.privateKey);
const spki = Buffer.from(await webcrypto.subtle.exportKey("spki", pair.publicKey)).toString("base64");

writeFileSync(privateFile, JSON.stringify(jwk), { mode: 0o600 });

const kt = readFileSync(ktFile, "utf8");
const updated = kt.replace(/const val PUBLIC_KEY = "[^"]*"/, `const val PUBLIC_KEY = "${spki}"`);
if (updated === kt && !kt.includes(spki)) {
  console.error("LicenceKey.kt : ligne PUBLIC_KEY introuvable, rien n'a été modifié.");
  process.exit(1);
}
writeFileSync(ktFile, updated);

console.log("Clé privée  :", privateFile);
console.log("              → contenu à copier dans le secret GitHub MISSA_LICENCE_SIGNING_KEY");
console.log("Clé publique : écrite dans", ktFile);
