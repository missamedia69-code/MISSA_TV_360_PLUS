// Sécurité de l'API MISSA X TV.
//
// 1. Licence signée. La réponse de /api/licence contient « licence » (JSON en base64url) et
//    « licenceSig » (ECDSA P-384 / SHA-384, signature brute r||s en base64url). L'appli garde la
//    clé publique dans son code (core/security/LicenceKey.kt) : un faux serveur, un proxy ou une
//    modification des fichiers de l'appli ne peut plus fabriquer un abonnement.
//    Clé privée : secret LICENCE_SIGNING_KEY (JWK JSON), dépôt GitHub → secret
//    MISSA_LICENCE_SIGNING_KEY. Créée par outils-admin/securite/generer_cle_licence.mjs.
//    Sans ce secret, rien n'est signé (comportement d'avant).
//
// 2. Clé d'appareil. L'appli crée une clé EC P-256 dans le Keystore Android (non exportable)
//    (P-256 : la seule courbe sûre sur le Keystore des box Android 6) et signe chaque demande : « deviceId|ts|nonce ». La première clé reçue est enregistrée
//    (table device_keys). Ensuite, une demande pour cet appareil sans signature valide est
//    refusée : l'identifiant d'un abonné ne peut plus être copié dans une autre appli.
//    ts doit croître (pas de rejeu d'une demande captée). Une nouvelle clé (réinstallation)
//    remplace l'ancienne si celle-ci ne s'est plus présentée depuis 15 min, et au plus une
//    fois toutes les 6 h (la première fois est libre) : deux appareils qui partagent le même
//    identifiant se gênent sans cesse au lieu de se partager un abonnement.

const KEY_SILENT_MS = 15 * 60 * 1000;
const KEY_CHANGE_MIN_MS = 6 * 60 * 60 * 1000;

let licenceKey = null;
let licenceKeyRaw = null;

function b64url(bytes) {
  let s = "";
  const a = new Uint8Array(bytes);
  for (let i = 0; i < a.length; i++) s += String.fromCharCode(a[i]);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function fromB64url(text) {
  const s = String(text || "").replace(/-/g, "+").replace(/_/g, "/");
  const bin = atob(s + "===".slice((s.length + 3) % 4));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

async function signingKey(env) {
  const raw = env.LICENCE_SIGNING_KEY;
  if (!raw) return null;
  if (licenceKey && licenceKeyRaw === raw) return licenceKey;
  const jwk = JSON.parse(raw);
  licenceKey = await crypto.subtle.importKey("jwk", jwk, { name: "ECDSA", namedCurve: "P-384" }, false, ["sign"]);
  licenceKeyRaw = raw;
  return licenceKey;
}

/**
 * Ajoute « licence » et « licenceSig » à [st] (réponse de /api/licence). Le contenu signé est
 * ce qui décide de l'accès dans l'appli ; [nonce] vient de la demande (pas de rejeu d'une
 * ancienne réponse « abonné »).
 */
export async function signLicence(env, st, deviceId, nonce) {
  let key;
  try {
    key = await signingKey(env);
  } catch (e) {
    console.error("licence signing key", e);
    return st;
  }
  if (!key) return st;
  const payload = {
    v: 1,
    deviceId,
    nonce: String(nonce || "").slice(0, 64),
    serverTime: st.serverTime ?? Date.now(),
    enforced: !!st.enforced,
    state: String(st.state || ""),
    code: String(st.code || ""),
    trialEndsAt: Number(st.trialEndsAt) || 0,
    expiresAt: Number(st.expiresAt) || 0,
    graceEndsAt: Number(st.graceEndsAt) || 0,
    retired: !!st.retired,
  };
  const bytes = new TextEncoder().encode(JSON.stringify(payload));
  const sig = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-384" }, key, bytes);
  st.licence = b64url(bytes);
  st.licenceSig = b64url(sig);
  return st;
}

/**
 * Preuve de possession de la clé d'appareil. Renvoie null si la demande est acceptée, sinon
 * une réponse d'erreur à renvoyer telle quelle ([json] : aide de réponse de l'API).
 * Corps attendu : devicePub (SPKI base64url), ts (ms, croissant), nonce, deviceSig.
 */
export async function checkDeviceProof(env, body, deviceId, json) {
  const pub = typeof body.devicePub === "string" ? body.devicePub : "";
  const sig = typeof body.deviceSig === "string" ? body.deviceSig : "";
  const ts = Number(body.ts) || 0;
  const nonce = String(body.nonce || "");
  const row = await env.DB.prepare("SELECT * FROM device_keys WHERE id = ?").bind(deviceId).first();

  if (!pub || !sig) {
    // Ancienne appli (sans clé) : acceptée tant que l'appareil n'a jamais présenté de clé.
    return row ? json({ error: "device_key_required" }, 401) : null;
  }
  if (pub.length > 400 || sig.length > 200 || nonce.length > 64 || !ts) return json({ error: "bad_device_proof" }, 400);

  let valid = false;
  try {
    const key = await crypto.subtle.importKey("spki", fromB64url(pub), { name: "ECDSA", namedCurve: "P-256" }, false, ["verify"]);
    valid = await crypto.subtle.verify(
      { name: "ECDSA", hash: "SHA-256" }, key, fromB64url(sig),
      new TextEncoder().encode(`${deviceId}|${ts}|${nonce}`),
    );
  } catch (e) {
    valid = false;
  }
  if (!valid) return json({ error: "bad_device_proof" }, 401);

  const now = Date.now();
  if (!row) {
    await env.DB.prepare(
      "INSERT OR IGNORE INTO device_keys (id, pubkey, registered_at, changed_at, changes, last_ts, last_seen) VALUES (?, ?, ?, 0, 0, ?, ?)",
    ).bind(deviceId, pub, now, ts, now).run();
    return null;
  }
  if (row.pubkey !== pub) {
    const oldStillUsed = now - (Number(row.last_seen) || 0) < KEY_SILENT_MS;
    const tooSoon = now - (Number(row.changed_at) || 0) < KEY_CHANGE_MIN_MS;
    if (oldStillUsed || tooSoon) return json({ error: "device_key_conflict" }, 409);
    await env.DB.prepare(
      "UPDATE device_keys SET pubkey = ?, changed_at = ?, changes = changes + 1, last_ts = ?, last_seen = ? WHERE id = ?",
    ).bind(pub, now, ts, now, deviceId).run();
    return null;
  }
  // Deux demandes de l'appli peuvent arriver dans le désordre : 30 s de tolérance.
  const last = Number(row.last_ts) || 0;
  if (ts < last - 30_000) return json({ error: "replayed" }, 401);
  await env.DB.prepare("UPDATE device_keys SET last_ts = ?, last_seen = ? WHERE id = ?").bind(Math.max(ts, last), now, deviceId).run();
  return null;
}
