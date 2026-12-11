"""Teste chaque extension de config.json, une par une, sur un appareil relié par adb.

    python tester_extensions.py <adb> <appareil> <dossier des .cs3> <dossier des résultats> [nom ...]

Le dossier des .cs3 est une copie de files/extensions de l'appli. Une extension déjà testée
(résultat présent) est sautée : on peut arrêter et reprendre. Version d'essai de l'appli requise.
"""
import json, os, re, subprocess, sys, time

adb, appareil, cs3, sortie, *noms = sys.argv[1:]
PKG = "com.missax.tv.debug"
DELAI = 9 * 60
config = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "config.json")
os.makedirs(sortie, exist_ok=True)


def run(*a, timeout=60):
    try:
        return subprocess.run([adb, "-s", appareil, *a], capture_output=True, timeout=timeout).stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return ""


def hash_java(s):
    h = 0
    for c in s:
        h = (31 * h + ord(c)) & 0xFFFFFFFF
    return h - 2**32 if h >= 2**31 else h


def safe(s):  # même nom de fichier que Extensions.fileFor
    return re.sub(r"[^A-Za-z0-9._-]", "_", s)[:40] + "." + str(hash_java(s))


liste = json.load(open(config, encoding="utf-8"))["extensions"]
for n, e in enumerate(liste):
    nom = e["extension"]
    if noms and nom not in noms:
        continue
    ident = "%03d_%s" % (n, re.sub(r"[^A-Za-z0-9]", "_", nom))
    cible = os.path.join(sortie, ident + ".json")
    if os.path.exists(cible):
        continue
    base = {"id": ident, "extension": nom, "nom": e.get("nom"), "depot": e["depot"], "univers_config": e.get("univers", [])}
    fichier = os.path.join(cs3, safe(e["depot"]), safe(nom) + ".cs3")
    if not os.path.isfile(fichier):
        base["etat"] = "absente"
    else:
        run("shell", "am force-stop " + PKG)
        # Un plantage du test n'a pas à partir dans les statistiques de l'appli.
        run("shell", f"run-as {PKG} rm -f files/last_error files/banc/{ident}.json; logcat -c; mkdir -p /data/local/tmp/banc")
        run("push", fichier, "/data/local/tmp/banc/e.cs3", timeout=120)
        run("shell", "chmod 644 /data/local/tmp/banc/e.cs3; input keyevent KEYCODE_WAKEUP")
        run("shell", f"am start -n {PKG}/com.missax.banc.BancActivity --es id {ident} --es fichier /data/local/tmp/banc/e.cs3")
        t, r, etat = time.time(), {}, "delai"
        time.sleep(6)
        while time.time() - t < DELAI:
            try:
                r = json.loads(run("exec-out", "run-as", PKG, "cat", f"files/banc/{ident}.json") or "{}")
            except ValueError:
                pass
            if r.get("fini"):
                etat = "fini"
                break
            if not run("shell", "pidof " + PKG).strip():
                etat = "plante"
                break
            time.sleep(3)
        base.update(r)
        base["etat"] = etat
        log = run("logcat", "-d", timeout=120)
        open(os.path.join(sortie, ident + ".log"), "w", encoding="utf-8").write(log)
        base["fenetres"] = sorted(set(re.findall(r"PluginPopups: (?:Fenêtre|Panneau) d'extension.*?« (.*?) »", log)))
        base["renvois"] = sorted(set(re.findall(r"Ouverture refusée à une extension : (.*)", log)))
        if etat == "plante":
            err = run("exec-out", "run-as", PKG, "cat", "files/last_error")
            base["plantage"] = err[:600]
            run("shell", f"run-as {PKG} rm -f files/last_error")
    json.dump(base, open(cible, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    lus = [x for s in base.get("sources", []) for x in s.get("essais", []) if x.get("lu_ms", 0) >= 15000]
    print(time.strftime("%H:%M:%S"), ident, base["etat"], "titres", sum(s.get("accueil_titres", 0) for s in base.get("sources", [])),
          "lus", ",".join(x["genre"] for x in lus) or "-", "%d s" % (base.get("ms", 0) // 1000), flush=True)
run("shell", "am force-stop " + PKG)
