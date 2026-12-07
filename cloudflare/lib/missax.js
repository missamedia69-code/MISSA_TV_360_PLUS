// MISSA X TV : routes ajoutées au serveur (cahier des charges, sections 20, 22 et 23).
//
// Rien ici ne change le comportement de MISSA TV 360 PLUS : toutes ces routes sont nouvelles,
// ou ne réagissent qu'au paramètre app=missax envoyé par MISSA X TV.
//
//   GET  /api/promos?app=missax&lang=fr&state=trial    bannières publicitaires actives
//   POST /api/promo-event        {id, kind: view|click}       compteurs d'affichages et de clics
//   GET  /api/promo-image/<id>/<wide|mobile>                  image d'une bannière (R2)
//   POST /api/contact            {deviceId|code, type, value, country, lang, consent}
//   POST /api/contact/delete     {deviceId}                    droit de retrait
//   GET  /api/contact?deviceId=  → {saved: true|false}         (écran TV qui attend le QR code)
//   admin (Authorization: Bearer ADMIN_TOKEN) :
//   GET  /api/admin/promos       POST /api/admin/promos        POST /api/admin/promos/delete
//   GET  /api/admin/contacts     GET  /api/admin/contacts.csv
//   POST /api/admin/carry-over   {fromCode, toCode}  reporte le temps restant d'un abonné sur MISSA X TV
//   GET  /api/messages?deviceId=  POST /api/messages/read {deviceId, id}   messages personnels
//   POST /api/admin/messages {code, title, body, link}  GET /api/admin/messages?code=  POST /api/admin/messages/delete {id}
//   GET|POST /api/admin/retire-old-app  {confirm}  arrêt DÉFINITIF de MISSA TV 360 PLUS
//   POST /api/admin/legacy-exception {code}       appareil MISSA X TV de test, connu avant l'arrêt

export const MISSAX_APP = "missax";
const DAY = 24 * 60 * 60 * 1000;

/** Vrai si la requête vient de MISSA X TV (paramètre d'adresse ou champ du corps). */
export function isMissax(request, body) {
  try {
    if (new URL(request.url).searchParams.get("app") === MISSAX_APP) return true;
  } catch (e) { /* adresse illisible : non */ }
  return !!body && body.app === MISSAX_APP;
}

/** Routes de ce fichier ; null si la route n'est pas d'ici. */
export async function missaxRoute(path, request, env, h) {
  const m = request.method;
  if (path === "/promos" && m === "GET") return h.cors(await promos(request, env, h));
  if (path === "/promo-event" && m === "POST") return h.cors(await promoEvent(request, env, h));
  if (path.startsWith("/promo-image/") && m === "GET") return await promoImage(path, env);
  if (path === "/contact" && m === "POST") return h.cors(await contactSave(request, env, h));
  if (path === "/contact" && m === "GET") return h.cors(await contactStatus(request, env, h));
  if (path === "/contact/delete" && m === "POST") return h.cors(await contactDelete(request, env, h));
  if (path === "/messages" && m === "GET") return h.cors(await messagesFor(request, env, h));
  if (path === "/messages/read" && m === "POST") return h.cors(await messageRead(request, env, h));
  if (path === "/admin/messages" && m === "GET") return await adminMessages(request, env, h);
  if (path === "/admin/messages" && m === "POST") return await adminMessageSend(request, env, h);
  if (path === "/admin/messages/delete" && m === "POST") return await adminMessageDelete(request, env, h);
  if (path === "/admin/carry-over" && m === "POST") return await adminCarryOver(request, env, h);
  if (path === "/admin/retire-old-app" && m === "GET") return await adminRetireStatus(request, env, h);
  if (path === "/admin/retire-old-app" && m === "POST") return await adminRetire(request, env, h);
  if (path === "/admin/legacy-exception" && m === "POST") return await adminLegacyException(request, env, h);
  if (path === "/admin/promos" && m === "GET") return await adminPromos(request, env, h);
  if (path === "/admin/promos" && m === "POST") return await adminPromoSave(request, env, h);
  if (path === "/admin/promos/delete" && m === "POST") return await adminPromoDelete(request, env, h);
  if (path === "/admin/contacts" && m === "GET") return await adminContacts(request, env, h);
  if (path === "/admin/contacts.csv" && m === "GET") return await adminContactsCsv(request, env, h);
  return null;
}

// ------------------------------------------------------------------ bannières publicitaires

const PROMO_ACTIONS = ["none", "url", "universe", "search", "channel", "subscribe"];
const PROMO_UNIVERSES = ["home", "films", "series", "documentaries", "shorts", "kids", "live_tv",
  "sports", "music", "podcasts", "radio", "games"];
const PROMO_AUDIENCES = ["all", "trial", "subscribed", "unpaid"];
const MAX_IMAGE_BYTES = 600 * 1024;

function list(v, allowed) {
  const arr = Array.isArray(v) ? v : String(v || "").split(",");
  const out = arr.map((x) => String(x).trim()).filter((x) => allowed.includes(x));
  return [...new Set(out)];
}

/** Bannières actives pour cet utilisateur, dans l'ordre d'affichage. */
async function promos(request, env, h) {
  const q = new URL(request.url).searchParams;
  const lang = q.get("lang") === "en" ? "en" : "fr";
  const state = String(q.get("state") || "");
  const audience = state === "active" || state === "grace" ? "subscribed"
    : state === "trial" ? "trial" : state ? "unpaid" : "";
  const now = Date.now();
  const { results } = await env.DB.prepare(
    "SELECT * FROM promos WHERE active = 1 AND (starts_at IS NULL OR starts_at <= ?) " +
    "AND (ends_at IS NULL OR ends_at > ?) ORDER BY priority DESC, id DESC LIMIT 20"
  ).bind(now, now).all();
  const base = new URL(request.url).origin + "/api/promo-image/";
  const out = (results || []).filter((p) =>
    (p.lang === "all" || p.lang === lang) &&
    (p.audience === "all" || !audience || p.audience === audience)
  ).map((p) => ({
    id: p.id,
    title: p.title || "",
    subtitle: p.subtitle || "",
    cta: p.cta || "",
    textInImage: !!p.text_in_image,
    action: p.action,
    actionValue: p.action_value || "",
    universes: p.universes ? p.universes.split(",") : [],
    position: p.position,
    image: base + p.id + "/wide?v=" + p.updated_at,
    imageMobile: p.has_mobile ? base + p.id + "/mobile?v=" + p.updated_at : null,
  }));
  return new Response(JSON.stringify({ promos: out }), {
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "public, max-age=300" },
  });
}

async function promoEvent(request, env, h) {
  const body = await h.readJson(request);
  const id = Number(body.id);
  const kind = body.kind === "click" ? "clicks" : body.kind === "view" ? "views" : null;
  if (!Number.isInteger(id) || id <= 0 || !kind) return h.json({ error: "bad_request" }, 400);
  const day = new Date().toISOString().slice(0, 10);
  await env.DB.prepare(
    `INSERT INTO promo_stats (promo_id, day, views, clicks) VALUES (?, ?, ?, ?)
     ON CONFLICT(promo_id, day) DO UPDATE SET ${kind} = ${kind} + 1`
  ).bind(id, day, kind === "views" ? 1 : 0, kind === "clicks" ? 1 : 0).run();
  return h.json({ ok: true });
}

async function promoImage(path, env) {
  const m = /^\/promo-image\/(\d+)\/(wide|mobile)$/.exec(path);
  if (!m || !env.JEUX) return new Response("Introuvable", { status: 404 });
  const obj = await env.JEUX.get(`promos/${m[1]}-${m[2]}`);
  if (!obj) return new Response("Introuvable", { status: 404 });
  const headers = new Headers();
  headers.set("content-type", (obj.httpMetadata && obj.httpMetadata.contentType) || "image/webp");
  headers.set("cache-control", "public, max-age=86400");
  headers.set("access-control-allow-origin", "*");
  return new Response(obj.body, { headers });
}

/** Image envoyée par la page d'administration : « data:image/webp;base64,... ». */
function decodeImage(dataUrl) {
  const m = /^data:(image\/(?:webp|jpeg|png));base64,([A-Za-z0-9+/=]+)$/.exec(String(dataUrl || ""));
  if (!m) return null;
  const bin = atob(m[2]);
  if (bin.length > MAX_IMAGE_BYTES) return { tooBig: true };
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return { type: m[1], bytes };
}

async function adminPromos(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const { results } = await env.DB.prepare(
    "SELECT p.*, COALESCE(SUM(s.views), 0) AS views, COALESCE(SUM(s.clicks), 0) AS clicks " +
    "FROM promos p LEFT JOIN promo_stats s ON s.promo_id = p.id GROUP BY p.id ORDER BY p.id DESC LIMIT 100"
  ).all();
  return h.json({ promos: results || [], now: Date.now() });
}

/** Créer (sans id) ou modifier (avec id) une bannière. */
async function adminPromoSave(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  if (!env.JEUX) return h.json({ error: "storage_missing" }, 503);
  const b = await h.readJson(request);
  const id = b.id ? Number(b.id) : null;
  const title = String(b.title || "").trim().slice(0, 80);
  const subtitle = String(b.subtitle || "").trim().slice(0, 160);
  const cta = String(b.cta || "").trim().slice(0, 30);
  const action = PROMO_ACTIONS.includes(b.action) ? b.action : "none";
  let actionValue = String(b.actionValue || "").trim().slice(0, 300);
  if (action === "url" && !/^https:\/\/\S+$/.test(actionValue)) return h.json({ error: "bad_link" }, 400);
  if (action === "universe" && !PROMO_UNIVERSES.includes(actionValue)) return h.json({ error: "bad_universe" }, 400);
  if ((action === "search" || action === "channel") && !actionValue) return h.json({ error: "bad_action" }, 400);
  if (action === "none" || action === "subscribe") actionValue = "";
  const universes = list(b.universes, PROMO_UNIVERSES);
  const lang = ["fr", "en"].includes(b.lang) ? b.lang : "all";
  const audience = PROMO_AUDIENCES.includes(b.audience) ? b.audience : "all";
  const position = Math.max(1, Math.min(8, Number(b.position) || 1));
  const priority = Math.max(0, Math.min(100, Number(b.priority) || 0));
  const startsAt = Number(b.startsAt) || null;
  const endsAt = Number(b.endsAt) || null;
  const textInImage = b.textInImage ? 1 : 0;
  const active = b.active === false ? 0 : 1;
  if (!title && !textInImage) return h.json({ error: "title_required" }, 400);
  const wide = b.image ? decodeImage(b.image) : null;
  const mobile = b.imageMobile ? decodeImage(b.imageMobile) : null;
  if ((wide && wide.tooBig) || (mobile && mobile.tooBig)) return h.json({ error: "image_too_big" }, 413);
  if (!id && !wide) return h.json({ error: "image_required" }, 400);
  const now = Date.now();
  let promoId = id;
  const cols = [title, subtitle, cta, textInImage, action, actionValue, universes.join(","), lang, audience,
    position, priority, startsAt, endsAt, active, now];
  if (id) {
    const r = await env.DB.prepare(
      "UPDATE promos SET title=?, subtitle=?, cta=?, text_in_image=?, action=?, action_value=?, universes=?, lang=?, " +
      "audience=?, position=?, priority=?, starts_at=?, ends_at=?, active=?, updated_at=? WHERE id=?"
    ).bind(...cols, id).run();
    if (!r.meta || !r.meta.changes) return h.json({ error: "not_found" }, 404);
  } else {
    const r = await env.DB.prepare(
      "INSERT INTO promos (title, subtitle, cta, text_in_image, action, action_value, universes, lang, audience, " +
      "position, priority, starts_at, ends_at, active, updated_at, created_at, has_mobile) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)"
    ).bind(...cols, now).run();
    promoId = r.meta.last_row_id;
  }
  if (wide) await env.JEUX.put(`promos/${promoId}-wide`, wide.bytes, { httpMetadata: { contentType: wide.type } });
  if (mobile) {
    await env.JEUX.put(`promos/${promoId}-mobile`, mobile.bytes, { httpMetadata: { contentType: mobile.type } });
    await env.DB.prepare("UPDATE promos SET has_mobile = 1 WHERE id = ?").bind(promoId).run();
  } else if (b.removeMobile) {
    await env.JEUX.delete(`promos/${promoId}-mobile`);
    await env.DB.prepare("UPDATE promos SET has_mobile = 0 WHERE id = ?").bind(promoId).run();
  }
  return h.json({ ok: true, id: promoId });
}

async function adminPromoDelete(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const id = Number((await h.readJson(request)).id);
  if (!Number.isInteger(id) || id <= 0) return h.json({ error: "bad_request" }, 400);
  await env.DB.prepare("DELETE FROM promos WHERE id = ?").bind(id).run();
  await env.DB.prepare("DELETE FROM promo_stats WHERE promo_id = ?").bind(id).run();
  if (env.JEUX) {
    await env.JEUX.delete(`promos/${id}-wide`);
    await env.JEUX.delete(`promos/${id}-mobile`);
  }
  return h.json({ ok: true });
}

// ------------------------------------------------------------------ coordonnées (section 20)

const EMAIL_RE = /^[^\s@]{1,64}@[^\s@]{1,190}\.[A-Za-z]{2,24}$/;
const PHONE_RE = /^\+[1-9][0-9]{6,14}$/;

async function deviceFromBody(env, body, h) {
  const deviceId = String(body.deviceId || "");
  if (/^[a-f0-9]{64}$/.test(deviceId)) {
    return await env.DB.prepare("SELECT id, code FROM devices WHERE id = ?").bind(deviceId).first();
  }
  const code = h.normCode(body.code);
  if (code) return await env.DB.prepare("SELECT id, code FROM devices WHERE code = ?").bind(code).first();
  return null;
}

async function contactSave(request, env, h) {
  const body = await h.readJson(request);
  const device = await deviceFromBody(env, body, h);
  if (!device) return h.json({ error: "unknown_device" }, 404);
  if (body.consent !== true) return h.json({ error: "consent_required" }, 400);
  const type = body.type === "email" ? "email" : body.type === "whatsapp" ? "whatsapp" : null;
  let value = String(body.value || "").trim();
  if (type === "email") {
    value = value.toLowerCase();
    if (!EMAIL_RE.test(value) || value.length > 254) return h.json({ error: "bad_email" }, 400);
  } else if (type === "whatsapp") {
    value = value.replace(/[\s.()-]/g, "");
    if (!PHONE_RE.test(value)) return h.json({ error: "bad_phone" }, 400);
  } else {
    return h.json({ error: "bad_type" }, 400);
  }
  const now = Date.now();
  // Au plus 10 modifications par appareil et par jour.
  const prev = await env.DB.prepare("SELECT updated_at, changes FROM user_contacts WHERE device_id = ?").bind(device.id).first();
  if (prev && prev.updated_at > now - DAY && prev.changes >= 10) return h.json({ error: "too_many_attempts" }, 429);
  const changes = prev && prev.updated_at > now - DAY ? prev.changes + 1 : 1;
  const country = String(body.country || "").toUpperCase().slice(0, 2) || null;
  const lang = body.lang === "en" ? "en" : "fr";
  const source = body.deviceId ? "app" : "qr";
  const app = body.app === MISSAX_APP ? MISSAX_APP : "360";
  await env.DB.prepare(
    `INSERT INTO user_contacts (device_id, type, value, country, lang, consent, source, app, created_at, updated_at, changes)
     VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?, 1)
     ON CONFLICT(device_id) DO UPDATE SET type=excluded.type, value=excluded.value, country=excluded.country,
       lang=excluded.lang, consent=1, source=excluded.source, app=excluded.app, updated_at=excluded.updated_at, changes=?`
  ).bind(device.id, type, value, country, lang, source, app, now, now, changes).run();
  return h.json({ ok: true });
}

async function contactStatus(request, env, h) {
  const deviceId = String(new URL(request.url).searchParams.get("deviceId") || "");
  if (!/^[a-f0-9]{64}$/.test(deviceId)) return h.json({ error: "bad_device" }, 400);
  const row = await env.DB.prepare("SELECT type FROM user_contacts WHERE device_id = ?").bind(deviceId).first();
  return h.json({ saved: !!row, type: row ? row.type : null });
}

async function contactDelete(request, env, h) {
  const body = await h.readJson(request);
  const deviceId = String(body.deviceId || "");
  if (!/^[a-f0-9]{64}$/.test(deviceId)) return h.json({ error: "bad_device" }, 400);
  await env.DB.prepare("DELETE FROM user_contacts WHERE device_id = ?").bind(deviceId).run();
  return h.json({ ok: true });
}

async function contactRows(request, env) {
  const q = new URL(request.url).searchParams;
  const where = [];
  const args = [];
  if (["email", "whatsapp"].includes(q.get("type"))) { where.push("c.type = ?"); args.push(q.get("type")); }
  if (["fr", "en"].includes(q.get("lang"))) { where.push("c.lang = ?"); args.push(q.get("lang")); }
  if (/^[A-Z]{2}$/.test(q.get("country") || "")) { where.push("c.country = ?"); args.push(q.get("country")); }
  if ([MISSAX_APP, "360"].includes(q.get("app"))) { where.push("c.app = ?"); args.push(q.get("app")); }
  const now = Date.now();
  if (q.get("subscribed") === "1") { where.push("s.expires_at > ?"); args.push(now); }
  if (q.get("subscribed") === "0") { where.push("(s.expires_at IS NULL OR s.expires_at <= ?)"); args.push(now); }
  const { results } = await env.DB.prepare(
    "SELECT c.type, c.value, c.country, c.lang, c.source, c.app, c.created_at, c.updated_at, d.code, d.model, " +
    "s.expires_at FROM user_contacts c JOIN devices d ON d.id = c.device_id " +
    "LEFT JOIN subscriptions s ON s.id = d.subscription_id " +
    (where.length ? "WHERE " + where.join(" AND ") + " " : "") + "ORDER BY c.updated_at DESC LIMIT 5000"
  ).bind(...args).all();
  return results || [];
}

async function adminContacts(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  return h.json({ contacts: await contactRows(request, env), now: Date.now() });
}

async function adminContactsCsv(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const rows = await contactRows(request, env);
  const esc = (v) => {
    const s = v == null ? "" : String(v);
    return /[",;\n]/.test(s) || /^[=+\-@]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s;
  };
  const day = (ms) => (ms ? new Date(ms).toISOString().slice(0, 10) : "");
  const lines = ["type;contact;whatsapp;pays;langue;appli;code_appareil;modele;abonne_jusqu_au;inscrit_le"];
  for (const r of rows) {
    const wa = r.type === "whatsapp" ? "https://wa.me/" + r.value.replace(/^\+/, "") : "";
    lines.push([r.type, r.value, wa, r.country, r.lang, r.app === MISSAX_APP ? "MISSA X TV" : "MISSA TV 360 PLUS",
      r.code, r.model, day(r.expires_at), day(r.created_at)].map(esc).join(";"));
  }
  return new Response("﻿" + lines.join("\r\n"), {
    headers: {
      "content-type": "text/csv; charset=utf-8",
      "content-disposition": `attachment; filename="contacts-missa-${new Date().toISOString().slice(0, 10)}.csv"`,
      "cache-control": "no-store",
    },
  });
}

// ------------------------------------------------------------------ passage à MISSA X TV

/**
 * Report d'abonnement, fait par l'administrateur : le temps restant sur l'abonnement de
 * l'ancien code (MISSA TV 360 PLUS) est ajouté au code MISSA X TV, plus [bonusDays] offerts.
 * L'ancien abonnement est ensuite clos, pour que le même temps ne serve pas deux fois.
 */
async function adminCarryOver(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const body = await h.readJson(request);
  const from = h.normCode(body.fromCode);
  const to = h.normCode(body.toCode);
  const bonus = Math.max(0, Math.min(365, Number(body.bonusDays) || 0));
  if (!from || !to || from === to) return h.json({ error: "bad_request" }, 400);
  const now = Date.now();
  const old = await env.DB.prepare("SELECT * FROM devices WHERE code = ?").bind(from).first();
  const target = await env.DB.prepare("SELECT * FROM devices WHERE code = ?").bind(to).first();
  if (!old || !target) return h.json({ error: "unknown_code" }, 404);
  if (await isLegacyDevice(env, target)) return h.json({ error: "target_is_old_app" }, 409);
  const sub = old.subscription_id
    ? await env.DB.prepare("SELECT * FROM subscriptions WHERE id = ?").bind(old.subscription_id).first()
    : null;
  const left = sub ? Math.max(0, sub.expires_at - now) : 0;
  if (left + bonus * h.DAY <= 0) return h.json({ error: "nothing_left" }, 409);
  if (target.subscription_id && sub && target.subscription_id === sub.id) return h.json({ error: "already_done" }, 409);
  await h.extend(env, target.id, left + bonus * h.DAY, now);
  if (sub && left > 0) {
    await env.DB.batch([
      env.DB.prepare("UPDATE subscriptions SET expires_at = ? WHERE id = ?").bind(now, sub.id),
      env.DB.prepare("INSERT INTO device_transfers (from_device, to_device, subscription_id, ms, at) VALUES (?, ?, ?, ?, ?)")
        .bind(old.id, target.id, sub.id, left, now),
    ]);
  }
  return h.json({ ok: true, movedDays: Math.round(left / h.DAY * 10) / 10, bonusDays: bonus,
    state: await h.deviceState(env, target.id, now, request) });
}

// ------------------------------------------------------------------ arrêt définitif de l'ancienne appli

export const RETIRE_CONFIRM = "ARRETER DEFINITIVEMENT";

/**
 * Date de l'arrêt définitif de MISSA TV 360 PLUS (réglage « legacy_cutoff »), ou 0.
 * Une fois posée, elle ne change plus : aucune route ne l'efface (gardée en mémoire dès lors).
 */
let cutoffCache = { at: 0, value: 0 };
export async function legacyCutoff(env) {
  const now = Date.now();
  if (cutoffCache.value || now - cutoffCache.at < 60 * 1000) return cutoffCache.value;
  let value = 0;
  try {
    const row = await env.DB.prepare("SELECT value FROM settings WHERE key = 'legacy_cutoff'").first();
    value = row ? Number(row.value) || 0 : 0;
  } catch (e) { /* base indisponible : on réessaiera */ }
  cutoffCache = { at: now, value };
  return value;
}

/**
 * Appareil de l'ancienne appli : connu du serveur avant l'arrêt, sauf exception posée par
 * l'administrateur (ses propres appareils de test de MISSA X TV). L'identifiant d'appareil de
 * MISSA X TV est différent sur un même téléphone (clé de signature différente) : les vrais
 * utilisateurs de MISSA X TV sont donc tous des appareils nouveaux.
 */
export async function isLegacyDevice(env, device) {
  if (!device) return false;
  const cutoff = await legacyCutoff(env);
  if (!cutoff || !(Number(device.first_seen) < cutoff)) return false;
  const ex = await env.DB.prepare("SELECT 1 AS k FROM legacy_exceptions WHERE device_id = ?").bind(device.id).first();
  return !ex;
}

/** Réponse de /licence pour l'ancienne appli : écran de blocage, lien vers le site, aucun jeton. */
export function legacyBlockedResponse(code, now) {
  return {
    enforced: true, state: "blocked", code, trialEndsAt: 0, expiresAt: 0, graceEndsAt: 0,
    serverTime: now, payUrl: "https://missatv.pages.dev/", plans: [], retired: true,
    message: "MISSA TV 360 PLUS n'est plus disponible. Téléchargez MISSA X TV sur missatv.pages.dev.",
  };
}

async function adminRetireStatus(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  cutoffCache.at = 0;
  const at = await legacyCutoff(env);
  const n = at ? await env.DB.prepare("SELECT COUNT(*) AS n FROM legacy_exceptions").first() : null;
  return h.json({ retired: !!at, at, exceptions: n ? n.n : 0, confirm: RETIRE_CONFIRM });
}

/** Arrêt définitif : il faut renvoyer exactement RETIRE_CONFIRM. Sans retour possible. */
async function adminRetire(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const body = await h.readJson(request);
  if (body.confirm !== RETIRE_CONFIRM) return h.json({ error: "confirm_required", confirm: RETIRE_CONFIRM }, 400);
  const now = Date.now();
  await env.DB.batch([
    env.DB.prepare("INSERT OR IGNORE INTO settings (key, value) VALUES ('legacy_cutoff', ?)").bind(String(now)),
    env.DB.prepare(
      "INSERT INTO settings (key, value) VALUES ('content_gating', 'on') ON CONFLICT(key) DO UPDATE SET value = 'on'"
    ),
  ]);
  cutoffCache.at = 0;
  return h.json({ ok: true, retired: true, at: await legacyCutoff(env) });
}

/** Appareil MISSA X TV de test, apparu avant l'arrêt : l'administrateur le garde utilisable. */
async function adminLegacyException(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const body = await h.readJson(request);
  const code = h.normCode(body.code);
  if (!code) return h.json({ error: "bad_request" }, 400);
  const d = await env.DB.prepare("SELECT id FROM devices WHERE code = ?").bind(code).first();
  if (!d) return h.json({ error: "unknown_code" }, 404);
  if (body.remove === true) {
    await env.DB.prepare("DELETE FROM legacy_exceptions WHERE device_id = ?").bind(d.id).run();
  } else {
    await env.DB.prepare("INSERT OR IGNORE INTO legacy_exceptions (device_id, at) VALUES (?, ?)").bind(d.id, Date.now()).run();
  }
  return h.json({ ok: true });
}

// ------------------------------------------------------------------ messages personnels

/**
 * Message écrit par l'administrateur pour UN appareil (désigné par son code MISSA-XXXXXX).
 * L'appli le demande à l'ouverture puis toutes les 10 min, l'affiche une fois, puis le marque lu.
 */
async function messagesFor(request, env, h) {
  const deviceId = String(new URL(request.url).searchParams.get("deviceId") || "");
  if (!/^[a-f0-9]{64}$/.test(deviceId)) return h.json({ error: "bad_device" }, 400);
  // ?all=1 : boîte de réception de l'appli (enveloppe de l'en-tête), lus compris, 30 derniers.
  const all = new URL(request.url).searchParams.get("all") === "1";
  const sql = all
    ? "SELECT id, title, body, link, created_at, read_at FROM device_messages WHERE device_id = ? ORDER BY id DESC LIMIT 30"
    : "SELECT id, title, body, link, created_at, read_at FROM device_messages WHERE device_id = ? AND read_at IS NULL ORDER BY id LIMIT 5";
  const { results } = await env.DB.prepare(sql).bind(deviceId).all();
  return h.json({ messages: (results || []).map((r) => ({
    id: r.id, title: r.title, body: r.body, link: r.link || null, at: r.created_at, read: r.read_at != null,
  })) });
}

async function messageRead(request, env, h) {
  const body = await h.readJson(request);
  const deviceId = String(body.deviceId || "");
  const id = Number(body.id);
  if (!/^[a-f0-9]{64}$/.test(deviceId) || !Number.isInteger(id)) return h.json({ error: "bad_request" }, 400);
  await env.DB.prepare("UPDATE device_messages SET read_at = ? WHERE id = ? AND device_id = ? AND read_at IS NULL")
    .bind(Date.now(), id, deviceId).run();
  return h.json({ ok: true });
}

async function adminMessageSend(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const body = await h.readJson(request);
  const code = h.normCode(body.code);
  const title = String(body.title || "").trim().slice(0, 80);
  const text = String(body.body || "").trim().slice(0, 2000);
  const link = String(body.link || "").trim();
  if (!code || !title || !text) return h.json({ error: "bad_request" }, 400);
  if (link && !/^https:\/\/[^\s]{4,300}$/.test(link)) return h.json({ error: "bad_link" }, 400);
  const d = await env.DB.prepare("SELECT id FROM devices WHERE code = ?").bind(code).first();
  if (!d) return h.json({ error: "unknown_code" }, 404);
  const r = await env.DB.prepare("INSERT INTO device_messages (device_id, title, body, link, created_at) VALUES (?, ?, ?, ?, ?)")
    .bind(d.id, title, text, link || null, Date.now()).run();
  return h.json({ ok: true, id: r.meta && r.meta.last_row_id });
}

async function adminMessages(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const code = h.normCode(new URL(request.url).searchParams.get("code"));
  const sql = "SELECT m.id, d.code, m.title, m.body, m.link, m.created_at, m.read_at FROM device_messages m " +
    "JOIN devices d ON d.id = m.device_id " + (code ? "WHERE d.code = ? " : "") + "ORDER BY m.id DESC LIMIT 200";
  const st = env.DB.prepare(sql);
  const { results } = await (code ? st.bind(code) : st).all();
  return h.json({ messages: results || [] });
}

async function adminMessageDelete(request, env, h) {
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  const body = await h.readJson(request);
  const id = Number(body.id);
  if (!Number.isInteger(id)) return h.json({ error: "bad_request" }, 400);
  await env.DB.prepare("DELETE FROM device_messages WHERE id = ?").bind(id).run();
  return h.json({ ok: true });
}
