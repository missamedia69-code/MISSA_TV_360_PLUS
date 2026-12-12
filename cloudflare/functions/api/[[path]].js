import { issueToken, contentGatingMode, resetContentGatingCache } from "../../lib/gate.js";
import { signLicence, checkDeviceProof } from "../../lib/security.js";
import { outdatedFor, outdatedResponse, minVersionRoute } from "../../lib/minversion.js";
import { missaxRoute, isMissax, legacyCutoff, isLegacyDevice, legacyBlockedResponse } from "../../lib/missax.js";
// API d'activation de MISSA TV 360 PLUS (Cloudflare Pages Functions + base D1).
// Servie à la même adresse que le site : https://missatv.pages.dev/api/...
//
// Règles :
//   - essai gratuit de 24 h, compté par le serveur depuis le premier contact de l'appareil
//     (réinstaller l'appli ne relance pas l'essai) ;
//   - à la fin de l'essai : blocage immédiat, il faut payer pour activer ;
//   - abonnement : 1 à 9 mois à 1 000 FCFA le mois, ou 1 an à 10 000 FCFA ; 2 appareils ;
//   - quand l'abonnement expire : 1 jour de grâce, puis blocage.
//
// Variables (Cloudflare Pages → Settings → Variables and secrets, ou workflow) :
//   SEBPAY_PUBLIC_KEY               clé publique SebPay : pk_test_... (bac à sable) ou pk_live_... (réel)
//   SEBPAY_SECRET_KEY               clé secrète SebPay : sk_test_... ou sk_live_... (secret)
//   SEBPAY_WEBHOOK_SECRET           secret de signature des webhooks SebPay : whsec_... (secret)
//   SEBPAY_API_URL                  facultatif : autre adresse de l'API SebPay (sinon suit la clé)
//   KPAY_API_KEY, KPAY_SECRET_KEY   ancien prestataire KPay, utilisé seulement sans clés SebPay
//   KPAY_WEBHOOK_SECRET             secret de signature des notifications KPay (secret)
//   LICENCE_ENFORCED                "1" pour activer le blocage dans l'appli ; sinon tout est libre
//   ADMIN_TOKEN                     facultatif : page /admin/ (jours offerts, statistiques, export)
//   LICENCE_SIGNING_KEY             clé privée ECDSA P-384 (JWK) qui signe les licences de MISSA X TV
//                                   (secret MISSA_LICENCE_SIGNING_KEY ; voir lib/security.js)
//   CHARIOW_API_KEY                 clé API de la boutique Chariow (sk_live_...) : clés de licence
//                                   achetées par carte bancaire hors d'Afrique (voir redeem)
//   CHARIOW_PRODUCTS                facultatif : « prd_xxx:30,prd_yyy:90 » complète la table des
//                                   produits Chariow (identifiant du produit : nombre de jours)

const DAY = 24 * 60 * 60 * 1000;
const TRIAL_MS = DAY;
/**
 * Durée de l'essai : 24 h par défaut. La variable TRIAL_MINUTES (variable GitHub
 * MISSA_TRIAL_MINUTES, recopiée sur Cloudflare) la remplace, par exemple 7 pour un test.
 * Comptée depuis le premier contact de l'appareil, pour les appareils existants aussi.
 */
function trialMs(env) {
  const minutes = Number(env.TRIAL_MINUTES);
  return Number.isFinite(minutes) && minutes > 0 && minutes <= 60 * 24 * 30 ? minutes * 60 * 1000 : TRIAL_MS;
}
const GRACE_MS = DAY;
const MAX_DEVICES = 2;
// Un appareil sans nouvelles depuis 30 jours ne compte plus dans la limite des 2 appareils
// (changement de TV ou de téléphone sans passer par le support).
const DEVICE_STALE_MS = 30 * DAY;
const KPAY_BASE = "https://admin.kpay.site/api/v1";
// SebPay : deux serveurs séparés, choisis d'après la clé publique (pk_live_ → réel, sinon
// bac à sable).
const SEBPAY_LIVE = "https://newapi.sebpay.bj/api/v1";
const SEBPAY_SANDBOX = "https://api.sandbox.sebpay.bj/api/v1";
// Les paiements SebPay ont un identifiant qui commence par MTB-, ceux de KPay par MTV-.
const SEBPAY_PREFIX = "MTB-";

// De 1 à 9 mois : 1 000 FCFA par mois (30 jours). Au-delà, c'est l'année : 10 000 FCFA
// pour 365 jours (le prix de 10 mois pour 12).
const MONTH_PRICE = 1000;
const PLANS = { year: { amount: 10000, currency: "XAF", days: 365, label: "1 an" } };
for (let m = 1; m <= 9; m++) {
  PLANS["m" + m] = { amount: MONTH_PRICE * m, currency: "XAF", days: 30 * m, label: m === 1 ? "1 mois" : `${m} mois` };
}
PLANS.month = PLANS.m1; // ancien nom de la formule 1 mois

const CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

export async function onRequest(context) {
  const { request, env, params } = context;
  const path = "/" + [].concat(params.path || []).join("/");
  try {
    if (request.method === "OPTIONS") return cors(new Response(null, { status: 204 }));
    if (!env.DB) return json({ error: "db_missing" }, 503);

    if (path === "/licence" && request.method === "POST") return cors(await licence(request, env));
    if (path === "/ping" && request.method === "POST") return cors(await ping(request, env));
    if (path === "/code" && request.method === "GET") return cors(await codeInfo(request, env));
    if (path === "/pay" && request.method === "POST") return cors(await pay(request, env));
    if (path === "/link" && request.method === "POST") return cors(await link(request, env));
    if (path === "/redeem" && request.method === "POST") return cors(await redeem(request, env));
    if (path === "/kpay-webhook" && request.method === "POST") return await webhook(request, env);
    if (path === "/sebpay-webhook" && request.method === "POST") return await sebpayWebhook(request, env);
    if (path === "/admin/grant" && request.method === "POST") return await adminGrant(request, env);
    if (path === "/admin/sebpay-customers" && request.method === "POST") return await adminSebpayCustomers(request, env);
    if (path === "/admin/stats" && request.method === "GET") return await adminStats(request, env);
    if (path === "/admin/devices.csv" && request.method === "GET") return await adminDevicesCsv(request, env);
    if (path === "/admin/details" && request.method === "GET") return await adminDetails(request, env);
    if (path === "/support" && request.method === "POST") return cors(await support(request, env));
    if (path === "/crash" && request.method === "POST") return cors(await crashReport(request, env));
    if (path === "/admin/crashes" && request.method === "GET") return await adminCrashes(request, env);
    if (path === "/admin/tickets" && request.method === "GET") return await adminTickets(request, env);
    if (path === "/admin/tickets" && request.method === "POST") return await adminTicketUpdate(request, env);
    if (path === "/dl" && request.method === "GET") return await download(request, env);
    if (path === "/version" && request.method === "GET") return cors(await latestVersion(env, isMissax(request)));
    if (path === "/stats" && request.method === "GET") return cors(await publicStats(env));
    if (path === "/announcement" && request.method === "GET") return cors(await announcement(env));
    if (path === "/admin/announcements" && request.method === "GET") return await adminAnnouncements(request, env);
    if (path === "/admin/announcements" && request.method === "POST") return await adminAnnouncementSave(request, env);
    if (path === "/devices" && request.method === "POST") return cors(await myDevices(request, env));
    if (path === "/devices/detach" && request.method === "POST") return cors(await detachDevice(request, env));
    if (path === "/admin/devices" && request.method === "GET") return await adminDevices(request, env);
    if (path === "/admin/device-groups" && request.method === "GET") return await adminDeviceGroups(request, env);
    if (path === "/admin/downloads-daily" && request.method === "GET") return await adminDownloadsDaily(request, env);
    if (path === "/admin/device-countries" && request.method === "GET") return await adminDeviceCountries(request, env);
    if (path === "/admin/device-profile" && request.method === "GET") return await adminDeviceProfile(request, env);
    if (path === "/admin/ban" && request.method === "POST") return await adminBan(request, env);
    if (path === "/admin/content-gating" && request.method === "POST") return await adminContentGating(request, env);
    if (path === "/admin/update-reminder" && request.method === "GET") return await adminUpdateReminder(request, env);
    if (path === "/admin/update-reminder" && request.method === "POST") return await adminUpdateReminderSave(request, env);
    // MISSA X TV : bannières publicitaires, contacts, report d'abonnement, arrêt de l'ancienne appli.
    // Version minimale de MISSA X TV (basculement, abonnés gardés jusqu'à l'échéance).
    const mv = await minVersionRoute(path, request, env, { json, readJson, isAdmin });
    if (mv) return mv;
    const mx = await missaxRoute(path, request, env, { cors, json, readJson, isAdmin, normCode, extend, deviceState, DAY });
    if (mx) return mx;
    return json({ error: "not_found" }, 404);
  } catch (e) {
    console.error(e && e.stack ? e.stack : e);
    return cors(json({ error: "server_error" }, 500));
  }
}

// ---------------------------------------------------------------- appli

/** Appelé par l'appli : enregistre l'appareil et renvoie son état. */
async function licence(request, env) {
  const body = await readJson(request);
  const deviceId = String(body.deviceId || "");
  if (!/^[a-f0-9]{64}$/.test(deviceId)) return json({ error: "bad_device" }, 400);
  const model = String(body.model || "").slice(0, 80);
  const now = Date.now();
  // Clé d'appareil (MISSA X TV 1.0.6+) : identifiant copié dans une autre appli → refusé.
  const refused = await checkDeviceProof(env, body, deviceId, json);
  if (refused) return refused;

  let device = await env.DB.prepare("SELECT * FROM devices WHERE id = ?").bind(deviceId).first();
  if (!device) {
    device = await createDevice(env, deviceId, model, now);
  } else {
    await env.DB.prepare("UPDATE devices SET last_seen = ?, model = ? WHERE id = ?")
      .bind(now, model || device.model, deviceId).run();
  }
  await saveDeviceInfo(env, deviceId, body, request, now);
  const missax = isMissax(request, body);
  if (missax) await markMissax(env, deviceId, now);
  // MISSA TV 360 PLUS arrêtée définitivement : toute demande sans app=missax, et tout appareil
  // connu avant l'arrêt (même s'il se dit MISSA X TV), est bloqué, sans jeton de contenu.
  if ((await legacyCutoff(env)) && (!missax || (await isLegacyDevice(env, device)))) {
    return json(legacyBlockedResponse(device.code, now));
  }
  // Version de MISSA X TV plus ancienne que la version minimale (lib/minversion.js) : écran
  // « installez la dernière version », sans jeton ; l'essai ou l'abonnement reste intact.
  if (missax) {
    const min = await outdatedFor(env, deviceId, body.version, now);
    if (min) return json(outdatedResponse(device.code, min, now, SITE_URL));
  }
  // 4.9.8 : protection des contenus active et application trop ancienne pour montrer son
  // jeton (avant 4.9.3) : elle ne recevrait plus rien. Son écran de blocage s'affiche, avec
  // pour seule action le lien vers le site pour télécharger la dernière version, et la
  // fenêtre de mise à jour marquée « importante ».
  // MISSA X TV recommence à 1.0.0 : la règle des versions ne concerne que l'ancienne appli.
  if (!missax && isTooOldForToken(body.version) && (await contentGatingMode(env)) === "on") {
    const v = await versionInfo(env);
    return json({
      enforced: true,
      state: "blocked",
      code: device.code,
      trialEndsAt: 0,
      expiresAt: 0,
      graceEndsAt: 0,
      serverTime: now,
      payUrl: SITE_URL,
      plans: [],
      updateRequired: true,
      update: v ? { version: String(v.version), versionCode: Number(v.versionCode) || 0, reminderAt: now, important: true } : null,
    });
  }
  // Notification KPay perdue ? On demande l'état des paiements récents directement à KPay.
  await reconcilePending(env, deviceId, now);
  const st = await deviceState(env, deviceId, now, request);
  // Formules proposées sur l'écran de blocage de l'appli (prix fixés ici, jamais par l'appli).
  // Dernière version et rappel de mise à jour éventuel (fenêtre « Mise à jour » de l'appli).
  st.update = await updateHint(env, missax);
  st.plans = ["m1", "m3", "m6", "year"].map((id) => ({
    id, amount: PLANS[id].amount, currency: PLANS[id].currency, days: PLANS[id].days, label: PLANS[id].label,
  }));
  // Jeton d'accès aux contenus (chaînes, extensions, jeux) : seulement si l'appli est utilisable
  // (essai, abonnement, délai de grâce, ou blocage désactivé). Voir lib/gate.js.
  if (st.state !== "banned" && (!st.enforced || ["trial", "active", "grace"].includes(st.state))) {
    try {
      const t = await issueToken(env, deviceId, now);
      st.contentToken = t.token;
      st.contentTokenExpiresAt = t.expiresAt;
    } catch (e) {
      console.error("content token", e);
    }
  }
  if (missax) await signLicence(env, st, deviceId, body.nonce);
  return json(st);
}

/** Version de l'appli antérieure à 4.9.3 (pas de jeton d'accès) ; version inconnue : non. */
const MIN_TOKEN_VERSION = [4, 9, 3];
function isTooOldForToken(version) {
  const m = /^(\d+)\.(\d+)\.(\d+)/.exec(String(version || ""));
  if (!m) return false;
  const v = [Number(m[1]), Number(m[2]), Number(m[3])];
  for (let i = 0; i < 3; i++) {
    if (v[i] !== MIN_TOKEN_VERSION[i]) return v[i] < MIN_TOKEN_VERSION[i];
  }
  return false;
}

/**
 * 4.9.8 : MISSA Admin règle la protection des contenus : « on » (refuser sans jeton),
 * « log » (servir à tous et compter : retour en arrière en cas de problème).
 */
async function adminContentGating(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const body = await readJson(request);
  const mode = body.mode === "on" ? "on" : body.mode === "log" ? "log" : null;
  if (!mode) return json({ error: "bad_request" }, 400);
  if (mode !== "on" && (await legacyCutoff(env))) return json({ error: "old_app_retired" }, 409);
  await env.DB.prepare(
    "INSERT INTO settings (key, value) VALUES ('content_gating', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value"
  ).bind(mode).run();
  resetContentGatingCache();
  return json({ ok: true, mode });
}

/**
 * Signe de vie quotidien de l'appli (tâche de fond, même appli fermée). Rien n'est renvoyé :
 * sert seulement à savoir si l'appli est encore installée. Appareils déjà connus seulement.
 */
async function ping(request, env) {
  const body = await readJson(request);
  const deviceId = String(body.deviceId || "");
  if (!/^[a-f0-9]{64}$/.test(deviceId)) return json({ error: "bad_device" }, 400);
  const version = String(body.version || "").slice(0, 20);
  const known = await env.DB.prepare("SELECT 1 AS k FROM devices WHERE id = ?").bind(deviceId).first();
  if (!known) return json({ ok: false });
  if (isMissax(request, body)) await markMissax(env, deviceId, Date.now());
  await env.DB.prepare(
    "INSERT INTO device_pings (id, last_ping, version) VALUES (?, ?, ?) " +
    "ON CONFLICT(id) DO UPDATE SET last_ping = excluded.last_ping, version = excluded.version"
  ).bind(deviceId, Date.now(), version).run();
  // Dernière version et rappel éventuel : l'appli prévient l'utilisateur (notification) même
  // quand elle n'est pas ouverte.
  return json({ ok: true, update: await updateHint(env, isMissax(request, body)) });
}

/**
 * Version de l'appli, d'Android et pays de l'appareil (liste de l'administration). Le pays
 * vient de Cloudflare (request.cf.country) ; l'adresse IP n'est pas enregistrée.
 */
async function saveDeviceInfo(env, deviceId, body, request, now) {
  try {
    const version = String(body.version || "").slice(0, 20);
    const android = String(body.android || "").slice(0, 12);
    const country = (request.cf && /^[A-Z]{2}$/.test(String(request.cf.country || ""))) ? request.cf.country : null;
    await env.DB.prepare(
      "INSERT INTO device_info (id, version, android, country, updated_at) VALUES (?, ?, ?, ?, ?) " +
      "ON CONFLICT(id) DO UPDATE SET " +
      "version = COALESCE(NULLIF(excluded.version, ''), device_info.version), " +
      "android = COALESCE(NULLIF(excluded.android, ''), device_info.android), " +
      "country = COALESCE(excluded.country, device_info.country), updated_at = excluded.updated_at"
    ).bind(deviceId, version, android, country, now).run();
  } catch (e) {
    console.error("device_info", e);
  }
}

// ------------------------------------------------------------------ Rappels de mise à jour

/** Rappel lancé depuis l'administration : { at, important } ou null. */
async function updateReminder(env) {
  try {
    const row = await env.DB.prepare("SELECT value FROM settings WHERE key = 'update_reminder'").first();
    if (!row) return null;
    const r = JSON.parse(row.value);
    return r && Number(r.at) > 0 ? { at: Number(r.at), important: !!r.important } : null;
  } catch (e) {
    return null;
  }
}

/** Ce que l'appli doit savoir pour rappeler la mise à jour (null si pas de version publiée). */
async function updateHint(env, missax = false) {
  const v = await versionInfo(env, missax);
  if (!v) return null;
  const r = await updateReminder(env);
  return {
    version: String(v.version),
    versionCode: Number(v.versionCode) || 0,
    reminderAt: r ? r.at : 0,
    important: r ? r.important : false,
  };
}

async function adminUpdateReminder(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const now = Date.now();
  const v = await versionInfo(env);
  const latest = v ? String(v.version) : null;
  const versions = await appVersions(env, now, 30);
  const total = versions.reduce((a, r) => a + r.n, 0);
  const upToDate = latest ? versions.filter((r) => r.version === latest).reduce((a, r) => a + r.n, 0) : 0;
  return json({
    latest, latestCode: v ? Number(v.versionCode) || 0 : 0, publishedAt: v ? String(v.publishedAt || "") : "",
    reminder: await updateReminder(env), versions, total, upToDate, serverTime: now,
  });
}

async function adminUpdateReminderSave(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const body = await readJson(request);
  if (body.action === "stop") {
    await env.DB.prepare("DELETE FROM settings WHERE key = 'update_reminder'").run();
    return json({ ok: true, reminder: null });
  }
  const value = { at: Date.now(), important: !!body.important };
  await env.DB.prepare(
    "INSERT INTO settings (key, value) VALUES ('update_reminder', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value"
  ).bind(JSON.stringify(value)).run();
  return json({ ok: true, reminder: value });
}

// ------------------------------------------------------------------ Liste des appareils

/**
 * Liste des appareils pour l'administration, 50 par page, du plus récent au plus ancien.
 * filter : all, subscribed, trial, blocked, gone (pas de nouvelles depuis 7 jours), outdated
 * (pas sur la dernière version). q : début du code appareil ou partie du modèle.
 */
async function adminDevices(request, env) {
  const sc = await statsScope(env, Date.now());
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const url = new URL(request.url);
  const filter = url.searchParams.get("filter") || "all";
  const q = (url.searchParams.get("q") || "").trim().slice(0, 40);
  const offset = Math.max(0, Math.min(100000, Number(url.searchParams.get("offset")) || 0));
  const list = deviceListScope(url);
  // ?day=AAAA-MM-JJ : appareils installés ce jour-là (heure du Cameroun, UTC+1).
  const day = /^\d{4}-\d{2}-\d{2}$/.test(url.searchParams.get("day") || "") ? Date.parse(url.searchParams.get("day") + "T00:00:00Z") - 3600 * 1000 : 0;
  const now = Date.now();
  const trial = trialMs(env);
  const last = "MAX(d.last_seen, COALESCE(p.last_ping, 0))";
  // Version la plus récente connue : à l'ouverture (device_info) ou au signe de vie (device_pings).
  const ver = "(CASE WHEN i.version IS NOT NULL AND i.version <> '' AND (p.last_ping IS NULL OR i.updated_at >= p.last_ping) THEN i.version ELSE p.version END)";
  const where = [];
  const args = [];
  if (filter === "subscribed") { where.push("s.expires_at > ?"); args.push(now); }
  else if (filter === "trial") { where.push("s.id IS NULL AND d.first_seen + ? > ?"); args.push(trial, now); }
  else if (filter === "blocked") {
    where.push("((s.id IS NULL AND d.first_seen + ? <= ?) OR (s.id IS NOT NULL AND s.expires_at + ? <= ?))");
    args.push(trial, now, GRACE_MS, now);
  } else if (filter === "gone") { where.push(`${last} <= ?`); args.push(now - 7 * DAY); }
  else if (filter === "outdated") {
    const v = await versionInfo(env);
    if (v) { where.push(`COALESCE(${ver}, '') <> ?`); args.push(String(v.version)); }
  } else {
    // 4.9.8 : catégories de MISSA Admin (voir DEVICE_GROUPS).
    const g = DEVICE_GROUPS[filter];
    if (g) { const [w, a] = g(now, trial, last); where.push(w); args.push(...a); }
  }
  if (day) { where.push("d.first_seen >= ? AND d.first_seen < ?"); args.push(day, day + DAY); }
  // ?country=CM : appareils de ce pays ; ?country=- : pays inconnu.
  const cc = (url.searchParams.get("country") || "").toUpperCase();
  if (cc === "-") where.push("(i.country IS NULL OR i.country = '')");
  else if (/^[A-Z]{2}$/.test(cc)) { where.push("i.country = ?"); args.push(cc); }
  if (q) {
    // Code, modèle, ou client payeur (nom, e-mail, téléphone, sans tenir compte des espaces).
    const digits = q.replace(/\D/g, "");
    where.push("(d.code LIKE ? OR d.model LIKE ? OR d.id IN (SELECT device_id FROM payment_customers WHERE " +
      "name LIKE ? OR email LIKE ?" + (digits.length >= 4 ? " OR REPLACE(REPLACE(REPLACE(phone, ' ', ''), '+', ''), '-', '') LIKE ?" : "") +
      ") OR s.owner_code IN (SELECT dd.code FROM devices dd JOIN payment_customers pc ON pc.device_id = dd.id WHERE " +
      "pc.name LIKE ? OR pc.email LIKE ?" + (digits.length >= 4 ? " OR REPLACE(REPLACE(REPLACE(pc.phone, ' ', ''), '+', ''), '-', '') LIKE ?" : "") + "))");
    const code = q.toUpperCase().replace(/[^A-Z0-9-]/g, "");
    args.push((code.startsWith("MISSA-") ? code : "%" + code) + "%", "%" + q + "%");
    const cust = ["%" + q + "%", "%" + q + "%"];
    if (digits.length >= 4) cust.push("%" + digits + "%");
    args.push(...cust, ...cust);
  }
  const sqlWhere = where.length ? " WHERE " + where.join(" AND ") : "";
  const from = ` FROM ${list} d LEFT JOIN subscriptions s ON s.id = d.subscription_id ` +
    "LEFT JOIN device_pings p ON p.id = d.id LEFT JOIN device_info i ON i.id = d.id";
  try {
    const count = await env.DB.prepare("SELECT COUNT(*) AS n" + from + sqlWhere).bind(...args).first();
    const { results } = await env.DB.prepare(
      "SELECT d.code, d.model, d.first_seen, d.last_seen, d.subscription_id, s.expires_at, s.owner_code, " +
      `p.last_ping, ${ver} AS version, i.android, i.country, ` +
      "(SELECT 1 FROM device_bans b WHERE b.id = d.id) AS banned, " +
      // Dernier client payeur de cet appareil, ou de l'appareil qui a payé l'abonnement.
      "(SELECT json_object('name', c.name, 'email', c.email, 'phone', c.phone, 'at', c.at) FROM payment_customers c " +
      "WHERE c.device_id = d.id OR c.device_id = (SELECT o.id FROM devices o WHERE o.code = s.owner_code) " +
      "ORDER BY c.at DESC LIMIT 1) AS customer, " +
      "(SELECT COUNT(*) FROM devices d2 WHERE d.subscription_id IS NOT NULL AND d2.subscription_id = d.subscription_id) AS linked, " +
      "(SELECT a.app FROM device_apps a WHERE a.id = d.id) AS app" +
      from + sqlWhere + " ORDER BY d.first_seen DESC LIMIT 50 OFFSET ?"
    ).bind(...args, offset).all();
    const items = (results || []).map((r) => {
      let state;
      if (r.expires_at && r.expires_at > now) state = "subscribed";
      else if (r.expires_at && r.expires_at + GRACE_MS > now) state = "grace";
      else if (!r.expires_at && r.first_seen + trial > now) state = "trial";
      else state = "blocked";
      return {
        code: r.code, model: r.model || "", version: r.version || "", android: r.android || "",
        country: r.country || "", firstSeen: r.first_seen, lastSeen: Math.max(r.last_seen || 0, r.last_ping || 0),
        lastOpen: r.last_seen, state, expiresAt: r.expires_at || 0,
        ownerCode: r.owner_code && r.owner_code !== r.code ? r.owner_code : "",
        linked: r.linked || 0,
        banned: !!r.banned,
        tracked: !!r.last_ping,
        trialEndsAt: r.first_seen + trial,
        customer: parseCustomer(r.customer),
        app: r.app === "missax" ? "missax" : "old",
      };
    });
    return json({ total: count ? count.n : 0, offset, items, serverTime: now });
  } catch (e) {
    console.error("admin devices", e);
    return json({ error: "server" }, 500);
  }
}

/** Client payeur lu en JSON dans la base, ou null. */
function parseCustomer(raw) {
  if (!raw) return null;
  try {
    const c = JSON.parse(raw);
    return { name: c.name || "", email: c.email || "", phone: c.phone || "", at: c.at || 0 };
  } catch {
    return null;
  }
}

/**
 * 4.9.8 : catégories d'appareils de MISSA Admin, dans l'ordre affiché. Chaque entrée renvoie
 * la condition SQL (sur devices d, subscriptions s, device_pings p) et ses paramètres.
 * « Dernier signe de vie » = ouverture de l'appli ou signal quotidien, le plus récent.
 */
const DEVICE_GROUPS = {
  active: (now, trial, last) => [`${last} > ?`, [now - DAY]],
  new: (now) => ["d.first_seen > ?", [now - 7 * DAY]],
  trial: (now, trial) => ["s.id IS NULL AND d.first_seen + ? > ?", [trial, now]],
  trialOver: (now, trial) => ["s.id IS NULL AND d.first_seen + ? <= ?", [trial, now]],
  subscribed: (now) => ["s.expires_at > ?", [now]],
  expiring: (now) => ["s.expires_at > ? AND s.expires_at <= ?", [now, now + 7 * DAY]],
  expired: (now) => ["s.id IS NOT NULL AND s.expires_at <= ?", [now]],
  silent: (now, trial, last) => [`${last} <= ? AND ${last} > ?`, [now - 3 * DAY, now - 7 * DAY]],
  gone: (now, trial, last) => [`${last} <= ?`, [now - 7 * DAY]],
  untracked: () => ["p.id IS NULL", []],
  banned: () => ["d.id IN (SELECT id FROM device_bans)", []],
};

/** Nombre d'appareils de chaque catégorie de MISSA Admin, en une seule lecture. */
/**
 * Suivi des téléchargements de MISSA X TV sur le site, jour par jour depuis le premier
 * (heure du Cameroun, UTC+1) : téléchargements et nouveaux appareils de chaque jour, et cumul.
 */
async function adminDownloadsDaily(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const now = Date.now();
  const sc = await statsScope(env, now);
  if (!sc.started) return json({ started: false, since: 0, totalDownloads: 0, totalInstalls: 0, days: [], serverTime: now });
  const TZ = 3600;
  const key = (col) => `strftime('%Y-%m-%d', ${col} / 1000 + ${TZ}, 'unixepoch')`;
  const all = async (sql) => ((await env.DB.prepare(sql).all()).results || []);
  const [dl, inst] = await Promise.all([
    all(`SELECT ${key("at")} AS k, COUNT(*) AS n FROM ${sc.downloads} downloads GROUP BY k`),
    all(`SELECT ${key("first_seen")} AS k, COUNT(*) AS n FROM ${sc.devices} devices GROUP BY k`),
  ]);
  const dlMap = Object.fromEntries(dl.map((r) => [r.k, r.n]));
  const instMap = Object.fromEntries(inst.map((r) => [r.k, r.n]));
  const label = (ms) => new Date(ms + TZ * 1000).toISOString().slice(0, 10);
  const days = [];
  const first = Math.max(sc.since, now - 400 * DAY);
  let cumDl = 0, cumInst = 0;
  for (let t = first; ; t += DAY) {
    const k = label(t);
    if (days.length && days[days.length - 1].day === k) continue;
    const d = dlMap[k] || 0, i = instMap[k] || 0;
    cumDl += d; cumInst += i;
    days.push({ day: k, downloads: d, installs: i, totalDownloads: cumDl, totalInstalls: cumInst });
    if (k === label(now) || days.length > 400) break;
  }
  return json({ started: true, since: sc.since, totalDownloads: cumDl, totalInstalls: cumInst, days: days.reverse(), serverTime: now });
}

/**
 * Nombre d'appareils par pays (pays vu par Cloudflare à l'ouverture de l'appli), avec ceux
 * installés ces 30 derniers jours et ceux actifs ces 7 derniers jours. ?app= comme la liste.
 */
async function adminDeviceCountries(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const list = deviceListScope(new URL(request.url));
  const now = Date.now();
  try {
    const { results } = await env.DB.prepare(
      "SELECT COALESCE(NULLIF(i.country, ''), '-') AS country, COUNT(*) AS n, " +
      "SUM(CASE WHEN d.first_seen > ? THEN 1 ELSE 0 END) AS recent, " +
      "SUM(CASE WHEN MAX(d.last_seen, COALESCE(p.last_ping, 0)) > ? THEN 1 ELSE 0 END) AS active " +
      `FROM ${list} d LEFT JOIN device_info i ON i.id = d.id LEFT JOIN device_pings p ON p.id = d.id ` +
      "GROUP BY 1 ORDER BY n DESC LIMIT 250"
    ).bind(now - 30 * DAY, now - 7 * DAY).all();
    const countries = (results || []).map((r) => ({ country: r.country, n: r.n || 0, recent: r.recent || 0, active: r.active || 0 }));
    return json({ total: countries.reduce((t, c) => t + c.n, 0), countries, serverTime: now });
  } catch (e) {
    console.error("device countries", e);
    return json({ error: "server" }, 500);
  }
}

/**
 * Profil complet d'un appareil (?code=MISSA-XXXX) : tous les moyens de contact laissés par
 * l'utilisateur (e-mail / WhatsApp de l'appli, nom, e-mail et téléphone saisis au paiement,
 * contact laissé dans les messages d'aide), l'historique des paiements, les messages d'aide,
 * les appareils qui partagent l'abonnement et le nombre de messages personnels envoyés.
 */
async function adminDeviceProfile(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const code = (new URL(request.url).searchParams.get("code") || "").trim().toUpperCase();
  if (!code) return json({ error: "bad_request" }, 400);
  try {
    const d = await env.DB.prepare(
      "SELECT d.id, d.code, d.subscription_id, i.country, i.android, i.version FROM devices d " +
      "LEFT JOIN device_info i ON i.id = d.id WHERE d.code = ?"
    ).bind(code).first();
    if (!d) return json({ error: "not_found" }, 404);
    const all = (q, ...a) => env.DB.prepare(q).bind(...a).all().then((r) => r.results || []).catch(() => []);
    const [contact, customers, payments, tickets, linked, messages] = await Promise.all([
      env.DB.prepare("SELECT type, value, country, lang, consent, source, created_at, updated_at, changes FROM user_contacts WHERE device_id = ?")
        .bind(d.id).first().catch(() => null),
      all("SELECT external_id, name, email, phone, at FROM payment_customers WHERE device_id = ? ORDER BY at DESC", d.id),
      all("SELECT external_id, plan, amount, currency, status, is_test, created_at, completed_at FROM payments WHERE device_id = ? ORDER BY created_at DESC LIMIT 50", d.id),
      all("SELECT id, at, category, message, contact, status, source FROM tickets WHERE code = ? ORDER BY at DESC LIMIT 50", code),
      d.subscription_id
        ? all("SELECT code, model, first_seen, last_seen FROM devices WHERE subscription_id = ? AND id != ? ORDER BY first_seen", d.subscription_id, d.id)
        : Promise.resolve([]),
      all("SELECT COUNT(*) AS n, SUM(CASE WHEN read_at IS NOT NULL THEN 1 ELSE 0 END) AS read FROM device_messages WHERE device_id = ?", d.id),
    ]);
    // Tous les contacts connus, sans doublon, avec leur provenance.
    const seen = new Set();
    const contacts = [];
    const add = (kind, value, from, at) => {
      const v = String(value || "").trim();
      if (!v) return;
      const key = kind + ":" + v.toLowerCase().replace(/[\s.-]/g, "");
      if (seen.has(key)) return;
      seen.add(key);
      contacts.push({ kind, value: v, from, at: at || 0 });
    };
    if (contact) add(contact.type === "whatsapp" ? "whatsapp" : "email", contact.value, "Appli (Restons en contact)", contact.updated_at);
    for (const c of customers) {
      add("name", c.name, "Paiement", c.at);
      add("email", c.email, "Paiement", c.at);
      add("phone", c.phone, "Paiement", c.at);
    }
    for (const t of tickets) {
      const v = String(t.contact || "").trim();
      if (!v) continue;
      add(v.includes("@") ? "email" : "phone", v, "Message d'aide", t.at);
    }
    const paid = payments.filter((p) => p.status === "COMPLETED" && !p.is_test);
    return json({
      code, country: d.country || "", android: d.android || "", version: d.version || "",
      contacts,
      contact: contact ? { type: contact.type, value: contact.value, consent: !!contact.consent, source: contact.source || "",
        lang: contact.lang || "", createdAt: contact.created_at, changes: contact.changes || 0 } : null,
      customers: customers.map((c) => ({ name: c.name || "", email: c.email || "", phone: c.phone || "", at: c.at })),
      payments: payments.map((p) => ({ id: p.external_id, plan: p.plan, amount: p.amount, currency: p.currency, status: p.status,
        test: !!p.is_test, at: p.completed_at || p.created_at })),
      totalPaid: paid.reduce((t, p) => t + (p.amount || 0), 0),
      currency: paid.length ? paid[0].currency : "",
      tickets: tickets.map((t) => ({ id: t.id, at: t.at, category: t.category, message: t.message, contact: t.contact || "", status: t.status })),
      linked: linked.map((l) => ({ code: l.code, model: l.model || "", firstSeen: l.first_seen, lastSeen: l.last_seen })),
      messagesSent: (messages[0] && messages[0].n) || 0,
      messagesRead: (messages[0] && messages[0].read) || 0,
    });
  } catch (e) {
    console.error("device profile", e);
    return json({ error: "server" }, 500);
  }
}

async function adminDeviceGroups(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const list = deviceListScope(new URL(request.url));
  const now = Date.now();
  const trial = trialMs(env);
  const last = "MAX(d.last_seen, COALESCE(p.last_ping, 0))";
  const parts = [];
  const args = [];
  for (const [name, g] of Object.entries(DEVICE_GROUPS)) {
    const [w, a] = g(now, trial, last);
    parts.push(`SUM(CASE WHEN ${w} THEN 1 ELSE 0 END) AS ${name}`);
    args.push(...a);
  }
  try {
    const row = await env.DB.prepare(
      "SELECT COUNT(*) AS total, " + parts.join(", ") +
      ` FROM ${list} d LEFT JOIN subscriptions s ON s.id = d.subscription_id LEFT JOIN device_pings p ON p.id = d.id`
    ).bind(...args).first();
    const groups = {};
    for (const name of Object.keys(DEVICE_GROUPS)) groups[name] = (row && row[name]) || 0;
    return json({ total: (row && row.total) || 0, groups, order: Object.keys(DEVICE_GROUPS), serverTime: now });
  } catch (e) {
    console.error("device groups", e);
    return json({ error: "server" }, 500);
  }
}

/**
 * Bloque (banned: true) ou débloque un appareil par son code. Au prochain contact (ouverture
 * de l'appli, ou au plus tard quand son jeton de 12 h expire), l'appli affiche le message de
 * blocage et ne reçoit plus de contenus.
 */
async function adminBan(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const body = await readJson(request);
  const code = normCode(body.code);
  if (!code) return json({ error: "bad_code" }, 400);
  const device = await env.DB.prepare("SELECT id FROM devices WHERE code = ?").bind(code).first();
  if (!device) return json({ error: "unknown_code" }, 404);
  if (body.banned) {
    const note = String(body.note || "").slice(0, 200) || null;
    await env.DB.prepare("INSERT OR REPLACE INTO device_bans (id, at, note) VALUES (?, ?, ?)")
      .bind(device.id, Date.now(), note).run();
  } else {
    await env.DB.prepare("DELETE FROM device_bans WHERE id = ?").bind(device.id).run();
  }
  return json({ ok: true, code, banned: !!body.banned });
}

async function createDevice(env, deviceId, model, now) {
  for (let i = 0; i < 6; i++) {
    const code = newCode();
    await env.DB.prepare(
      "INSERT OR IGNORE INTO devices (id, code, first_seen, last_seen, model) VALUES (?, ?, ?, ?, ?)"
    ).bind(deviceId, code, now, now, model).run();
    const row = await env.DB.prepare("SELECT * FROM devices WHERE id = ?").bind(deviceId).first();
    if (row) return row; // créé ici, ou en parallèle par une autre requête
    // Sinon le code tiré était déjà pris : on en tire un autre.
  }
  throw new Error("code_generation_failed");
}

async function deviceState(env, deviceId, now, request) {
  const device = await env.DB.prepare("SELECT * FROM devices WHERE id = ?").bind(deviceId).first();
  let expiresAt = 0;
  if (device.subscription_id) {
    const sub = await env.DB.prepare("SELECT expires_at FROM subscriptions WHERE id = ?")
      .bind(device.subscription_id).first();
    expiresAt = sub ? sub.expires_at : 0;
  }
  const trialEndsAt = device.first_seen + trialMs(env);
  const graceEndsAt = expiresAt ? expiresAt + GRACE_MS : 0;
  let state;
  if (expiresAt > now) state = "active";
  else if (graceEndsAt > now) state = "grace";
  else if (!expiresAt && trialEndsAt > now) state = "trial";
  else state = "blocked";
  // 4.9.8 : appareil bloqué à la main depuis MISSA Admin : prime sur tout le reste, même
  // quand le blocage après l'essai n'est pas activé.
  let banned = false;
  try {
    banned = !!(await env.DB.prepare("SELECT 1 AS b FROM device_bans WHERE id = ?").bind(deviceId).first());
  } catch (e) {
    console.error("device_bans", e);
  }
  if (banned) state = "banned";
  const origin = new URL(request.url).origin;
  return {
    enforced: env.LICENCE_ENFORCED === "1",
    state,
    code: device.code,
    trialEndsAt,
    expiresAt,
    graceEndsAt,
    serverTime: now,
    payUrl: `${origin}/activer/?code=${encodeURIComponent(device.code)}`,
  };
}

// ---------------------------------------------------------------- page de paiement

/** Page « Activer » : état d'un code saisi ou scanné. */
async function codeInfo(request, env) {
  const code = normCode(new URL(request.url).searchParams.get("code"));
  if (!code) return json({ error: "bad_code" }, 400);
  const device = await env.DB.prepare("SELECT * FROM devices WHERE code = ?").bind(code).first();
  if (!device) return json({ error: "unknown_code" }, 404);
  if (await isLegacyDevice(env, device)) return json({ error: "app_retired" }, 410);
  const now = Date.now();
  await reconcilePending(env, device.id, now);
  const st = await deviceState(env, device.id, now, request);
  return json({
    code: st.code,
    state: st.state,
    expiresAt: st.expiresAt,
    trialEndsAt: st.trialEndsAt,
    paymentsReady: sebpayReady(env) || kpayReady(env),
    chariowReady: chariowReady(env),
    plans: Object.fromEntries(Object.entries(PLANS).filter(([k]) => k !== "month").map(([k, p]) => [k, {
      amount: p.amount, currency: p.currency, days: p.days,
    }])),
  });
}

/** Crée le paiement (page de paiement hébergée SebPay, ou KPay sans SebPay) et renvoie son adresse. */
async function pay(request, env) {
  const body = await readJson(request);
  const code = normCode(body.code);
  const plan = Object.prototype.hasOwnProperty.call(PLANS, body.plan) ? PLANS[body.plan] : null;
  if (!code || !plan) return json({ error: "bad_request" }, 400);
  if (await isLegacyDevice(env, await env.DB.prepare("SELECT * FROM devices WHERE code = ?").bind(code).first())) {
    return json({ error: "app_retired" }, 410);
  }
  if (sebpayReady(env)) return await sebpayPay(request, env, code, body.plan, plan);
  if (!kpayReady(env)) return json({ error: "payments_not_configured" }, 503);
  const device = await env.DB.prepare("SELECT id FROM devices WHERE code = ?").bind(code).first();
  if (!device) return json({ error: "unknown_code" }, 404);

  const now = Date.now();
  const externalId = "MTV-" + randomHex(10);
  const origin = new URL(request.url).origin;
  const returnUrl = `${origin}/activer/?code=${encodeURIComponent(code)}&retour=1`;

  const res = await fetch(`${KPAY_BASE}/payments/init`, {
    method: "POST",
    headers: kpayHeaders(env),
    body: JSON.stringify({
      amount: plan.amount,
      currency: plan.currency,
      externalId,
      returnUrl,
      description: `MISSA X TV — abonnement ${plan.label} (${code})`,
      metadata: { code, plan: body.plan },
    }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || !data.gatewayUrl) {
    console.error("KPay init", res.status, JSON.stringify(data));
    return json({ error: "kpay_error" }, 502);
  }
  await env.DB.prepare(
    `INSERT INTO payments (external_id, device_id, plan, amount, currency, kpay_ref, status, is_test, created_at)
     VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)`
  ).bind(externalId, device.id, body.plan, plan.amount, plan.currency, data.reference || data.id || null,
    data.isTest ? 1 : 0, now).run();
  return json({ gatewayUrl: data.gatewayUrl });
}

/** Ajoute un appareil à l'abonnement d'un autre appareil (2 appareils par abonnement). */
async function link(request, env) {
  const body = await readJson(request);
  const code = normCode(body.code);
  const ownerCode = normCode(body.ownerCode);
  if (!code || !ownerCode || code === ownerCode) return json({ error: "bad_request" }, 400);
  const now = Date.now();
  // Anti-devinette : au plus 10 essais ratés par appareil et par heure.
  const tries = await env.DB.prepare("SELECT COUNT(*) AS n FROM link_attempts WHERE code = ? AND at > ?")
    .bind(code, now - 60 * 60 * 1000).first();
  if (tries && tries.n >= 10) return json({ error: "too_many_attempts" }, 429);
  const failed = async (body, status) => {
    await env.DB.prepare("INSERT INTO link_attempts (code, at) VALUES (?, ?)").bind(code, now).run();
    if (Math.random() < 0.05) {
      await env.DB.prepare("DELETE FROM link_attempts WHERE at < ?").bind(now - 24 * 60 * 60 * 1000).run();
    }
    return json(body, status);
  };
  const device = await env.DB.prepare("SELECT * FROM devices WHERE code = ?").bind(code).first();
  const owner = await env.DB.prepare("SELECT * FROM devices WHERE code = ?").bind(ownerCode).first();
  if (!device) return json({ error: "unknown_code" }, 404);
  if (!owner) return await failed({ error: "unknown_code" }, 404);
  if ((await isLegacyDevice(env, device)) || (await isLegacyDevice(env, owner))) return json({ error: "app_retired" }, 410);
  if (!owner.subscription_id) return await failed({ error: "no_subscription" }, 409);
  const sub = await env.DB.prepare("SELECT * FROM subscriptions WHERE id = ?").bind(owner.subscription_id).first();
  if (!sub || sub.expires_at <= now) return await failed({ error: "no_subscription" }, 409);
  if (device.subscription_id === sub.id) return json({ ok: true });
  const used = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM devices WHERE subscription_id = ? AND last_seen > ?"
  ).bind(sub.id, now - DEVICE_STALE_MS).first();
  if ((used ? used.n : 0) >= MAX_DEVICES) return json({ error: "too_many_devices" }, 409);
  await env.DB.prepare("UPDATE devices SET subscription_id = ? WHERE id = ?").bind(sub.id, device.id).run();
  return json({ ok: true });
}

// ---------------------------------------------------------------- Chariow

// Clients hors d'Afrique : ils achètent une clé de licence sur la boutique Chariow (carte
// bancaire) et la saisissent dans l'appli ou sur la page Activer. Le serveur relit la clé chez
// Chariow (jamais de confiance dans l'appli), l'utilise une seule fois et prolonge
// l'abonnement de l'appareil du nombre de jours du produit acheté.
const CHARIOW_API = "https://api.chariow.com/v1";
// Produits « Licence » de la boutique Missa Media : identifiant Chariow → jours d'abonnement.
const CHARIOW_PRODUCTS = {
  prd_18iclles: 30, // MISSA X TV – Abonnement 1 mois
  prd_l470a059: 90, // MISSA X TV – Abonnement 3 mois
  prd_fkxec1pt: 180, // MISSA X TV – Abonnement 6 mois
  prd_7tpisuty: 365, // MISSA X TV – Abonnement 1 an
};
const DAYS_TO_PLAN = { 30: "m1", 90: "m3", 180: "m6", 365: "year" };

/** Clé API Chariow nettoyée (espaces ou guillemets collés par erreur). */
function chariowKey(env) {
  return String(env.CHARIOW_API_KEY || "").trim().replace(/^["']+|["']+$/g, "");
}

function chariowReady(env) {
  return chariowKey(env).length > 0;
}

/** Clé de licence saisie : majuscules, groupes de 4 séparés par des tirets (format Chariow). */
function normLicenceKey(v) {
  const s = String(v || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  if (s.length < 8 || s.length > 40) return null;
  return s.length % 4 === 0 ? s.match(/.{4}/g).join("-") : s;
}

/** Table des produits, complétée ou corrigée par la variable CHARIOW_PRODUCTS. */
function chariowProducts(env) {
  const map = { ...CHARIOW_PRODUCTS };
  for (const part of String(env.CHARIOW_PRODUCTS || "").split(",")) {
    const [id, d] = part.split(":").map((s) => (s || "").trim());
    const days = Number(d);
    if (/^prd_[a-z0-9]+$/i.test(id) && days > 0 && days <= 3660) map[id] = days;
  }
  return map;
}

/** Jours d'abonnement d'un produit Chariow ; d'après son nom s'il n'est pas dans la table. */
function chariowDays(env, product) {
  if (!product) return 0;
  const days = chariowProducts(env)[product.id];
  if (days) return days;
  const name = String(product.name || "").toLowerCase();
  if (/\b(1|un)\s*an\b|12\s*mois|annuel/.test(name)) return 365;
  const m = name.match(/\b(\d{1,2})\s*mois\b/);
  if (m && Number(m[1]) >= 1 && Number(m[1]) <= 11) return 30 * Number(m[1]);
  return 0;
}

/** Active cet appareil avec une clé de licence achetée sur Chariow. */
async function redeem(request, env) {
  const body = await readJson(request);
  const key = normLicenceKey(body.key);
  const deviceId = String(body.deviceId || "");
  const byId = /^[a-f0-9]{64}$/.test(deviceId);
  if (!key || (!byId && !normCode(body.code))) return json({ error: "bad_request" }, 400);
  if (!chariowReady(env)) return json({ error: "not_configured" }, 503);
  // Depuis l'appli : identifiant d'appareil et preuve de la clé d'appareil (comme /licence).
  // Depuis la page Activer : code MISSA de l'appareil.
  if (byId) {
    const refused = await checkDeviceProof(env, body, deviceId, json);
    if (refused) return refused;
  }
  const now = Date.now();
  const device = byId
    ? await env.DB.prepare("SELECT * FROM devices WHERE id = ?").bind(deviceId).first()
    : await env.DB.prepare("SELECT * FROM devices WHERE code = ?").bind(normCode(body.code)).first();
  if (!device) return json({ error: "unknown_code" }, 404);
  const code = device.code;
  if (await isLegacyDevice(env, device)) return json({ error: "app_retired" }, 410);
  // Anti-devinette (mêmes compteurs que le rattachement) : 10 essais ratés par heure.
  const tries = await env.DB.prepare("SELECT COUNT(*) AS n FROM link_attempts WHERE code = ? AND at > ?")
    .bind(code, now - 60 * 60 * 1000).first();
  if (tries && tries.n >= 10) return json({ error: "too_many_attempts" }, 429);
  const failed = async (res, status) => {
    await env.DB.prepare("INSERT INTO link_attempts (code, at) VALUES (?, ?)").bind(code, now).run();
    return json(res, status);
  };

  // Clé déjà utilisée : sans effet pour le même appareil ou le même abonnement.
  const used = await env.DB.prepare("SELECT * FROM chariow_redemptions WHERE license_key = ?").bind(key).first();
  if (used) {
    const mine = used.device_id === device.id || (device.subscription_id && used.subscription_id === device.subscription_id);
    return mine ? json({ ok: true, days: used.days, already: true }) : await failed({ error: "key_used" }, 409);
  }

  let res;
  try {
    res = await fetch(`${CHARIOW_API}/licenses/${encodeURIComponent(key)}`, {
      headers: { Authorization: `Bearer ${chariowKey(env)}`, Accept: "application/json" },
    });
  } catch (e) {
    console.error("Chariow injoignable", e);
    return json({ error: "chariow_unreachable" }, 502);
  }
  if (res.status === 404) return await failed({ error: "unknown_key" }, 404);
  if (res.status === 401 || res.status === 403) {
    console.error("Chariow : clé API refusée", res.status);
    return json({ error: "not_configured" }, 503);
  }
  const payload = await res.json().catch(() => ({}));
  if (!res.ok) {
    console.error("Chariow", res.status, JSON.stringify(payload).slice(0, 300));
    return json({ error: "chariow_error" }, 502);
  }
  const lic = payload && payload.data ? payload.data : payload;
  // La recherche accepte aussi l'identifiant interne (license_...) : seule la vraie clé compte.
  const licKey = String((lic && lic.license && lic.license.key) || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  if (!lic || licKey !== key.replace(/-/g, "")) return await failed({ error: "unknown_key" }, 404);
  if (lic.product && lic.product.type && lic.product.type !== "license") return await failed({ error: "unknown_key" }, 404);
  if (lic.status === "revoked" || lic.revoked_at) return json({ error: "key_revoked" }, 409);
  if (lic.is_expired || lic.status === "expired") return json({ error: "key_expired" }, 409);
  const days = chariowDays(env, lic.product);
  if (!days) {
    console.error("Chariow : produit sans durée", lic.product && lic.product.id);
    return json({ error: "unknown_product" }, 409);
  }

  const price = lic.product && lic.product.pricing && (lic.product.pricing.effective || lic.product.pricing.price);
  const currency = String((price && price.currency) || "XAF").toUpperCase().slice(0, 8);
  const amount = Math.round(Number(price && price.value) || 0);
  const email = lic.customer ? cleanField(lic.customer.email, 200) : null;
  // Une seule utilisation, même avec deux saisies simultanées (clé primaire).
  const ins = await env.DB.prepare(
    `INSERT OR IGNORE INTO chariow_redemptions
       (license_key, license_id, product_id, days, device_id, customer_email, amount, currency, redeemed_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`
  ).bind(key, lic.id ? String(lic.id) : null, lic.product ? String(lic.product.id) : null, days, device.id,
    email || null, amount, currency, now).run();
  if (!ins.meta || ins.meta.changes !== 1) return json({ error: "key_used" }, 409);

  await extend(env, device.id, days * DAY, now);
  const fresh = await env.DB.prepare("SELECT subscription_id FROM devices WHERE id = ?").bind(device.id).first();
  await env.DB.prepare("UPDATE chariow_redemptions SET subscription_id = ? WHERE license_key = ?")
    .bind(fresh ? fresh.subscription_id : null, key).run();
  // Ligne de paiement pour les statistiques (revenus en FCFA : montant compté seulement en XAF).
  try {
    await env.DB.prepare(
      `INSERT OR IGNORE INTO payments (external_id, device_id, plan, amount, currency, kpay_ref, status, is_test, created_at, completed_at)
       VALUES (?, ?, ?, ?, ?, ?, 'COMPLETED', 0, ?, ?)`
    ).bind("CHW-" + key, device.id, DAYS_TO_PLAN[days] || "d" + days, currency === "XAF" ? amount : 0, currency,
      lic.id ? String(lic.id) : null, now, now).run();
  } catch (e) {
    console.error("Chariow : ligne de paiement", e);
  }
  // Marque la licence comme utilisée chez Chariow (sans effet si elle l'est déjà).
  if (lic.status === "pending_activation") {
    try {
      await fetch(`${CHARIOW_API}/licenses/${encodeURIComponent(key)}/activate`, {
        method: "POST",
        headers: { Authorization: `Bearer ${chariowKey(env)}`, "Content-Type": "application/json", Accept: "application/json" },
        body: JSON.stringify({ device_identifier: device.code }),
      });
    } catch (e) {
      console.error("Chariow : activation", e);
    }
  }
  const st = await deviceState(env, device.id, now, request);
  return json({ ok: true, days, expiresAt: st.expiresAt });
}

// ---------------------------------------------------------------- KPay

/** Notification signée de KPay : seule source qui valide un paiement. */
async function webhook(request, env) {
  const raw = await request.text();
  const sig = request.headers.get("x-kpay-signature") || "";
  if (!env.KPAY_WEBHOOK_SECRET) return new Response("not configured", { status: 503 });
  const expected = await hmacHex(env.KPAY_WEBHOOK_SECRET, raw);
  if (!timingSafeEqual(sig.toLowerCase(), expected)) return new Response("invalid signature", { status: 400 });
  let ev;
  try { ev = JSON.parse(raw); } catch { return new Response("bad json", { status: 400 }); }
  if (!ev.externalId) return new Response("OK");
  const status = String(ev.status || "").toUpperCase();
  if (status === "COMPLETED") {
    await applyCompleted(env, ev.externalId, Number(ev.amount), ev.reference || ev.paymentId);
  } else if (status === "FAILED" || status === "CANCELLED") {
    await env.DB.prepare("UPDATE payments SET status = ? WHERE external_id = ? AND status = 'PENDING'")
      .bind(status, ev.externalId).run();
  }
  return new Response("OK");
}

/** Interroge KPay pour les paiements en attente (au plus toutes les 15 s, pendant 2 h). */
async function reconcilePending(env, deviceId, now) {
  if (sebpayReady(env)) await sebpayReconcile(env, deviceId, now);
  if (!kpayReady(env)) return;
  const { results } = await env.DB.prepare(
    `SELECT external_id, kpay_ref FROM payments
     WHERE device_id = ? AND status = 'PENDING' AND created_at > ? AND last_check < ? AND kpay_ref IS NOT NULL
       AND external_id LIKE 'MTV-%'
     LIMIT 3`
  ).bind(deviceId, now - 2 * 60 * 60 * 1000, now - 15000).all();
  for (const p of results || []) {
    await env.DB.prepare("UPDATE payments SET last_check = ? WHERE external_id = ?").bind(now, p.external_id).run();
    try {
      const res = await fetch(`${KPAY_BASE}/payments/${encodeURIComponent(p.kpay_ref)}`, { headers: kpayHeaders(env) });
      if (!res.ok) continue;
      const data = await res.json();
      if (data.externalId && data.externalId !== p.external_id) continue;
      const status = String(data.status || "").toUpperCase();
      if (status === "COMPLETED") await applyCompleted(env, p.external_id, Number(data.amount), data.reference);
      else if (status === "FAILED" || status === "CANCELLED") {
        await env.DB.prepare("UPDATE payments SET status = ? WHERE external_id = ? AND status = 'PENDING'")
          .bind(status, p.external_id).run();
      }
    } catch (e) {
      console.error("KPay status", e);
    }
  }
}

/** Valide un paiement une seule fois et prolonge l'abonnement de l'appareil. */
async function applyCompleted(env, externalId, amount, reference) {
  const payment = await env.DB.prepare("SELECT * FROM payments WHERE external_id = ?").bind(externalId).first();
  if (!payment) return;
  const plan = Object.prototype.hasOwnProperty.call(PLANS, payment.plan) ? PLANS[payment.plan] : null;
  if (!plan) return;
  // Le montant est fixé par ce serveur à la création (le client ne peut pas le changer sur
  // la page KPay). En Mobile Money hors zone XAF/XOF, KPay peut le convertir dans la devise
  // de l'opérateur : on le note seulement.
  if (amount !== payment.amount) console.log("Montant converti", externalId, amount);
  const now = Date.now();
  const upd = await env.DB.prepare(
    "UPDATE payments SET status = 'COMPLETED', completed_at = ?, kpay_ref = COALESCE(?, kpay_ref) WHERE external_id = ? AND status != 'COMPLETED'"
  ).bind(now, reference || null, externalId).run();
  if (!upd.meta || upd.meta.changes !== 1) return; // déjà traité (notification reçue deux fois)
  await extend(env, payment.device_id, plan.days * DAY, now);
}

async function extend(env, deviceId, durationMs, now) {
  const device = await env.DB.prepare("SELECT * FROM devices WHERE id = ?").bind(deviceId).first();
  if (!device) return;
  let sub = device.subscription_id
    ? await env.DB.prepare("SELECT * FROM subscriptions WHERE id = ?").bind(device.subscription_id).first()
    : null;
  if (!sub) {
    const id = "sub_" + randomHex(10);
    await env.DB.batch([
      env.DB.prepare("INSERT INTO subscriptions (id, owner_code, expires_at, created_at) VALUES (?, ?, ?, ?)")
        .bind(id, device.code, now + durationMs, now),
      env.DB.prepare("UPDATE devices SET subscription_id = ? WHERE id = ?").bind(id, deviceId),
    ]);
    return;
  }
  // Renouvellement : on ajoute la durée à la date de fin si elle n'est pas encore passée.
  await env.DB.prepare("UPDATE subscriptions SET expires_at = MAX(expires_at, ?) + ? WHERE id = ?")
    .bind(now, durationMs, sub.id).run();
}

// ---------------------------------------------------------------- SebPay

/** Clé SebPay nettoyée (espaces, retours à la ligne ou guillemets collés par erreur). */
function sebpayKey(env, name) {
  return String(env[name] || "").replace(/^[\s"']+|[\s"']+$/g, "");
}

function sebpayReady(env) {
  return !!(sebpayKey(env, "SEBPAY_PUBLIC_KEY") && sebpayKey(env, "SEBPAY_SECRET_KEY"));
}

/** Forme d'une clé, sans son contenu : pour repérer une clé mal copiée. */
function keyShape(v) {
  return {
    prefix: (v.match(/^(pk|sk|whsec)_(live|test)_/) || [""])[0] || v.slice(0, 3),
    length: v.length,
    masked: /…|\.\.\./.test(v),
    spaces: /\s/.test(v),
  };
}

function kpayReady(env) {
  return !!(env.KPAY_API_KEY && env.KPAY_SECRET_KEY);
}

function sebpayLive(env) {
  return sebpayKey(env, "SEBPAY_PUBLIC_KEY").startsWith("pk_live_");
}

function sebpayBase(env) {
  const custom = String(env.SEBPAY_API_URL || "").trim().replace(/\/+$/, "");
  if (/^https:\/\/[a-z0-9.-]+(\/[\w./-]*)?$/i.test(custom)) return custom;
  return sebpayLive(env) ? SEBPAY_LIVE : SEBPAY_SANDBOX;
}

function sebpayHeaders(env) {
  return {
    "X-Public-Key": sebpayKey(env, "SEBPAY_PUBLIC_KEY"),
    "X-Secret-Key": sebpayKey(env, "SEBPAY_SECRET_KEY"),
    "Content-Type": "application/json",
    Accept: "application/json",
  };
}

/** Réponses SebPay : enveloppe { success, data } (on accepte aussi l'objet nu). */
function sebpayData(body) {
  return body && typeof body === "object" && body.data && typeof body.data === "object" ? body.data : body;
}

/**
 * Crée une session de checkout hébergé : SebPay affiche la page de paiement (le client y
 * choisit son pays, son opérateur, saisit son numéro et l'OTP si besoin) et renvoie son
 * adresse. Après un refus, le client peut réessayer sur la même page pendant 30 minutes.
 */
async function sebpayPay(request, env, code, planId, plan) {
  const device = await env.DB.prepare("SELECT id FROM devices WHERE code = ?").bind(code).first();
  if (!device) return json({ error: "unknown_code" }, 404);
  const now = Date.now();
  const externalId = SEBPAY_PREFIX + randomHex(10);
  const origin = new URL(request.url).origin;
  const pageUrl = `${origin}/activer/?code=${encodeURIComponent(code)}`;
  // Le franc CFA de l'Ouest (XOF) et celui du Centre (XAF) ont la même valeur. SebPay
  // travaille en XOF : on lui envoie le montant en XOF pour éviter une conversion.
  const currency = plan.currency === "XAF" ? "XOF" : plan.currency;
  const res = await fetch(`${sebpayBase(env)}/checkout/sessions`, {
    method: "POST",
    headers: sebpayHeaders(env),
    body: JSON.stringify({
      amount: plan.amount,
      currency,
      redirect_url: `${pageUrl}&retour=1`,
      cancel_url: pageUrl,
      callback_url: `${origin}/api/sebpay-webhook`,
      external_reference: externalId,
      description: `MISSA X TV — abonnement ${plan.label} (${code})`,
      metadata: { external_id: externalId, code, plan: planId },
    }),
  });
  const body = await res.json().catch(() => ({}));
  const data = sebpayData(body) || {};
  if (!res.ok || !data.checkout_url || !data.id) {
    console.error("SebPay checkout", res.status, JSON.stringify(body));
    // Code d'erreur SebPay (jamais de clé) : visible dans la réponse pour le diagnostic.
    const errors = body && typeof body.errors === "object" && body.errors ? body.errors : {};
    return json({
      error: "payment_provider_error",
      provider: {
        status: res.status,
        code: typeof errors.code === "string" ? errors.code.slice(0, 60) : null,
        message: typeof body.message === "string" ? body.message.slice(0, 200) : null,
        live: sebpayLive(env),
        keys: res.status === 401 ? {
          public: keyShape(sebpayKey(env, "SEBPAY_PUBLIC_KEY")),
          secret: keyShape(sebpayKey(env, "SEBPAY_SECRET_KEY")),
        } : undefined,
      },
    }, 502);
  }
  await env.DB.prepare(
    `INSERT INTO payments (external_id, device_id, plan, amount, currency, kpay_ref, status, is_test, created_at)
     VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)`
  ).bind(externalId, device.id, planId, plan.amount, plan.currency, String(data.id),
    sebpayLive(env) ? 0 : 1, now).run();
  return json({ gatewayUrl: data.checkout_url });
}

/**
 * Relit chez SebPay l'état d'une session de checkout (« kpay_ref » contient l'identifiant de
 * session pour les paiements MTB-). SebPay revérifie auprès de l'opérateur un paiement encore
 * en attente avant de répondre : c'est cette lecture qui fait foi, jamais le webhook seul.
 */
async function sebpayRead(env, payment) {
  // Identifiant de session (cs_…) tant que le paiement est en attente ; après validation, la
  // référence SebPay de la transaction le remplace : on relit alors par notre référence.
  const ref = /^cs_/.test(String(payment.kpay_ref || "")) ? payment.kpay_ref : payment.external_id;
  const res = await fetch(`${sebpayBase(env)}/checkout/sessions/${encodeURIComponent(ref)}`,
    { headers: sebpayHeaders(env) });
  if (!res.ok) return null;
  return sebpayData(await res.json().catch(() => ({}))) || {};
}

async function sebpayCheck(env, payment) {
  const data = await sebpayRead(env, payment);
  if (!data) return null;
  if (data.external_reference && data.external_reference !== payment.external_id) return null;
  const session = String(data.status || "").toLowerCase();
  const tx = String(data.transaction_status || "").toLowerCase();
  if (tx === "approved") {
    await applyCompleted(env, payment.external_id, payment.amount, data.transaction_id ? String(data.transaction_id) : null);
    await saveCustomer(env, payment.external_id, sebpayCustomer(data));
    return "COMPLETED";
  }
  // Un essai refusé (transaction rejected) ne clôt pas la session : le client peut réessayer
  // sur la même page, avec un autre numéro ou un autre opérateur. Seule l'expiration de la
  // session (30 minutes, sans paiement en cours) la clôt.
  if (session === "expired" && tx !== "pending") {
    await env.DB.prepare("UPDATE payments SET status = 'CANCELLED' WHERE external_id = ? AND status IN ('PENDING', 'FAILED')")
      .bind(payment.external_id).run();
    return "CANCELLED";
  }
  return tx === "rejected" ? "RETRY" : "PENDING";
}

/** Paiements SebPay en attente d'un appareil (au plus toutes les 15 s, pendant 2 h). */
async function sebpayReconcile(env, deviceId, now) {
  const { results } = await env.DB.prepare(
    `SELECT external_id, kpay_ref, amount FROM payments
     WHERE device_id = ? AND status IN ('PENDING', 'FAILED') AND created_at > ? AND last_check < ?
       AND kpay_ref IS NOT NULL AND external_id LIKE 'MTB-%'
     ORDER BY created_at DESC LIMIT 3`
  ).bind(deviceId, now - 2 * 60 * 60 * 1000, now - 15000).all();
  for (const p of results || []) {
    await env.DB.prepare("UPDATE payments SET last_check = ? WHERE external_id = ?").bind(now, p.external_id).run();
    try { await sebpayCheck(env, p); } catch (e) { console.error("SebPay status", e); }
  }
}

/**
 * Webhook SebPay (checkout.approved, checkout.rejected...). En-tête X-SebPay-Webhook-Signature :
 * « t=<horodatage>,v1=<HMAC-SHA256 de "t.corps brut"> » (deux v1 pendant 24 h après un
 * changement de secret). Horodatage à moins de 5 minutes. Le webhook ne valide rien à lui
 * seul : on relit la session chez SebPay avant d'activer.
 */
async function sebpayWebhook(request, env) {
  if (!env.SEBPAY_WEBHOOK_SECRET || !sebpayReady(env)) return new Response("not configured", { status: 503 });
  const raw = await request.text();
  const header = request.headers.get("x-sebpay-webhook-signature") || "";
  let ts = "";
  const sigs = [];
  for (const part of header.split(",")) {
    const i = part.indexOf("=");
    if (i < 0) continue;
    const k = part.slice(0, i).trim();
    const v = part.slice(i + 1).trim().toLowerCase();
    if (k === "t") ts = v;
    else if (k === "v1") sigs.push(v);
  }
  if (!/^\d+$/.test(ts) || Math.abs(Date.now() / 1000 - Number(ts)) > 300) {
    return new Response("stale", { status: 403 });
  }
  const expected = await hmacHex(sebpayKey(env, "SEBPAY_WEBHOOK_SECRET"), `${ts}.${raw}`);
  if (!sigs.some((s) => timingSafeEqual(s, expected))) return new Response("invalid signature", { status: 403 });
  let ev;
  try { ev = JSON.parse(raw); } catch { return new Response("bad json", { status: 400 }); }
  const ref = String(ev.external_reference || (ev.metadata && ev.metadata.external_id) || "");
  if (!ref.startsWith(SEBPAY_PREFIX)) return new Response("OK");
  const p = await env.DB.prepare(
    `SELECT external_id, kpay_ref, amount FROM payments
     WHERE external_id = ? AND status IN ('PENDING', 'FAILED', 'CANCELLED') AND kpay_ref IS NOT NULL`
  ).bind(ref).first();
  // Numéro du payeur, envoyé dans le webhook (signé) : gardé même si la session ne le redonne pas.
  if (String(ev.status || "").toLowerCase() === "approved") {
    await saveCustomer(env, ref, sebpayCustomer(ev)).catch((e) => console.error("SebPay client", e));
  }
  if (p) {
    try {
      const st = await sebpayCheck(env, p);
      if (st === "COMPLETED") console.log("SebPay payé", p.external_id, ev.transaction_id || "");
    } catch (e) {
      console.error("SebPay webhook check", e);
    }
  }
  return new Response("OK");
}

// ---------------------------------------------------------------- clients payeurs

/** Texte propre et court, ou null. */
function cleanField(v, max) {
  if (v == null || typeof v === "object") return null;
  const t = String(v).replace(/[\u0000-\u001f\u007f]/g, " ").replace(/\s+/g, " ").trim();
  return t ? t.slice(0, max) : null;
}

/**
 * Nom, e-mail et téléphone saisis par le client sur la page SebPay, d'après une session de
 * checkout ou un webhook (champs customer_*, ou objet customer / payer / transaction).
 */
function sebpayCustomer(data) {
  const out = { name: null, email: null, phone: null };
  const scan = (o) => {
    if (!o || typeof o !== "object") return;
    out.name = out.name || cleanField(o.customer_name || o.payer_name || o.full_name, 120) ||
      cleanField([o.first_name || o.firstname, o.last_name || o.lastname].filter(Boolean).join(" "), 120);
    out.email = out.email || cleanField(o.customer_email || o.payer_email, 160);
    out.phone = out.phone || cleanField(o.customer_phone || o.payer_phone || o.phone_number || o.msisdn, 40);
  };
  scan(data);
  for (const k of ["customer", "payer", "client", "transaction", "last_transaction"]) {
    const o = data && data[k];
    if (o && typeof o === "object") {
      scan(o);
      out.name = out.name || cleanField(o.name, 120);
      out.email = out.email || cleanField(o.email, 160);
      out.phone = out.phone || cleanField(o.phone, 40);
    }
  }
  if (out.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(out.email)) out.email = null;
  if (out.phone && !/\d{6,}/.test(out.phone.replace(/[\s.-]/g, ""))) out.phone = null;
  return out;
}

/** Enregistre (ou complète) le client d'un paiement. Ne remplace jamais une valeur par du vide. */
async function saveCustomer(env, externalId, c) {
  if (!c || (!c.name && !c.email && !c.phone)) return;
  await env.DB.prepare(
    `INSERT INTO payment_customers (external_id, device_id, name, email, phone, at)
     SELECT external_id, device_id, ?, ?, ?, ? FROM payments WHERE external_id = ?
     ON CONFLICT(external_id) DO UPDATE SET
       name = COALESCE(excluded.name, payment_customers.name),
       email = COALESCE(excluded.email, payment_customers.email),
       phone = COALESCE(excluded.phone, payment_customers.phone)`
  ).bind(c.name, c.email, c.phone, Date.now(), externalId).run();
}

/**
 * Administration : relit chez SebPay les paiements réussis dont le client n'est pas encore
 * connu (paiements faits avant l'enregistrement des clients), 30 au plus par appel.
 */
async function adminSebpayCustomers(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  if (!sebpayReady(env)) return json({ error: "payments_not_configured" }, 503);
  const { results } = await env.DB.prepare(
    `SELECT p.external_id, p.kpay_ref FROM payments p
     LEFT JOIN payment_customers c ON c.external_id = p.external_id
     WHERE p.status = 'COMPLETED' AND p.external_id LIKE 'MTB-%'
       AND (c.external_id IS NULL OR c.name IS NULL OR c.email IS NULL OR c.phone IS NULL)
     ORDER BY p.created_at DESC LIMIT 30`
  ).all();
  let saved = 0;
  const fields = new Set();
  for (const p of results || []) {
    try {
      const data = await sebpayRead(env, p);
      if (!data) continue;
      Object.keys(data).forEach((k) => fields.add(k));
      const c = sebpayCustomer(data);
      if (c.name || c.email || c.phone) { await saveCustomer(env, p.external_id, c); saved++; }
    } catch (e) {
      console.error("SebPay client (rattrapage)", e);
    }
  }
  // Noms des champs renvoyés par SebPay (jamais leurs valeurs) : pour vérifier la lecture.
  return json({ checked: (results || []).length, saved, fields: [...fields].sort() });
}

// ---------------------------------------------------------------- téléchargements

// Le bouton « Télécharger l'APK » du site passe par /api/dl : une ligne est ajoutée dans la
// table downloads (date et pays seulement, jamais l'adresse IP), puis le navigateur est
// renvoyé vers l'APK de la dernière version, dans le stockage R2 du site (/jeux/app/...).
// La fiche app/version.json est écrite par .github/workflows/release.yml à chaque version.
// Sans fiche (stockage indisponible) : retour à l'accueil du site (le dépôt GitHub est privé,
// ses téléchargements ne sont pas publics). Si la base ne répond pas, le téléchargement se fait
// quand même.
const SITE_URL = "https://missatv.pages.dev/";
const APK_FALLBACK_URL = SITE_URL;

/** Fiche de la dernière version publiée (R2 app/version.json), ou null. */
/** Fiche de MISSA X TV si [missax] : R2 app/missax/version.json, APK dans app/missax/. */
async function versionInfo(env, missax = false) {
  if (!env.JEUX) return null;
  try {
    const obj = await env.JEUX.get(missax ? "app/missax/version.json" : "app/version.json");
    if (!obj) return null;
    const v = JSON.parse(await obj.text());
    if (!v || !/^[0-9]+(\.[0-9]+)*$/.test(String(v.version || "")) || !/^app\/(missax\/)?[A-Za-z0-9._-]+\.apk$/.test(String(v.file || ""))) return null;
    return v;
  } catch (e) {
    console.error("version.json", e);
    return null;
  }
}

async function download(request, env) {
  let dlAt = Date.now();
  try {
    const country = (request.cf && request.cf.country) || null;
    const now = Date.now();
    dlAt = now;
    await env.DB.prepare("INSERT INTO downloads (at, country) VALUES (?, ?)").bind(now, country).run();
    // MISSA X TV : le 1er téléchargement sur le site fixe le départ de ses statistiques.
    if (isMissax(request)) {
      await env.DB.batch([
        env.DB.prepare("INSERT INTO download_apps (at, app, country) VALUES (?, 'missax', ?)").bind(now, country),
        env.DB.prepare("INSERT OR IGNORE INTO settings (key, value) VALUES ('missax_stats_since', ?)").bind(String(now)),
      ]);
      statsCache.at = 0;
    }
    // Provenance (?src=facebook...) : lettres, chiffres, - et _ seulement, 24 caractères au plus.
    const src = (new URL(request.url).searchParams.get("src") || "").toLowerCase();
    if (/^[a-z0-9_-]{1,24}$/.test(src)) {
      await env.DB.prepare("INSERT INTO download_sources (at, source) VALUES (?, ?)").bind(now, src).run();
    }
  } catch (e) {
    console.error("download count", e);
  }
  // ?app=missax : MISSA X TV.
  const v = await versionInfo(env, isMissax(request));
  // 4.9.8 : ?v=legere (ou light) : version légère, celle des téléphones à processeur 64 bits
  // (arm64-v8a), produite à chaque publication avec la complète. Toutes les fonctions sont
  // les mêmes ; seule la partie propre aux autres processeurs est retirée (45 Mo au lieu de 72).
  // Sans version légère publiée, on sert la complète.
  const variant = String(new URL(request.url).searchParams.get("v") || "").toLowerCase();
  const wantsLight = variant === "legere" || variant === "light";
  const light = v && v.abis && v.abis["arm64-v8a"] && v.abis["arm64-v8a"].file;
  const lightOk = wantsLight && typeof light === "string" && /^app\/(missax\/)?[A-Za-z0-9._-]+\.apk$/.test(light);
  try {
    await env.DB.prepare("INSERT INTO download_variants (at, variant) VALUES (?, ?)")
      .bind(dlAt, lightOk ? "legere" : "complete").run();
  } catch (e) {
    console.error("download variant", e);
  }
  const location = v ? SITE_URL + "jeux/" + (lightOk ? light : v.file) : APK_FALLBACK_URL;
  return new Response(null, { status: 302, headers: { location, "cache-control": "no-store" } });
}

/**
 * Dernière version, pour la mise à jour intégrée de l'application (et la taille affichée sur
 * le site). Gardée 5 min en cache : une nouvelle version est vue au plus 5 min après.
 */
async function latestVersion(env, missax = false) {
  const v = await versionInfo(env, missax);
  if (!v) return json({ error: "no_version" }, 404);
  const body = {
    version: String(v.version),
    tag: String(v.tag || "v" + v.version),
    versionCode: Number(v.versionCode) || 0,
    url: SITE_URL + "jeux/" + v.file,
    bytes: Number(v.bytes) || 0,
    sha256: /^[a-f0-9]{64}$/.test(String(v.sha256 || "")) ? String(v.sha256) : null,
    notes: String(v.notes || ""),
    publishedAt: String(v.publishedAt || ""),
    // APK par processeur, pour la mise à jour intégrée (4.9.4 et plus) : l'appli installée
    // prend celui de son processeur, sinon l'APK complet ci-dessus. Le site, lui, propose
    // toujours l'APK complet (il s'installe sur tous les appareils).
    abis: abiFiles(v),
    // Rappel lancé depuis l'administration (0 si aucun) : l'appli réaffiche la fenêtre de
    // mise à jour même si l'utilisateur avait choisi « Plus tard ».
    ...(await updateReminderFields(env)),
  };
  return new Response(JSON.stringify(body), {
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "public, max-age=300" },
  });
}

async function updateReminderFields(env) {
  const r = await updateReminder(env);
  return { reminderAt: r ? r.at : 0, important: r ? r.important : false };
}

const KNOWN_ABIS = ["armeabi-v7a", "arm64-v8a", "x86", "x86_64"];

function abiFiles(v) {
  const out = {};
  const abis = v && typeof v.abis === "object" && v.abis ? v.abis : {};
  for (const abi of KNOWN_ABIS) {
    const a = abis[abi];
    if (!a || !/^app\/(missax\/)?[A-Za-z0-9._-]+\.apk$/.test(String(a.file || ""))) continue;
    const sha = String(a.sha256 || "");
    if (!/^[a-f0-9]{64}$/.test(sha)) continue;
    out[abi] = { url: SITE_URL + "jeux/" + a.file, bytes: Number(a.bytes) || 0, sha256: sha };
  }
  return out;
}

/** Chiffres affichés sur le site : téléchargements et appareils (gardés 5 min en cache). */
async function publicStats(env) {
  const d = await env.DB.prepare("SELECT COUNT(*) AS n FROM downloads").first();
  const i = await env.DB.prepare("SELECT COUNT(*) AS n FROM devices").first();
  return new Response(JSON.stringify({ downloads: d ? d.n : 0, installs: i ? i.n : 0 }), {
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "public, max-age=300" },
  });
}

// ---------------------------------------------------------------- messages des utilisateurs

// Formulaire « Aide et contact » de l'appli (et de la page Contact du site) : problème,
// paiement, suggestion... Lu par le responsable dans la page /admin/.
const TICKET_CATEGORIES = ["probleme", "paiement", "contenu", "suggestion", "autre"];

async function support(request, env) {
  const body = await readJson(request);
  const message = String(body.message || "").trim().slice(0, 2000);
  if (message.length < 5) return json({ error: "message_too_short" }, 400);
  const category = TICKET_CATEGORIES.includes(body.category) ? body.category : "autre";
  const contact = String(body.contact || "").trim().slice(0, 80) || null;
  let code = body.code ? normCode(body.code) : null;
  // 4.9.8 (audit) : un code inventé contournait la limite de 5 messages par appareil (il
  // suffisait d'en changer à chaque envoi). Seuls les codes d'appareils connus comptent comme
  // tels ; les autres rejoignent la limite commune des messages sans code.
  if (code) {
    const known = await env.DB.prepare("SELECT 1 AS k FROM devices WHERE code = ?").bind(code).first();
    if (!known) code = null;
  }
  const source = body.source === "site" ? "site" : "app";
  const now = Date.now();
  // Anti-abus : 5 messages par appareil et par jour ; 30 par heure sans code (site).
  const recent = code
    ? await env.DB.prepare("SELECT COUNT(*) AS n FROM tickets WHERE code = ? AND at > ?").bind(code, now - DAY).first()
    : await env.DB.prepare("SELECT COUNT(*) AS n FROM tickets WHERE code IS NULL AND at > ?").bind(now - 60 * 60 * 1000).first();
  if (recent && recent.n >= (code ? 5 : 30)) return json({ error: "too_many" }, 429);
  const res = await env.DB.prepare(
    "INSERT INTO tickets (at, code, category, message, contact, app_version, model, source, status) " +
    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'open')"
  ).bind(now, code, category, message, contact,
    String(body.appVersion || "").slice(0, 30) || null,
    String(body.model || "").slice(0, 80) || null, source).run();
  return json({ ok: true, id: res && res.meta ? res.meta.last_row_id : null });
}

async function adminTickets(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const status = new URL(request.url).searchParams.get("status") === "all" ? null : "open";
  const { results } = await (status
    ? env.DB.prepare("SELECT * FROM tickets WHERE status = 'open' ORDER BY at DESC LIMIT 200")
    : env.DB.prepare("SELECT * FROM tickets ORDER BY at DESC LIMIT 200")).all();
  const open = await env.DB.prepare("SELECT COUNT(*) AS n FROM tickets WHERE status = 'open'").first();
  return json({ open: open ? open.n : 0, tickets: results || [] });
}

async function adminTicketUpdate(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const body = await readJson(request);
  const id = Number(body.id);
  const status = body.status === "open" ? "open" : "done";
  if (!Number.isInteger(id) || id <= 0) return json({ error: "bad_request" }, 400);
  await env.DB.prepare("UPDATE tickets SET status = ? WHERE id = ?").bind(status, id).run();
  return json({ ok: true });
}

// ---------------------------------------------------------------- plantages

// L'application envoie, au démarrage qui suit, la trace d'un plantage (ou la raison d'un arrêt
// forcé par Android : manque de mémoire, blocage). Aucun identifiant d'appareil n'est envoyé.
const CRASH_KINDS = ["java", "memoire", "natif", "bloquee", "arriere_plan", "images", "autre"];
const CRASH_KEEP = 1000;

/**
 * Un arrêt « mémoire » (raison 3, manque de mémoire) d'une appli qui était en arrière-plan
 * (importance 400 ou plus : rangée en cache par Android) n'est pas un plantage vu par
 * l'utilisateur : Android libère la place pour une autre appli, c'est son fonctionnement
 * normal. À l'arrivée, ces arrêts ne sont plus enregistrés (l'appli ne les envoie plus,
 * les anciennes versions si) ; à la lecture, les anciens rapports déjà en base sont rangés
 * à part (« arriere_plan ») et ne comptent pas dans l'alerte.
 */
function crashKind(kind, trace) {
  if (kind !== "memoire") return kind;
  const t = String(trace || "");
  const m = /Importance : (\d+)/.exec(t);
  return /\(raison 3\)/.test(t) && m && Number(m[1]) >= 400 ? "arriere_plan" : kind;
}

async function crashReport(request, env) {
  const body = await readJson(request);
  const clip = (v, n) => String(v == null ? "" : v).slice(0, n);
  const trace = clip(body.trace, 12000).trim();
  if (!trace) return json({ error: "bad_request" }, 400);
  const kind = crashKind(CRASH_KINDS.includes(body.kind) ? body.kind : "autre", trace);
  // Fermeture en arrière-plan (anciennes versions de l'appli, qui l'envoient encore) : pas
  // un plantage, rien n'est écrit dans la base. Réponse « ok » pour que l'appli ne réessaie pas.
  if (kind === "arriere_plan") return json({ ok: true, ignored: true });
  const now = Date.now();
  // Garde-fou : au plus 300 rapports par heure pour tout le serveur.
  const recent = await env.DB.prepare("SELECT COUNT(*) AS n FROM crashes WHERE at > ?").bind(now - 3600000).first();
  if (recent && recent.n >= 300) return json({ ok: false, reason: "busy" });
  await env.DB.prepare(
    "INSERT INTO crashes (at, version, android, model, kind, screen, trace) VALUES (?, ?, ?, ?, ?, ?, ?)"
  ).bind(now, clip(body.version, 20), clip(body.android, 20), clip(body.model, 80), kind, clip(body.screen, 80) || null, trace).run();
  if (isMissax(request, body)) {
    const row = await env.DB.prepare("SELECT MAX(id) AS id FROM crashes WHERE at = ?").bind(now).first();
    if (row && row.id) await env.DB.prepare("INSERT OR IGNORE INTO crash_apps (crash_id, app) VALUES (?, 'missax')").bind(row.id).run();
  }
  await env.DB.prepare(
    "DELETE FROM crashes WHERE id <= (SELECT id FROM crashes ORDER BY id DESC LIMIT 1 OFFSET ?)"
  ).bind(CRASH_KEEP).run();
  return json({ ok: true });
}

/** Derniers plantages, et leur nombre par jour et par type sur 14 jours. */
async function adminCrashes(request, env) {
  const sc = await statsScope(env, Date.now());
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const since = Date.now() - 14 * DAY;
  const { results } = await env.DB.prepare(
    `SELECT id, at, version, android, model, kind, screen, trace FROM ${sc.crashes} crashes ORDER BY at DESC LIMIT 100`
  ).all();
  // 4.9.8 : plantages regroupés par cause probable (« 12 fois, 3 modèles, depuis 4.9.7 »),
  // et comparaison des 7 derniers jours aux 7 précédents (alerte quand ça augmente).
  const recent = await env.DB.prepare(
    `SELECT at, version, model, kind, screen, trace FROM ${sc.crashes} crashes WHERE at > ? ORDER BY at DESC LIMIT 1000`
  ).bind(since).all();
  const crashes = (results || []).map((c) => ({ ...c, kind: crashKind(c.kind, c.trace) }));
  const rows = (recent.results || []).map((c) => ({ ...c, kind: crashKind(c.kind, c.trace) }));
  const kindCount = new Map();
  for (const c of rows) kindCount.set(c.kind, (kindCount.get(c.kind) || 0) + 1);
  const byKind = [...kindCount].map(([kind, n]) => ({ kind, n })).sort((a, b) => b.n - a.n);
  const groups = new Map();
  for (const c of rows) {
    const sig = crashSignature(c);
    let g = groups.get(sig);
    if (!g) {
      g = { signature: sig, kind: c.kind, count: 0, models: new Set(), versions: new Set(), screens: new Set(), first: c.at, last: c.at };
      groups.set(sig, g);
    }
    g.count++;
    if (c.model) g.models.add(c.model);
    if (c.version) g.versions.add(c.version);
    if (c.screen) g.screens.add(c.screen);
    g.first = Math.min(g.first, c.at);
    g.last = Math.max(g.last, c.at);
  }
  const grouped = [...groups.values()].sort((a, b) => b.count - a.count).slice(0, 30).map((g) => ({
    signature: g.signature, kind: g.kind, count: g.count, models: g.models.size,
    modelList: [...g.models].slice(0, 5), versions: [...g.versions].sort(), screens: [...g.screens].slice(0, 5),
    first: g.first, last: g.last,
  }));
  const now = Date.now();
  // Les fermetures en arrière-plan ne comptent pas dans l'alerte.
  const real = rows.filter((c) => c.kind !== "arriere_plan");
  const last7 = real.filter((c) => c.at > now - 7 * DAY).length;
  const prev7 = real.filter((c) => c.at <= now - 7 * DAY && c.at > now - 14 * DAY).length;
  return json({ crashes, byKind, groups: grouped, last7, prev7, rising: last7 >= 5 && last7 > prev7 * 1.5 });
}

/**
 * Cause probable d'un plantage, pour les regrouper : l'exception et la première ligne du code
 * de l'appli pour une erreur Java ; la ligne du fil principal pour un blocage ; le type et
 * l'écran pour un arrêt par Android (mémoire), qui n'a pas de pile.
 */
function crashSignature(c) {
  const trace = String(c.trace || "");
  const lines = trace.split("\n").map((l) => l.trim());
  const own = lines.find((l) => /^at (com\.lagradost|com\.missatv)/.test(l));
  if (c.kind === "java") {
    const ex = lines.find((l) => /(Exception|Error)(:|$)/.test(l) && !l.startsWith("at ")) || "";
    return ("java · " + ex.split(":")[0] + (own ? " · " + own.replace(/^at /, "").replace(/\(.*$/, "") : "")).slice(0, 160);
  }
  if (c.kind === "bloquee") {
    const i = lines.findIndex((l) => l.startsWith('"main"'));
    const frame = i >= 0 ? lines.slice(i + 1).find((l) => l.startsWith("at ")) : own;
    return ("bloquee · " + (frame ? frame.replace(/^at /, "").replace(/\(.*$/, "") : "inconnu")).slice(0, 160);
  }
  return (c.kind + " · " + (c.screen || "écran inconnu")).slice(0, 160);
}

// ---------------------------------------------------------------- annonces

// Message affiché à tous les utilisateurs à l'ouverture de l'application (maintenance,
// nouveautés, promotion), écrit par le responsable dans la page /admin/. Une seule annonce
// est en ligne à la fois ; chaque appareil ne la voit qu'une fois.

/** Annonce en cours (ou null). Gardée 5 min en cache par le réseau de Cloudflare. */
async function announcement(env) {
  const now = Date.now();
  const row = await env.DB.prepare(
    "SELECT id, title, message, link FROM announcements WHERE active = 1 AND (ends_at IS NULL OR ends_at > ?) " +
    "ORDER BY id DESC LIMIT 1"
  ).bind(now).first();
  return new Response(JSON.stringify({ announcement: row || null }), {
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "public, max-age=300" },
  });
}

async function adminAnnouncements(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const { results } = await env.DB.prepare("SELECT * FROM announcements ORDER BY id DESC LIMIT 20").all();
  return json({ announcements: results || [], now: Date.now() });
}

/** Publier une annonce (remplace celle en cours) ou arrêter celle en cours. */
async function adminAnnouncementSave(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const body = await readJson(request);
  if (body.action === "stop") {
    await env.DB.prepare("UPDATE announcements SET active = 0 WHERE active = 1").run();
    return json({ ok: true });
  }
  const title = String(body.title || "").trim().slice(0, 80);
  const message = String(body.message || "").trim().slice(0, 1000);
  if (!title || message.length < 3) return json({ error: "bad_request" }, 400);
  let link = String(body.link || "").trim().slice(0, 300) || null;
  if (link && !/^https:\/\/[^\s]+$/.test(link)) return json({ error: "bad_link" }, 400);
  const days = Number(body.days);
  const now = Date.now();
  const endsAt = Number.isFinite(days) && days > 0 && days <= 365 ? now + days * DAY : null;
  await env.DB.prepare("UPDATE announcements SET active = 0 WHERE active = 1").run();
  const res = await env.DB.prepare(
    "INSERT INTO announcements (at, title, message, link, ends_at, active) VALUES (?, ?, ?, ?, ?, 1)"
  ).bind(now, title, message, link, endsAt).run();
  return json({ ok: true, id: res && res.meta ? res.meta.last_row_id : null });
}

// ---------------------------------------------------------------- appareils de l'abonnement

// « Mes appareils » dans l'application : l'abonné voit les appareils de son abonnement
// (2 au plus) et peut en retirer un (ancien téléphone, TV changée) sans écrire au support.
// Seul un appareil de l'abonnement peut le faire (son identifiant n'est connu que de lui).
// Pour éviter de « prêter » l'abonnement en boucle : 3 retraits au plus par 30 jours.
const MAX_DETACHES = 3;
const DETACH_WINDOW_MS = 30 * DAY;

async function subscriptionOf(env, deviceId) {
  if (!/^[a-f0-9]{64}$/.test(deviceId)) return null;
  const me = await env.DB.prepare("SELECT * FROM devices WHERE id = ?").bind(deviceId).first();
  if (!me || !me.subscription_id) return { me, sub: null };
  const sub = await env.DB.prepare("SELECT * FROM subscriptions WHERE id = ?").bind(me.subscription_id).first();
  return { me, sub };
}

async function detachesLeft(env, subId, now) {
  const used = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM device_detaches WHERE subscription_id = ? AND at > ?"
  ).bind(subId, now - DETACH_WINDOW_MS).first();
  return Math.max(0, MAX_DETACHES - (used ? used.n : 0));
}

async function myDevices(request, env) {
  const body = await readJson(request);
  if (/^[a-f0-9]{64}$/.test(String(body.deviceId || ""))) {
    const refused = await checkDeviceProof(env, body, String(body.deviceId), json);
    if (refused) return refused;
  }
  const found = await subscriptionOf(env, String(body.deviceId || ""));
  if (!found) return json({ error: "bad_device" }, 400);
  if (!found.me) return json({ error: "unknown_device" }, 404);
  const now = Date.now();
  if (!found.sub) return json({ subscribed: false, devices: [], maxDevices: MAX_DEVICES });
  const { results } = await env.DB.prepare(
    "SELECT id, code, model, last_seen FROM devices WHERE subscription_id = ? ORDER BY last_seen DESC"
  ).bind(found.sub.id).all();
  return json({
    subscribed: true,
    expiresAt: found.sub.expires_at,
    maxDevices: MAX_DEVICES,
    detachesLeft: await detachesLeft(env, found.sub.id, now),
    devices: (results || []).map((d) => ({
      code: d.code,
      model: d.model || null,
      lastSeen: d.last_seen,
      current: d.id === found.me.id,
      // Sans nouvelles depuis 30 jours : ne compte déjà plus dans la limite.
      inactive: d.last_seen < now - DEVICE_STALE_MS,
    })),
  });
}

async function detachDevice(request, env) {
  const body = await readJson(request);
  if (/^[a-f0-9]{64}$/.test(String(body.deviceId || ""))) {
    const refused = await checkDeviceProof(env, body, String(body.deviceId), json);
    if (refused) return refused;
  }
  const found = await subscriptionOf(env, String(body.deviceId || ""));
  if (!found) return json({ error: "bad_device" }, 400);
  if (!found.me || !found.sub) return json({ error: "no_subscription" }, 409);
  const code = normCode(body.code);
  if (!code) return json({ error: "bad_request" }, 400);
  if (code === found.me.code) return json({ error: "self" }, 400);
  const target = await env.DB.prepare("SELECT id, code, subscription_id FROM devices WHERE code = ?").bind(code).first();
  if (!target || target.subscription_id !== found.sub.id) return json({ error: "unknown_code" }, 404);
  const now = Date.now();
  const left = await detachesLeft(env, found.sub.id, now);
  if (left <= 0) return json({ error: "too_many_detaches", detachesLeft: 0 }, 429);
  await env.DB.prepare("UPDATE devices SET subscription_id = NULL WHERE id = ?").bind(target.id).run();
  await env.DB.prepare(
    "INSERT INTO device_detaches (subscription_id, device_code, by_code, at) VALUES (?, ?, ?, ?)"
  ).bind(found.sub.id, target.code, found.me.code, now).run();
  return json({ ok: true, detachesLeft: left - 1 });
}

// ---------------------------------------------------------------- support

function isAdmin(request, env) {
  const auth = request.headers.get("authorization") || "";
  return !!env.ADMIN_TOKEN && timingSafeEqual(auth, `Bearer ${env.ADMIN_TOKEN}`);
}

/** Tableau de bord du responsable (page /admin/). */
/**
 * Portée des statistiques de MISSA X Admin : MISSA X TV seulement, à partir de son premier
 * téléchargement sur le site (settings.missax_stats_since, posé par /api/dl?app=missax).
 * Avant ce premier téléchargement, les statistiques sont vides (started: false).
 * Les appareils de l'ancienne appli ne sont pas suspendus : ils restent servis et visibles dans
 * la liste des appareils (filtre « Ancienne appli »), mais ne comptent plus dans les chiffres.
 * Les nombres sont insérés dans le SQL (entiers calculés ici).
 */
const NEVER = 9e15;
let statsCache = { at: 0, since: 0 };
async function statsScope(env, now) {
  // Relu toutes les 60 s : le basculement de version (lib/minversion.js) peut avancer la date.
  let since = statsCache.since;
  if (now - statsCache.at > 60 * 1000) {
    try {
      const row = await env.DB.prepare("SELECT value FROM settings WHERE key = 'missax_stats_since'").first();
      since = row ? Math.max(0, Math.floor(Number(row.value) || 0)) : 0;
    } catch (e) {
      console.error("missax_stats_since", e);
    }
    statsCache = { at: now, since };
  }
  const from = since || NEVER;
  return {
    since,
    started: since > 0,
    devices: `(SELECT * FROM devices WHERE first_seen >= ${from} AND id IN (SELECT id FROM device_apps))`,
    // Téléchargements de MISSA X TV : leur propre table (pas de confusion à la milliseconde près).
    downloads: `(SELECT at, country FROM download_apps WHERE at >= ${from} AND app = 'missax')`,
    variants: `(SELECT * FROM download_variants WHERE at >= ${from} AND at IN (SELECT at FROM download_apps))`,
    sources: `(SELECT * FROM download_sources WHERE at >= ${from} AND at IN (SELECT at FROM download_apps))`,
    // Plantages : toujours visibles (même avant le départ des statistiques), pour corriger vite.
    crashes: `(SELECT * FROM crashes WHERE id IN (SELECT crash_id FROM crash_apps))`,
    payments: `(SELECT * FROM payments WHERE created_at >= ${from} AND device_id IN (SELECT id FROM device_apps))`,
    pings: `(SELECT * FROM device_pings WHERE id IN (SELECT id FROM devices WHERE first_seen >= ${from} AND id IN (SELECT id FROM device_apps)))`,
  };
}

/** Liste des appareils : ?app=missax (défaut), old (ancienne appli) ou all. Sans date de départ. */
function deviceListScope(url) {
  const app = url.searchParams.get("app");
  if (app === "all") return "devices";
  if (app === "old") return "(SELECT * FROM devices WHERE id NOT IN (SELECT id FROM device_apps))";
  return "(SELECT * FROM devices WHERE id IN (SELECT id FROM device_apps))";
}

/** Appareil vu par MISSA X TV (une fois suffit). */
async function markMissax(env, deviceId, now) {
  try {
    await env.DB.prepare("INSERT OR IGNORE INTO device_apps (id, app, at) VALUES (?, 'missax', ?)").bind(deviceId, now).run();
  } catch (e) {
    console.error("device_apps", e);
  }
}

async function adminStats(request, env) {
  const sc = await statsScope(env, Date.now());
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const now = Date.now();
  const trialEnd = trialMs(env);
  const one = async (sql, ...args) => {
    const row = await env.DB.prepare(sql).bind(...args).first();
    return row ? row.n || 0 : 0;
  };
  return json({
    statsSince: sc.since,
    statsStarted: sc.started,
    downloads: await one(`SELECT COUNT(*) AS n FROM ${sc.downloads} downloads`),
    downloads7d: await one(`SELECT COUNT(*) AS n FROM ${sc.downloads} downloads WHERE at > ?`, now - 7 * DAY),
    downloadsToday: await one(`SELECT COUNT(*) AS n FROM ${sc.downloads} downloads WHERE at > ?`, now - DAY),
    // 4.9.8 : parcours sur 30 jours, du téléchargement au paiement.
    funnel30d: {
      downloads: await one(`SELECT COUNT(*) AS n FROM ${sc.downloads} downloads WHERE at > ?`, now - 30 * DAY),
      installs: await one(`SELECT COUNT(*) AS n FROM ${sc.devices} devices WHERE first_seen > ?`, now - 30 * DAY),
      usedAfterDay1: await one(
        `SELECT COUNT(*) AS n FROM ${sc.devices} d LEFT JOIN device_pings p ON p.id = d.id WHERE d.first_seen > ? ` +
        "AND MAX(d.last_seen, COALESCE(p.last_ping, 0)) > d.first_seen + ?", now - 30 * DAY, DAY),
      paid: await one(
        `SELECT COUNT(DISTINCT device_id) AS n FROM ${sc.payments} payments WHERE status = 'COMPLETED' AND is_test = 0 AND completed_at > ?`,
        now - 30 * DAY),
    },
    // 4.9.8 : téléchargements de la version légère sur 7 jours (le reste : version complète).
    downloadsLight7d: await one(`SELECT COUNT(*) AS n FROM ${sc.variants} download_variants WHERE variant = 'legere' AND at > ?`, now - 7 * DAY),
    devices: await one(`SELECT COUNT(*) AS n FROM ${sc.devices} devices`),
    newDevices7d: await one(`SELECT COUNT(*) AS n FROM ${sc.devices} devices WHERE first_seen > ?`, now - 7 * DAY),
    activeToday: await one(`SELECT COUNT(*) AS n FROM ${sc.devices} devices WHERE last_seen > ?`, now - DAY),
    active7d: await one(`SELECT COUNT(*) AS n FROM ${sc.devices} devices WHERE last_seen > ?`, now - 7 * DAY),
    inTrial: await one(
      `SELECT COUNT(*) AS n FROM ${sc.devices} d WHERE d.first_seen + ? > ? AND NOT EXISTS ` +
      "(SELECT 1 FROM subscriptions s WHERE s.id = d.subscription_id)", trialEnd, now),
    subscribed: await one(
      `SELECT COUNT(*) AS n FROM ${sc.devices} d JOIN subscriptions s ON s.id = d.subscription_id WHERE s.expires_at > ?`, now),
    // Essai de 24 h terminé, jamais abonné (bloqués sur l'écran d'abonnement).
    trialOver: await one(
      `SELECT COUNT(*) AS n FROM ${sc.devices} d WHERE d.first_seen + ? <= ? AND NOT EXISTS ` +
      "(SELECT 1 FROM subscriptions s WHERE s.id = d.subscription_id)", trialEnd, now),
    // Encore installée ou non : dernier signe de vie = ouverture de l'appli (last_seen) ou
    // signe de vie quotidien en arrière-plan (device_pings, 4.9.2 et plus).
    ...(await lifeSigns(env, now)),
    contentAccess7d: await contentAccess(env, now),
    versions: await appVersions(env, now, 10, sc),
    // Abonnement (payé ou offert) arrivé à échéance, pas renouvelé.
    subExpired: await one(
      `SELECT COUNT(*) AS n FROM ${sc.devices} d JOIN subscriptions s ON s.id = d.subscription_id WHERE s.expires_at <= ?`, now),
    payments: await one(`SELECT COUNT(*) AS n FROM ${sc.payments} payments WHERE status = 'COMPLETED' AND is_test = 0`),
    revenue: await one(`SELECT COALESCE(SUM(amount), 0) AS n FROM ${sc.payments} payments WHERE status = 'COMPLETED' AND is_test = 0`),
    sources30d: await downloadSources(env, now - 30 * DAY, sc),
    serverTime: now,
  });
}

/**
 * Appareils répartis selon leur dernier signe de vie :
 * - installed : moins de 3 jours ; silent : 3 à 7 jours (éteint, hors ligne ou désinstallé) ;
 * - gone : plus de 7 jours (très probablement désinstallée) ; tracked : appareils qui envoient
 *   le signe de vie quotidien (4.9.2 et plus), pour qui ce classement est fiable.
 */
async function lifeSigns(env, now) {
  const sc = await statsScope(env, Date.now());
  const last = "MAX(d.last_seen, COALESCE(p.last_ping, 0))";
  const row = await env.DB.prepare(
    `SELECT SUM(CASE WHEN ${last} > ? THEN 1 ELSE 0 END) AS installed,
            SUM(CASE WHEN ${last} <= ? AND ${last} > ? THEN 1 ELSE 0 END) AS silent,
            SUM(CASE WHEN ${last} <= ? THEN 1 ELSE 0 END) AS gone,
            SUM(CASE WHEN p.id IS NOT NULL THEN 1 ELSE 0 END) AS tracked
     FROM ${sc.devices} d LEFT JOIN device_pings p ON p.id = d.id`
  ).bind(now - 3 * DAY, now - 3 * DAY, now - 7 * DAY, now - 7 * DAY).first();
  return {
    stillInstalled: (row && row.installed) || 0,
    silent: (row && row.silent) || 0,
    probablyUninstalled: (row && row.gone) || 0,
    trackedDaily: (row && row.tracked) || 0,
  };
}

/** Demandes de contenus protégés sur 7 jours, avec / sans jeton valide, et mode actuel. */
async function contentAccess(env, now) {
  try {
    const since = new Date(now - 7 * DAY).toISOString().slice(0, 10);
    const rows = (await env.DB.prepare(
      "SELECT ok, SUM(n) AS n FROM content_access WHERE day >= ? GROUP BY ok"
    ).bind(since).all()).results || [];
    const withToken = rows.filter((r) => r.ok === 1).reduce((a, r) => a + r.n, 0);
    const without = rows.filter((r) => r.ok === 0).reduce((a, r) => a + r.n, 0);
    const mode = await contentGatingMode(env);
    return { withToken, without, mode };
  } catch (e) {
    return { withToken: 0, without: 0, mode: "log" };
  }
}

/** Versions de l'appli des appareils vus ces 7 derniers jours (signe de vie, 4.9.2 et plus). */
async function appVersions(env, now, limit = 10, scope) {
  try {
    const sc = scope || (await statsScope(env, now));
    const rows = (await env.DB.prepare(
      `SELECT COALESCE(version, '?') AS version, COUNT(*) AS n FROM ${sc.pings} device_pings WHERE last_ping > ? ` +
      "GROUP BY version ORDER BY n DESC LIMIT ?"
    ).bind(now - 7 * DAY, limit).all()).results || [];
    return rows.map((r) => ({ version: String(r.version), n: r.n }));
  } catch (e) {
    return [];
  }
}

/** Téléchargements par provenance depuis [since] (« direct » = sans ?src). */
async function downloadSources(env, since, scope) {
  try {
    const sc = scope || (await statsScope(env, Date.now()));
    const total = await env.DB.prepare(`SELECT COUNT(*) AS n FROM ${sc.downloads} downloads WHERE at > ?`).bind(since).first();
    const rows = await env.DB.prepare(
      `SELECT source, COUNT(*) AS n FROM ${sc.sources} download_sources WHERE at > ? GROUP BY source ORDER BY n DESC LIMIT 20`
    ).bind(since).all();
    const list = (rows.results || []).map((r) => ({ source: String(r.source), n: r.n }));
    const tagged = list.reduce((a, r) => a + r.n, 0);
    const direct = Math.max(0, (total ? total.n : 0) - tagged);
    if (direct > 0) list.push({ source: "direct", n: direct });
    return list;
  } catch (e) {
    console.error("download sources", e);
    return [];
  }
}

/**
 * Statistiques détaillées pour /admin/ : par heure (48 h), par jour (30 j), heure de la journée,
 * pays, provenance, modèles d'appareils et derniers téléchargements. Heures à l'heure du
 * Cameroun (UTC+1, sans heure d'été).
 */
async function adminDetails(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const now = Date.now();
  const sc = await statsScope(env, now);
  const TZ = 3600; // secondes : UTC+1
  const all = async (sql, ...args) => ((await env.DB.prepare(sql).bind(...args).all()).results || []);
  const since48h = now - 2 * DAY;
  const since30 = now - 30 * DAY;
  const hourKey = (col) => `strftime('%Y-%m-%d %H:00', ${col} / 1000 + ${TZ}, 'unixepoch')`;
  const dayKey = (col) => `strftime('%Y-%m-%d', ${col} / 1000 + ${TZ}, 'unixepoch')`;

  const [dlHours, devHours, dlDays, devDays, payDays, hourOfDay, countries, sources, models, recent] =
    await Promise.all([
      all(`SELECT ${hourKey("at")} AS k, COUNT(*) AS n FROM ${sc.downloads} downloads WHERE at > ? GROUP BY k`, since48h),
      all(`SELECT ${hourKey("first_seen")} AS k, COUNT(*) AS n FROM ${sc.devices} devices WHERE first_seen > ? GROUP BY k`, since48h),
      all(`SELECT ${dayKey("at")} AS k, COUNT(*) AS n FROM ${sc.downloads} downloads WHERE at > ? GROUP BY k`, since30),
      all(`SELECT ${dayKey("first_seen")} AS k, COUNT(*) AS n FROM ${sc.devices} devices WHERE first_seen > ? GROUP BY k`, since30),
      all(`SELECT ${dayKey("completed_at")} AS k, COUNT(*) AS n, COALESCE(SUM(amount), 0) AS fcfa FROM ${sc.payments} payments
           WHERE status = 'COMPLETED' AND is_test = 0 AND completed_at > ? GROUP BY k`, since30),
      all(`SELECT CAST(strftime('%H', at / 1000 + ${TZ}, 'unixepoch') AS INTEGER) AS h, COUNT(*) AS n
           FROM ${sc.downloads} downloads WHERE at > ? GROUP BY h`, since30),
      all(`SELECT COALESCE(country, '?') AS country, COUNT(*) AS n FROM ${sc.downloads} downloads WHERE at > ?
           GROUP BY country ORDER BY n DESC LIMIT 25`, since30),
      downloadSources(env, since30, sc),
      all(`SELECT COALESCE(NULLIF(model, ''), '?') AS model, COUNT(*) AS n FROM ${sc.devices} devices WHERE first_seen > ?
           GROUP BY model ORDER BY n DESC LIMIT 15`, since30),
      all(`SELECT d.at AS at, d.country AS country, s.source AS source FROM ${sc.downloads} d
           LEFT JOIN download_sources s ON s.at = d.at ORDER BY d.at DESC LIMIT 30`),
    ]);

  // Séries complètes (les heures et jours sans activité valent 0).
  const map = (rows, field = "n") => Object.fromEntries(rows.map((r) => [r.k, r[field]]));
  const label = (ms, withHour) => {
    const iso = new Date(ms + TZ * 1000).toISOString();
    return withHour ? iso.slice(0, 10) + " " + iso.slice(11, 13) + ":00" : iso.slice(0, 10);
  };
  const dlH = map(dlHours), devH = map(devHours);
  const hours = [];
  for (let i = 47; i >= 0; i--) {
    const k = label(now - i * 3600 * 1000, true);
    hours.push({ hour: k, downloads: dlH[k] || 0, installs: devH[k] || 0 });
  }
  const dlD = map(dlDays), devD = map(devDays), payN = map(payDays), payF = map(payDays, "fcfa");
  const daysOut = [];
  for (let i = 29; i >= 0; i--) {
    const k = label(now - i * DAY, false);
    daysOut.push({ day: k, downloads: dlD[k] || 0, installs: devD[k] || 0, payments: payN[k] || 0, fcfa: payF[k] || 0 });
  }
  const hod = Array.from({ length: 24 }, (_, h) => ({ hour: h, downloads: 0 }));
  hourOfDay.forEach((r) => { if (r.h >= 0 && r.h < 24) hod[r.h].downloads = r.n; });

  return json({
    timezone: "UTC+1 (Cameroun)",
    hours,
    days: daysOut,
    hourOfDay: hod,
    countries,
    sources,
    models,
    recent: recent.map((r) => ({ at: r.at, country: r.country || null, source: r.source || "direct" })),
    serverTime: now,
  });
}

/** Liste des appareils au format CSV (s'ouvre dans Excel). */
async function adminDevicesCsv(request, env) {
  if (!isAdmin(request, env)) return json({ error: "forbidden" }, 403);
  const now = Date.now();
  const { results } = await env.DB.prepare(
    "SELECT d.code, d.model, d.first_seen, d.last_seen, s.expires_at, s.owner_code, " +
    "(SELECT json_object('name', c.name, 'email', c.email, 'phone', c.phone, 'at', c.at) FROM payment_customers c " +
    "WHERE c.device_id = d.id OR c.device_id = (SELECT o.id FROM devices o WHERE o.code = s.owner_code) " +
    "ORDER BY c.at DESC LIMIT 1) AS customer " +
    "FROM devices d LEFT JOIN subscriptions s ON s.id = d.subscription_id ORDER BY d.first_seen DESC"
  ).all();
  const date = (ms) => (ms ? new Date(ms).toISOString().replace("T", " ").slice(0, 16) : "");
  const cell = (v) => {
    let t = String(v == null ? "" : v);
    // Texte saisi par un client (nom...) : jamais interprété comme une formule par Excel.
    if (/^[=@\t\r]|^[+-](?!\d)/.test(t)) t = "'" + t;
    return /[";\n\r]/.test(t) ? '"' + t.replace(/"/g, '""') + '"' : t;
  };
  const lines = [["N°", "Code appareil", "Modèle", "Première ouverture (UTC)", "Dernière ouverture (UTC)",
    "État", "Abonné jusqu'au (UTC)", "Abonnement de", "Client", "E-mail", "Téléphone"].join(";")];
  const trial = trialMs(env);
  (results || []).forEach((r, i) => {
    let state;
    if (r.expires_at && r.expires_at > now) state = "abonné";
    else if (r.expires_at && r.expires_at + GRACE_MS > now) state = "délai de grâce";
    else if (!r.expires_at && r.first_seen + trial > now) state = "essai";
    else state = "bloqué";
    lines.push([(results.length - i), r.code, r.model, date(r.first_seen), date(r.last_seen), state,
      date(r.expires_at), r.owner_code && r.owner_code !== r.code ? r.owner_code : "",
      ...(() => { const c = parseCustomer(r.customer) || {}; return [c.name || "", c.email || "", c.phone || ""]; })()]
      .map(cell).join(";"));
  });
  // BOM UTF-8 + « ; » : Excel en français ouvre le fichier directement avec les accents.
  return new Response("\ufeff" + lines.join("\r\n") + "\r\n", {
    headers: {
      "content-type": "text/csv; charset=utf-8",
      "content-disposition": `attachment; filename="missatv-appareils-${new Date(now).toISOString().slice(0, 10)}.csv"`,
      "cache-control": "no-store",
    },
  });
}

async function adminGrant(request, env) {
  if (!isAdmin(request, env)) {
    return json({ error: "forbidden" }, 403);
  }
  const body = await readJson(request);
  const code = normCode(body.code);
  const days = Number(body.days);
  if (!code || !(days > 0 && days <= 3660)) return json({ error: "bad_request" }, 400);
  const device = await env.DB.prepare("SELECT * FROM devices WHERE code = ?").bind(code).first();
  if (!device) return json({ error: "unknown_code" }, 404);
  // Code de l'ancienne appli arrêtée : passer par le report d'abonnement (/admin/carry-over).
  if (await isLegacyDevice(env, device)) return json({ error: "legacy_device" }, 409);
  const now = Date.now();
  await extend(env, device.id, days * DAY, now);
  return json(await deviceState(env, device.id, now, request));
}

// ---------------------------------------------------------------- outils

function kpayHeaders(env) {
  return {
    "X-API-Key": env.KPAY_API_KEY,
    "X-Secret-Key": env.KPAY_SECRET_KEY,
    "Content-Type": "application/json",
  };
}

function newCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(6));
  let s = "";
  for (const b of bytes) s += CODE_ALPHABET[b % CODE_ALPHABET.length];
  return "MISSA-" + s;
}

function normCode(v) {
  const s = String(v || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  const core = s.startsWith("MISSA") ? s.slice(5) : s;
  if (!/^[2-9A-HJ-NP-Z]{6}$/.test(core)) return null;
  return "MISSA-" + core;
}

function randomHex(n) {
  return [...crypto.getRandomValues(new Uint8Array(n))].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function hmacHex(secret, data) {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(data));
  return [...new Uint8Array(sig)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function timingSafeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

async function readJson(request) {
  try { return await request.json(); } catch { return {}; }
}

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

function cors(res) {
  res.headers.set("access-control-allow-origin", "*");
  res.headers.set("access-control-allow-headers", "content-type");
  res.headers.set("access-control-allow-methods", "GET, POST, OPTIONS");
  return res;
}
