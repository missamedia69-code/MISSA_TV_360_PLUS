#!/usr/bin/env python3
"""
Remplace tv/chaines.m3u par la playlist complète du projet iptv-org, organisée pour
l'univers TV en direct.

Source : https://iptv-org.github.io/iptv/index.m3u (toutes les chaînes publiques).
Pour chaque chaîne :
  - tvg-country : pays de la chaîne (suffixe de son tvg-id, ex. CRTV.cm -> CM), sinon le
    premier pays où iptv-org la range (index.country.m3u) ;
  - group-title : catégories traduites en français (plusieurs séparées par « ; ») ;
  - tvg-quality : HD (720p et plus) ou SD (400p à 719p), d'après la résolution annoncée ;
  - nom : sans les mentions « (720p) », « [Geo-blocked] », « [Not 24/7] ».
Les en-têtes (http-referrer, http-user-agent, #EXTVLCOPT) sont gardés.

Tri : Cameroun et Afrique francophone d'abord, puis les autres pays par nom français,
puis « International » ; dans chaque pays, par catégorie puis par nom.

Usage : python3 tv/outils/importer_iptv_org.py
ATTENTION : écrase entièrement tv/chaines.m3u (les ajouts manuels sont perdus).
"""
import json
import re
import sys
import unicodedata
import urllib.request
from pathlib import Path

BASE = "https://iptv-org.github.io"
SORTIE = Path(__file__).resolve().parents[1] / "chaines.m3u"

# Ordre de tête : Cameroun, puis Afrique francophone, puis Haïti et Maghreb.
PRIORITE = ["CM", "CI", "SN", "CD", "CG", "GA", "BJ", "TG", "BF", "ML", "GN", "NE", "TD",
            "CF", "GQ", "BI", "RW", "DJ", "KM", "MG", "MR", "HT", "MA", "DZ", "TN", "FR",
            "BE", "CH", "CA"]

CATEGORIES = {
    "General": "Généraliste", "News": "Actualités", "Entertainment": "Divertissement",
    "Religious": "Religion", "Music": "Musique", "Movies": "Films", "Sports": "Sport",
    "Series": "Séries", "Kids": "Jeunesse", "Documentary": "Documentaires",
    "Legislative": "Institutions", "Education": "Éducation", "Culture": "Culture",
    "Comedy": "Humour", "Lifestyle": "Art de vivre", "Animation": "Animation",
    "Shop": "Téléachat", "Business": "Économie", "Outdoor": "Nature", "Travel": "Voyage",
    "Classic": "Classiques", "Cooking": "Cuisine", "Family": "Famille", "Auto": "Auto",
    "Weather": "Météo", "Science": "Sciences", "Public": "Service public",
    "Relax": "Détente", "Interactive": "Interactif", "XXX": "Adultes",
    "Undefined": "Autres",
}

PAYS_FR = {
    "CM": "Cameroun", "CI": "Côte d'Ivoire", "SN": "Sénégal", "CD": "RD Congo",
    "CG": "Congo", "GA": "Gabon", "BJ": "Bénin", "TG": "Togo", "BF": "Burkina Faso",
    "ML": "Mali", "GN": "Guinée", "NE": "Niger", "TD": "Tchad", "CF": "Centrafrique",
    "GQ": "Guinée équatoriale", "BI": "Burundi", "RW": "Rwanda", "DJ": "Djibouti",
    "KM": "Comores", "MG": "Madagascar", "MR": "Mauritanie", "HT": "Haïti", "MA": "Maroc",
    "DZ": "Algérie", "TN": "Tunisie", "FR": "France", "BE": "Belgique", "CH": "Suisse",
    "CA": "Canada", "US": "États-Unis", "UK": "Royaume-Uni", "GB": "Royaume-Uni",
    "DE": "Allemagne", "ES": "Espagne", "IT": "Italie", "NL": "Pays-Bas", "PT": "Portugal",
    "AL": "Albanie", "AD": "Andorre", "AG": "Antigua-et-Barbuda", "AR": "Argentine",
    "AM": "Arménie", "AU": "Australie", "AT": "Autriche", "AZ": "Azerbaïdjan",
    "BH": "Bahreïn", "BB": "Barbade", "BY": "Biélorussie", "BO": "Bolivie",
    "BA": "Bosnie-Herzégovine", "BR": "Brésil", "VG": "Îles Vierges britanniques",
    "BG": "Bulgarie", "KH": "Cambodge", "CV": "Cap-Vert", "CL": "Chili", "CN": "Chine",
    "CO": "Colombie", "HR": "Croatie", "CW": "Curaçao", "CY": "Chypre", "CZ": "Tchéquie",
    "DK": "Danemark", "DO": "République dominicaine", "EC": "Équateur", "EG": "Égypte",
    "ER": "Érythrée", "EE": "Estonie", "ET": "Éthiopie", "FI": "Finlande",
    "GF": "Guyane", "PF": "Polynésie française", "GM": "Gambie", "GE": "Géorgie",
    "GR": "Grèce", "GT": "Guatemala", "HK": "Hong Kong", "HU": "Hongrie", "IS": "Islande",
    "IN": "Inde", "ID": "Indonésie", "IQ": "Irak", "IE": "Irlande", "IL": "Israël",
    "JM": "Jamaïque", "JP": "Japon", "JO": "Jordanie", "KG": "Kirghizistan",
    "KW": "Koweït", "LV": "Lettonie", "LB": "Liban", "LY": "Libye", "LT": "Lituanie",
    "MY": "Malaisie", "MT": "Malte", "MX": "Mexique", "MN": "Mongolie",
    "ME": "Monténégro", "NA": "Namibie", "NP": "Népal", "NC": "Nouvelle-Calédonie",
    "NZ": "Nouvelle-Zélande", "KP": "Corée du Nord", "MK": "Macédoine du Nord",
    "NO": "Norvège", "PS": "Palestine", "PG": "Papouasie-Nouvelle-Guinée", "PE": "Pérou",
    "PL": "Pologne", "PR": "Porto Rico", "RO": "Roumanie", "RU": "Russie",
    "KN": "Saint-Christophe-et-Niévès", "LC": "Sainte-Lucie",
    "VC": "Saint-Vincent-et-les-Grenadines", "SM": "Saint-Marin", "SA": "Arabie saoudite",
    "RS": "Serbie", "SG": "Singapour", "SK": "Slovaquie", "SI": "Slovénie", "SO": "Somalie",
    "ZA": "Afrique du Sud", "KR": "Corée du Sud", "SD": "Soudan", "SE": "Suède",
    "SY": "Syrie", "TW": "Taïwan", "TJ": "Tadjikistan", "TZ": "Tanzanie",
    "TH": "Thaïlande", "TT": "Trinité-et-Tobago", "TR": "Turquie", "TM": "Turkménistan",
    "UG": "Ouganda", "AE": "Émirats arabes unis", "UZ": "Ouzbékistan", "VA": "Vatican",
    "VN": "Viêt Nam", "EH": "Sahara occidental", "YE": "Yémen", "SX": "Saint-Martin",
    "BQ": "Bonaire", "MO": "Macao", "MV": "Maldives", "MM": "Birmanie", "KZ": "Kazakhstan",
    "XK": "Kosovo", "LA": "Laos", "MD": "Moldavie", "WS": "Samoa", "SL": "Sierra Leone",
    "LK": "Sri Lanka", "SR": "Suriname", "UA": "Ukraine", "UY": "Uruguay",
    "VE": "Venezuela", "ZW": "Zimbabwe", "AO": "Angola", "MZ": "Mozambique",
    "NG": "Nigeria", "GH": "Ghana", "KE": "Kenya", "BZ": "Belize", "BN": "Brunei",
    "CR": "Costa Rica", "CU": "Cuba", "SV": "Salvador", "GU": "Guam", "GY": "Guyana",
    "HN": "Honduras", "IR": "Iran", "LU": "Luxembourg", "MQ": "Martinique",
    "GP": "Guadeloupe", "MC": "Monaco", "NI": "Nicaragua", "OM": "Oman", "PK": "Pakistan",
    "PA": "Panama", "PY": "Paraguay", "PH": "Philippines", "QA": "Qatar", "BS": "Bahamas",
    "BD": "Bangladesh", "AF": "Afghanistan", "AW": "Aruba",
}


def lire(url):
    req = urllib.request.Request(url, headers={"User-Agent": "missatv-outils"})
    with urllib.request.urlopen(req, timeout=120) as r:
        return r.read().decode("utf-8", "replace")


def entrees(texte):
    """Rend (ligne EXTINF, lignes d'options, url) pour chaque chaîne."""
    extinf, options = None, []
    for l in (x.strip() for x in texte.splitlines()):
        if l.startswith("#EXTINF"):
            extinf, options = l, []
        elif l.startswith("#EXTVLCOPT") and extinf:
            options.append(l)
        elif l and not l.startswith("#") and extinf:
            yield extinf, options, l
            extinf, options = None, []


def attribut(extinf, nom):
    m = re.search(r'%s="([^"]*)"' % re.escape(nom), extinf)
    return m.group(1) if m else ""


def cle_tri(texte):
    t = unicodedata.normalize("NFKD", texte.casefold())
    return "".join(c for c in t if not unicodedata.combining(c))


def main():
    index = lire(BASE + "/iptv/index.m3u")
    par_pays = lire(BASE + "/iptv/index.country.m3u")
    pays = json.loads(lire(BASE + "/api/countries.json"))
    code_de = {p["name"]: p["code"] for p in pays}
    nom_de = {p["code"]: p["name"] for p in pays}

    pays_url = {}
    for extinf, _, url in entrees(par_pays):
        code = code_de.get(attribut(extinf, "group-title"))
        if code:
            pays_url.setdefault(url, code)

    chaines, vues = [], set()
    for extinf, options, url in entrees(index):
        if url in vues or not url.lower().startswith(("http://", "https://")):
            continue
        vues.add(url)
        tid = attribut(extinf, "tvg-id")
        m = re.search(r"\.([a-z]{2})(?:@|$)", tid)
        code = m.group(1).upper() if m else pays_url.get(url, "")
        if code == "UK":
            code = "GB"
        nom_brut = extinf.rsplit(",", 1)[-1]
        qualite = ""
        r = re.search(r"\((\d{3,4})p\)", nom_brut)
        if r:
            h = int(r.group(1))
            qualite = "HD" if h >= 720 else ("SD" if h >= 400 else "")
        nom = re.sub(r"\s*\(\d{3,4}[pi]\)", "", nom_brut)
        nom = re.sub(r"\s*\[[^\]]*\]", "", nom).strip() or tid or "Chaîne"
        groupes = []
        for g in attribut(extinf, "group-title").split(";"):
            g = CATEGORIES.get(g.strip(), g.strip())
            if g and g not in groupes:
                groupes.append(g)
        if len(groupes) > 1 and "Autres" in groupes:
            groupes.remove("Autres")
        groupes = groupes or ["Autres"]
        attrs = ['tvg-id="%s"' % tid, 'tvg-logo="%s"' % attribut(extinf, "tvg-logo")]
        if code:
            attrs.append('tvg-country="%s"' % code)
        if qualite:
            attrs.append('tvg-quality="%s"' % qualite)
        attrs.append('group-title="%s"' % ";".join(groupes))
        for opt in ("http-referrer", "http-user-agent"):
            v = attribut(extinf, opt)
            if v:
                attrs.append('%s="%s"' % (opt, v))
        bloc = "\n".join(["#EXTINF:-1 %s,%s" % (" ".join(attrs), nom)] + options + [url])
        chaines.append((code, groupes[0], nom, bloc))

    def nom_pays(code):
        return PAYS_FR.get(code) or nom_de.get(code) or "International"

    def ordre(c):
        code = c[0]
        if code in PRIORITE:
            rang = (0, PRIORITE.index(code), "")
        elif code:
            rang = (1, 0, cle_tri(nom_pays(code)))
        else:
            rang = (2, 0, "")
        return rang + (c[1] == "Autres", cle_tri(c[1]), cle_tri(c[2]))

    chaines.sort(key=ordre)
    lignes = [
        '#EXTM3U x-tvg-url="https://epg.kanya.io/us/guide.xml.gz"',
        "# MISSA TV 360 PLUS — liste des chaînes de l'univers TV en direct.",
        "# Source : playlist publique iptv-org (https://iptv-org.github.io/iptv/index.m3u),",
        "# importée par tv/outils/importer_iptv_org.py.",
        "# Triée par pays (Cameroun et Afrique francophone d'abord), puis catégorie, puis nom.",
        "# tvg-quality : HD (720p et plus) ou SD (400p à 719p), d'après la résolution annoncée.",
    ]
    courant = None
    for code, _, _, bloc in chaines:
        if code != courant:
            courant = code
            lignes.append("# --- %s ---" % ("%s (%s)" % (nom_pays(code), code) if code else "International"))
        lignes.append(bloc)
    SORTIE.write_text("\n".join(lignes) + "\n", encoding="utf-8")
    n_pays = len({c[0] for c in chaines if c[0]})
    print("%d chaînes, %d pays, écrites dans %s" % (len(chaines), n_pays, SORTIE), file=sys.stderr)


if __name__ == "__main__":
    main()
