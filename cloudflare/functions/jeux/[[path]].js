// Jeux de MISSA TV servis depuis Cloudflare R2 : https://missatv.pages.dev/jeux/<chemin>
//
// Le seau R2 « missatv-jeux » contient une copie de game/rom/ et game/neogeo/ du dépôt
// (envoyée par .github/workflows/site-cloudflare.yml), les ROMs KOF (publier-roms-kof.yml) et,
// sous app/, l'APK de la dernière version (release.yml). Chaque fichier de jeu est vérifié
// par l'application avec son empreinte SHA-256.
//
// Tant que R2 n'est pas activé sur le compte Cloudflare, le seau n'est pas relié (variable
// JEUX absente) : on répond 503 et l'application passe directement par GitHub.

// app/ : l'APK de l'application et sa fiche version.json (envoyés par .github/workflows/release.yml).
const ALLOWED = /^(rom|neogeo|app)\/[A-Za-z0-9._\-\/]+$/;

import { guard } from "../../lib/gate.js";

export async function onRequest({ request, params, env }) {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return new Response("Méthode non permise", { status: 405 });
  }
  if (!env.JEUX) {
    return new Response("Stockage des jeux non activé", { status: 503 });
  }
  const key = (Array.isArray(params.path) ? params.path : [params.path || ""]).join("/");
  if (!ALLOWED.test(key) || key.includes("..")) {
    return new Response("Introuvable", { status: 404 });
  }
  // Jeux, BIOS et moteur : jeton d'accès (cloudflare/lib/gate.js). L'APK (app/) reste public.
  if (!key.startsWith("app/")) {
    const refused = await guard(request, env, "jeux-fichiers");
    if (refused) return refused;
  }
  // 4.9.9 : reprise des téléchargements (en-tête Range). Sans elle, une coupure de réseau
  // pendant les 45 à 76 Mo de l'APK faisait échouer le téléchargement dans le navigateur
  // (ou le faisait repartir de zéro) : fréquent en 3G/4G. Une seule plage est gérée ; une
  // plage invalide renvoie 416, un If-Range qui ne correspond plus renvoie le fichier entier.
  let range = null;
  const rangeHeader = request.headers.get("range");
  if (rangeHeader) {
    const meta = await env.JEUX.head(key);
    if (!meta) return new Response("Introuvable", { status: 404 });
    const ifRange = request.headers.get("if-range");
    if (!ifRange || ifRange === meta.httpEtag) {
      range = parseRange(rangeHeader, meta.size);
      if (range === "invalid") {
        return new Response(null, { status: 416, headers: { "content-range": `bytes */${meta.size}`, "accept-ranges": "bytes" } });
      }
    }
  }
  const object = request.method === "HEAD"
    ? await env.JEUX.head(key)
    : await env.JEUX.get(key, range ? { range: { offset: range.start, length: range.end - range.start + 1 } } : undefined);
  if (!object) {
    return new Response("Introuvable", { status: 404 });
  }
  const headers = new Headers();
  object.writeHttpMetadata(headers);
  headers.set("etag", object.httpEtag);
  headers.set("accept-ranges", "bytes");
  if (range) {
    headers.set("content-range", `bytes ${range.start}-${range.end}/${object.size}`);
    headers.set("content-length", String(range.end - range.start + 1));
  } else {
    headers.set("content-length", String(object.size));
  }
  if (key.startsWith("app/") && key.endsWith(".apk")) {
    // Nom de fichier fixe pour l'utilisateur ; l'adresse, elle, change à chaque version.
    headers.set("content-type", "application/vnd.android.package-archive");
    headers.set("content-disposition", 'attachment; filename="MISSA-TV-360-PLUS.apk"');
  } else {
    headers.set("content-type", "application/octet-stream");
  }
  headers.set("cache-control", key.startsWith("app/") ? "public, max-age=86400" : "private, max-age=86400");
  return new Response(request.method === "HEAD" ? null : object.body, { status: range ? 206 : 200, headers });
}

/**
 * Plage demandée (« bytes=début-fin », « bytes=début- » ou « bytes=-nombre ») pour un fichier
 * de [size] octets : { start, end } inclus, null si l'en-tête n'est pas compris (fichier
 * entier), « invalid » si la plage est hors du fichier.
 */
function parseRange(header, size) {
  const m = /^bytes=(\d*)-(\d*)$/.exec(String(header).trim());
  if (!m || (m[1] === "" && m[2] === "")) return null;
  let start;
  let end;
  if (m[1] === "") {
    const n = Number(m[2]);
    if (n <= 0) return "invalid";
    start = Math.max(0, size - n);
    end = size - 1;
  } else {
    start = Number(m[1]);
    end = m[2] === "" ? size - 1 : Math.min(Number(m[2]), size - 1);
  }
  if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start >= size || end < start) return "invalid";
  return { start, end };
}
