// Liste des chaînes (tv/chaines.m3u) : servie seulement avec un jeton d'accès valide
// (voir cloudflare/lib/gate.js). Le fichier lui-même est un fichier statique du site.
import { guard, privateCache } from "../../lib/gate.js";

export async function onRequest(context) {
  const refused = await guard(context.request, context.env, "tv");
  if (refused) return refused;
  return privateCache(await context.next());
}
