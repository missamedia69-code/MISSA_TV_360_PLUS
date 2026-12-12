// Version minimale de MISSA X TV (réglage « missax_min_version »).
//
// Une fois posée par l'administrateur, toute version plus ancienne reçoit un écran de blocage
// (« installez la version X depuis le site ») et plus aucun jeton de contenu. L'appareil garde
// son état : dès qu'il a la bonne version, il retrouve son essai ou son abonnement.
//
// Exception : les appareils qui avaient un abonnement payé en cours au moment du basculement
// gardent leur ancienne version jusqu'à l'échéance de CET abonnement (table version_exceptions,
// photographiée au basculement ; un renouvellement ne la prolonge pas).
//
// Le basculement remet aussi les statistiques de MISSA X Admin à zéro (missax_stats_since) :
// seuls les appareils et téléchargements à partir de ce moment y comptent.
//
//   GET  /api/admin/min-version                       état, appareils en exception
//   POST /api/admin/min-version {version, confirm}    basculement (confirm = la version)
//   POST /api/admin/min-version {remove: true}        annulation (les versions anciennes repassent)

let cache = { at: 0, value: null };

/** Réglage actuel { version, at } ou null (relu au plus toutes les 60 s). */
export async function minVersion(env, fresh = false) {
  const now = Date.now();
  if (!fresh && now - cache.at < 60 * 1000) return cache.value;
  let value = null;
  try {
    const row = await env.DB.prepare("SELECT value FROM settings WHERE key = 'missax_min_version'").first();
    const v = row ? JSON.parse(row.value) : null;
    if (v && parseVersion(v.version) && Number(v.at) > 0) value = { version: String(v.version), at: Number(v.at) };
  } catch (e) {
    console.error("missax_min_version", e);
    return cache.value; // base indisponible : on garde la dernière valeur connue
  }
  cache = { at: now, value };
  return value;
}

/** « X-1.0.5-test » → [1, 0, 5] ; null si illisible. */
export function parseVersion(raw) {
  const m = /^(?:X-)?(\d+(?:\.\d+){0,3})/.exec(String(raw || "").trim());
  return m ? m[1].split(".").map(Number) : null;
}

/** Négatif si a < b, 0 si égales, positif si a > b. */
export function compareVersions(a, b) {
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    const d = (a[i] || 0) - (b[i] || 0);
    if (d) return d;
  }
  return 0;
}

/**
 * Réglage { version, at } si cet appareil MISSA X TV est trop ancien et sans exception en
 * cours, sinon null. Une version absente ou illisible est traitée comme trop ancienne.
 */
export async function outdatedFor(env, deviceId, rawVersion, now) {
  const min = await minVersion(env);
  if (!min) return null;
  const v = parseVersion(rawVersion);
  if (v && compareVersions(v, parseVersion(min.version)) >= 0) return null;
  try {
    const ex = await env.DB.prepare("SELECT until FROM version_exceptions WHERE device_id = ?").bind(deviceId).first();
    if (ex && Number(ex.until) > now) return null;
  } catch (e) {
    console.error("version_exceptions", e);
    return null; // dans le doute, on ne bloque pas un abonné
  }
  return min;
}

/** Réponse de /licence pour une version trop ancienne : écran de blocage, lien vers le site. */
export function outdatedResponse(code, min, now, siteUrl) {
  return {
    enforced: true, state: "blocked", code, trialEndsAt: 0, expiresAt: 0, graceEndsAt: 0,
    serverTime: now, payUrl: siteUrl, plans: [], retired: true, updateRequired: true,
    update: { version: min.version, versionCode: 0, reminderAt: now, important: true },
    message: `Cette version de MISSA X TV n'est plus prise en charge. Installez la version ${min.version} ` +
      "depuis missatv.pages.dev : votre essai ou votre abonnement est conservé.",
  };
}

export async function minVersionRoute(path, request, env, h) {
  if (path !== "/admin/min-version") return null;
  if (!h.isAdmin(request, env)) return h.json({ error: "forbidden" }, 403);
  if (request.method === "GET") return h.json(await status(env));
  if (request.method !== "POST") return null;
  const body = await h.readJson(request);
  const now = Date.now();
  if (body.remove === true) {
    await env.DB.batch([
      env.DB.prepare("DELETE FROM settings WHERE key = 'missax_min_version'"),
      env.DB.prepare("DELETE FROM version_exceptions"),
    ]);
    await minVersion(env, true);
    return h.json({ ok: true, ...(await status(env)) });
  }
  const version = String(body.version || "").trim();
  if (!/^\d+(\.\d+){1,3}$/.test(version)) return h.json({ error: "bad_version" }, 400);
  if (body.confirm !== version) return h.json({ error: "confirm_required" }, 400);
  if (await minVersion(env, true)) return h.json({ error: "already_set" }, 409);
  await env.DB.batch([
    env.DB.prepare("INSERT INTO settings (key, value) VALUES ('missax_min_version', ?)")
      .bind(JSON.stringify({ version, at: now })),
    // Abonnés en cours (appareil payeur et appareils rattachés) : ancienne version gardée
    // jusqu'à l'échéance de l'abonnement de ce jour.
    env.DB.prepare(
      "INSERT OR REPLACE INTO version_exceptions (device_id, until, at) " +
      "SELECT d.id, s.expires_at, ? FROM devices d JOIN subscriptions s ON s.id = d.subscription_id " +
      "WHERE s.expires_at > ? AND d.id IN (SELECT id FROM device_apps)"
    ).bind(now, now),
    // Statistiques de MISSA X Admin : on recommence à compter d'ici.
    env.DB.prepare(
      "INSERT INTO settings (key, value) VALUES ('missax_stats_since', ?) " +
      "ON CONFLICT(key) DO UPDATE SET value = excluded.value"
    ).bind(String(now)),
  ]);
  await minVersion(env, true);
  return h.json({ ok: true, ...(await status(env)) });
}

async function status(env) {
  const min = await minVersion(env, true);
  const now = Date.now();
  const rows = min
    ? ((await env.DB.prepare(
        "SELECT d.code, d.model, e.until, i.country, i.version FROM version_exceptions e " +
        "JOIN devices d ON d.id = e.device_id LEFT JOIN device_info i ON i.id = e.device_id ORDER BY e.until"
      ).all()).results || [])
    : [];
  return {
    set: !!min, version: min ? min.version : "", at: min ? min.at : 0, serverTime: now,
    exceptions: rows.map((r) => ({
      code: r.code, model: r.model || "", until: Number(r.until), active: Number(r.until) > now,
      country: r.country || "", version: r.version || "",
    })),
  };
}
