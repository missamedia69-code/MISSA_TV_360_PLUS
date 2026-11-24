// Configuration des extensions (extensions/config.json) : servie seulement avec un jeton
// d'accès valide (voir cloudflare/lib/gate.js). Le dépôt d'extensions MISSA
// (extensions/depot/...) reste public : les extensions ne servent à rien sans la configuration.
import { guard, privateCache } from "../../lib/gate.js";

export async function onRequest(context) {
  const path = [].concat(context.params.path || []).join("/");
  if (path !== "config.json") return context.next();
  const refused = await guard(context.request, context.env, "extensions");
  if (refused) return refused;
  return privateCache(await context.next());
}
