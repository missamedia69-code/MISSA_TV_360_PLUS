// Catalogue des jeux (game/catalogue.json) : servi seulement avec un jeton d'accès valide
// (voir cloudflare/lib/gate.js). Les affiches (game/bannieres/...) restent publiques.
import { guard, privateCache } from "../../lib/gate.js";

export async function onRequest(context) {
  const path = [].concat(context.params.path || []).join("/");
  if (path !== "catalogue.json") return context.next();
  const refused = await guard(context.request, context.env, "jeux-catalogue");
  if (refused) return refused;
  return privateCache(await context.next());
}
