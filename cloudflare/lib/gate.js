// Jeton d'accès aux contenus de MISSA TV (liste des chaînes, configuration des extensions,
// catalogue et fichiers des jeux).
//
// Le serveur remet un jeton dans la réponse de /api/licence, seulement aux appareils en essai,
// abonnés ou en délai de grâce (ou à tous si le blocage après l'essai n'est pas activé).
// L'application l'envoie ensuite dans l'en-tête « X-Missa-Token » pour chaque contenu protégé.
// Une application modifiée pour cacher l'écran de blocage ne reçoit donc plus de contenu.
//
// Forme du jeton : <expiration en s>.<appareil (16 car.)>.<signature HMAC-SHA256 base64url>
// La clé de signature est créée au premier usage et gardée dans la base (table settings) :
// rien à configurer.
//
// Mode (variable CONTENT_GATING, onglet Variables du dépôt : MISSA_CONTENT_GATING) :
//   « on »  : contenus refusés sans jeton valide (401) ;
//   « log » : contenus servis à tous, mais comptés avec / sans jeton (par défaut) ;
//   « off » : contenus servis à tous, rien n'est compté.
// Les compteurs (table content_access) s'affichent dans /admin/ : quand presque toutes les
// demandes ont un jeton (appareils passés en 4.9.3), on peut passer en « on ».

export const TOKEN_TTL_S = 12 * 60 * 60;

let cachedKey = null;

async function signingKey(env) {
  if (cachedKey) return cachedKey;
  let row = await env.DB.prepare("SELECT value FROM settings WHERE key = 'content_secret'").first();
  if (!row) {
    const bytes = crypto.getRandomValues(new Uint8Array(32));
    const secret = [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
    await env.DB.prepare("INSERT OR IGNORE INTO settings (key, value) VALUES ('content_secret', ?)").bind(secret).run();
    row = await env.DB.prepare("SELECT value FROM settings WHERE key = 'content_secret'").first();
  }
  cachedKey = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(row.value), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]
  );
  return cachedKey;
}

function b64url(buf) {
  let s = "";
  for (const b of new Uint8Array(buf)) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** Jeton pour [deviceId] (empreinte de 64 caractères), valable [TOKEN_TTL_S] secondes. */
export async function issueToken(env, deviceId, nowMs = Date.now()) {
  const exp = Math.floor(nowMs / 1000) + TOKEN_TTL_S;
  const payload = `${exp}.${String(deviceId).slice(0, 16)}`;
  const sig = await crypto.subtle.sign("HMAC", await signingKey(env), new TextEncoder().encode(payload));
  return { token: `${payload}.${b64url(sig)}`, expiresAt: exp * 1000 };
}

/** Vrai si [token] a été signé par ce serveur et n'a pas expiré. */
export async function verifyToken(env, token, nowMs = Date.now()) {
  const m = /^(\d{9,11})\.([a-f0-9]{16})\.([A-Za-z0-9_-]{43})$/.exec(String(token || ""));
  if (!m) return false;
  if (Number(m[1]) * 1000 < nowMs) return false;
  const expected = await crypto.subtle.sign("HMAC", await signingKey(env), new TextEncoder().encode(`${m[1]}.${m[2]}`));
  const a = b64url(expected);
  if (a.length !== m[3].length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ m[3].charCodeAt(i);
  return diff === 0;
}

function normMode(v) {
  v = String(v || "").toLowerCase();
  return v === "on" || v === "off" || v === "log" ? v : null;
}

let cachedMode = null;
let cachedModeAt = 0;

/**
 * 4.9.8 : mode de protection. Le réglage gardé dans la base (settings.content_gating) prime :
 * il est mis à « on » automatiquement à la publication d'une version (release.yml), et MISSA
 * Admin peut le changer (retour à « log » en un geste en cas de problème). Sans réglage dans
 * la base : variable CONTENT_GATING, sinon « log ». Relu au plus toutes les 60 s.
 */
export async function contentGatingMode(env) {
  const now = Date.now();
  if (cachedMode && now - cachedModeAt < 60_000) return cachedMode;
  let m = null;
  try {
    const row = await env.DB.prepare("SELECT value FROM settings WHERE key = 'content_gating'").first();
    m = row ? normMode(row.value) : null;
    // Ancienne appli arrêtée définitivement (lib/missax.js) : contenus toujours protégés.
    const off = await env.DB.prepare("SELECT 1 AS k FROM settings WHERE key = 'legacy_cutoff'").first();
    if (off) m = "on";
  } catch (e) {
    console.error("content_gating", e);
  }
  cachedMode = m || normMode(env.CONTENT_GATING) || "log";
  cachedModeAt = now;
  return cachedMode;
}

export function resetContentGatingCache() {
  cachedMode = null;
}

async function count(env, kind, ok) {
  try {
    const day = new Date().toISOString().slice(0, 10);
    await env.DB.prepare(
      "INSERT INTO content_access (day, kind, ok, n) VALUES (?, ?, ?, 1) " +
      "ON CONFLICT(day, kind, ok) DO UPDATE SET n = n + 1"
    ).bind(day, kind, ok ? 1 : 0).run();
  } catch (e) {
    console.error("content_access", e);
  }
}

/**
 * Contrôle d'un contenu protégé de type [kind] (tv, extensions, jeux-catalogue, jeux-fichiers).
 * Renvoie null si la demande peut être servie, sinon la réponse de refus.
 */
export async function guard(request, env, kind) {
  if (!env.DB) return null;
  const m = await contentGatingMode(env);
  if (m === "off") return null;
  const token = request.headers.get("x-missa-token") || new URL(request.url).searchParams.get("t");
  const ok = token ? await verifyToken(env, token).catch(() => false) : false;
  await count(env, kind, ok);
  if (ok || m === "log") return null;
  return new Response(
    JSON.stringify({ error: "token_required", message: "Ouvrez MISSA TV pour actualiser votre accès." }),
    { status: 401, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } }
  );
}

/** Les réponses protégées ne doivent pas être gardées par un cache partagé. */
export function privateCache(response) {
  const r = new Response(response.body, response);
  r.headers.set("cache-control", "private, no-cache");
  r.headers.set("vary", "x-missa-token");
  return r;
}
