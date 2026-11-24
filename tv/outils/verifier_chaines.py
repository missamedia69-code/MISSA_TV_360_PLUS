#!/usr/bin/env python3
"""Vérifie les chaînes de tv/chaines.m3u et écrit un rapport.

Pour chaque chaîne : on ouvre le flux (en-têtes User-Agent / Referer de la liste), on lit les
premiers octets ; pour une liste HLS (.m3u8), on ouvre aussi la première qualité proposée.

Résultats :
  ok          le flux répond et contient bien de la vidéo ou une liste HLS ;
  geobloquee  403 / 451 : refusé depuis les serveurs de test (États-Unis), peut marcher en Afrique ;
  morte       adresse introuvable, connexion refusée, 404 / 410, liste vide ;
  lente       pas de réponse en 12 s (serveur surchargé ou coupé) ;
  autre       autre erreur HTTP.

Usage : python3 tv/outils/verifier_chaines.py tv/chaines.m3u rapport.md mortes.txt
Aucune dépendance (bibliothèque standard). Au plus 2 connexions par serveur à la fois.
"""
import collections
import concurrent.futures as cf
import re
import socket
import ssl
import sys
import threading
import urllib.error
import urllib.parse
import urllib.request

TIMEOUT = 12
UA_DEFAULT = ("Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 (KHTML, like Gecko) "
              "Chrome/120.0 Mobile Safari/537.36")
_host_locks = collections.defaultdict(lambda: threading.Semaphore(2))


def parse(path):
    chans, attrs, name, ua, ref = [], {}, "", None, None
    for raw in open(path, encoding="utf-8", errors="replace"):
        line = raw.strip()
        if not line:
            continue
        if line.startswith("#EXTINF"):
            attrs = dict(re.findall(r'([\w-]+)="([^"]*)"', line))
            name = line.rsplit(",", 1)[-1].strip()
            ua, ref = attrs.get("http-user-agent"), attrs.get("http-referrer")
        elif line.lower().startswith("#extvlcopt:"):
            k, _, v = line[11:].partition("=")
            if k.lower() == "http-user-agent":
                ua = v
            elif k.lower() in ("http-referrer", "http-referer"):
                ref = v
        elif not line.startswith("#"):
            chans.append({"name": name or "?", "url": line, "ua": ua, "ref": ref,
                          "group": attrs.get("group-title", "")})
            attrs, name, ua, ref = {}, "", None, None
    return chans


def mask(url):
    """Cache les identifiants des panneaux /live/<utilisateur>/<mot de passe>/."""
    url = re.sub(r"(/live/)[^/]+/[^/]+/", r"\1***/***/", url)
    return re.sub(r"([?&](?:username|password|user|pass|token)=)[^&]+", r"\1***", url, flags=re.I)


def fetch(url, ua, ref, nbytes=2048):
    # Listes HLS : lues en entier (les adresses vidéo peuvent venir après des Ko de balises).
    is_list = urllib.parse.urlsplit(url).path.lower().endswith((".m3u8", ".m3u"))
    headers = {"User-Agent": ua or UA_DEFAULT}
    if is_list:
        nbytes = 512 * 1024
    else:
        headers["Range"] = f"bytes=0-{nbytes - 1}"
    req = urllib.request.Request(url, headers=headers)
    if ref:
        req.add_header("Referer", ref)
    host = urllib.parse.urlsplit(url).hostname or ""
    with _host_locks[host]:
        with urllib.request.urlopen(req, timeout=TIMEOUT, context=ssl.create_default_context()) as r:
            return r.status, r.headers.get("Content-Type", ""), r.read(nbytes), r.geturl()


def check(ch):
    url = ch["url"]
    if not url.lower().startswith(("http://", "https://")):
        return "morte", "format non lu par l'application"
    try:
        status, ctype, body, final = fetch(url, ch["ua"], ch["ref"])
        text = body.decode("latin-1", "replace")
        if "#EXTM3U" in text[:200] or "mpegurl" in ctype.lower():
            lines = [l.strip() for l in text.splitlines() if l.strip() and not l.startswith("#")]
            if len(body) >= 2048 and not urllib.parse.urlsplit(final).path.lower().endswith((".m3u8", ".m3u")):
                # liste HLS servie sous une autre adresse : relue en entier
                status, ctype, body, final = fetch(final, ch["ua"], ch["ref"], 512 * 1024)
                text = body.decode("latin-1", "replace")
                lines = [l.strip() for l in text.splitlines() if l.strip() and not l.startswith("#")]
            if not lines:
                return "morte", f"liste HLS vide ({len(body)} octets, {urllib.parse.urlsplit(final).hostname})"
            if "#EXT-X-STREAM-INF" in text:  # liste principale : on ouvre la première qualité
                sub = urllib.parse.urljoin(final, lines[0])
                s2, _, b2, _ = fetch(sub, ch["ua"], ch["ref"])
                if "#EXTM3U" not in b2.decode("latin-1", "replace")[:200]:
                    return "morte", "qualité HLS illisible"
            return "ok", f"HLS ({status})"
        if not body:
            return "morte", "réponse vide"
        return "ok", f"{ctype or 'flux'} ({status})"
    except urllib.error.HTTPError as e:
        if e.code in (403, 451):
            return "geobloquee", f"HTTP {e.code}"
        if e.code in (404, 410):
            return "morte", f"HTTP {e.code}"
        return "autre", f"HTTP {e.code}"
    except (socket.timeout, TimeoutError):
        return "lente", "pas de réponse en 12 s"
    except urllib.error.URLError as e:
        reason = str(e.reason)
        if isinstance(e.reason, (socket.timeout, TimeoutError)) or "timed out" in reason:
            return "lente", "pas de réponse en 12 s"
        return "morte", reason[:80]
    except Exception as e:  # noqa: BLE001
        return "autre", type(e).__name__


def main():
    src, report, dead_out = sys.argv[1], sys.argv[2], sys.argv[3]
    chans = parse(src)
    with cf.ThreadPoolExecutor(max_workers=48) as pool:
        results = list(pool.map(check, chans))
    counts = collections.Counter(r[0] for r in results)
    labels = {"ok": "Marchent", "geobloquee": "Refusées aux États-Unis (peut-être géobloquées)",
              "morte": "Mortes", "lente": "Ne répondent pas (lentes ou coupées)", "autre": "Autres erreurs"}
    with open(report, "w", encoding="utf-8") as f:
        f.write(f"## Vérification des chaînes TV ({len(chans)} chaînes)\n\n| État | Nombre |\n|---|---|\n")
        for k in ("ok", "geobloquee", "lente", "morte", "autre"):
            f.write(f"| {labels[k]} | {counts.get(k, 0)} |\n")
        by_host = collections.Counter()
        for ch, (state, _) in zip(chans, results):
            if state in ("morte", "lente"):
                by_host[urllib.parse.urlsplit(ch["url"]).hostname] += 1
        if by_host:
            f.write("\n### Serveurs avec le plus de chaînes en panne\n\n| Serveur | Chaînes |\n|---|---|\n")
            for host, n in by_host.most_common(15):
                f.write(f"| {host} | {n} |\n")
        f.write("\n### Chaînes en panne\n\n| Chaîne | Groupe | État | Détail | Adresse |\n|---|---|---|---|---|\n")
        for ch, (state, detail) in zip(chans, results):
            if state != "ok":
                f.write(f"| {ch['name']} | {ch['group']} | {state} | {detail} | {mask(ch['url'])} |\n")
    with open(dead_out, "w", encoding="utf-8") as f:
        for ch, (state, detail) in zip(chans, results):
            if state in ("morte", "lente"):
                f.write(f"{state}\t{ch['name']}\t{mask(ch['url'])}\t{detail}\n")
    print(dict(counts))
    # Résumé par serveur dans le journal (le rapport complet est dans le résumé du workflow).
    per = collections.defaultdict(collections.Counter)
    for ch, (state, _) in zip(chans, results):
        per[urllib.parse.urlsplit(ch["url"]).hostname][state] += 1
    print("serveur\tok\tgeobloquee\tmorte\tlente\tautre")
    for host, c in sorted(per.items(), key=lambda kv: -sum(kv[1].values()))[:40]:
        print(f"{host}\t{c['ok']}\t{c['geobloquee']}\t{c['morte']}\t{c['lente']}\t{c['autre']}")
    errs = collections.Counter(d for s, d in results if s == "morte")
    print("causes des chaînes mortes :", dict(errs.most_common(8)))
    for ch, (state, detail) in zip(chans, results):
        if state == "morte":
            print(f"MORTE\t{mask(ch['url'])}\t{detail}")
        elif state == "ok" and "--lister-ok" in sys.argv:
            print(f"OK\t{mask(ch['url'])}")


if __name__ == "__main__":
    main()
