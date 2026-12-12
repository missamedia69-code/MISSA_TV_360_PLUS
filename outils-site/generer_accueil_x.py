# Usage : python outils-site/generer_accueil_x.py .   (depuis la racine du dépôt)
# Génère site/index.html (FR) et site/en/index.html (EN) de MISSA X TV, au look de l'appli.
# Modifier les textes ici puis relancer. (generer_accueil.py est l'ancienne page MISSA TV 360 PLUS.)
import sys, html
ROOT = sys.argv[1]
DL = "/api/dl?app=missax"
CHECK = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>'
DOWN = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3v12M6 10l6 6 6-6M5 20h14"/></svg>'
PLAY = '<svg class="fill" viewBox="0 0 24 24" aria-hidden="true"><path d="M8 5v14l11-7z"/></svg>'
SVG = {
 "grid": '<rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/>',
 "star": '<path d="M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z"/>',
 "tag": '<path d="M3 12V4a1 1 0 0 1 1-1h8l9 9-9 9z"/><circle cx="8" cy="8" r="1.5"/>',
 "down": '<path d="M12 3v12M6 10l6 6 6-6M5 20h14"/>',
 "help": '<circle cx="12" cy="12" r="9"/><path d="M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.6.3-1 .9-1 1.6V14M12 17.5v.01"/>',
 "tv": '<rect x="2" y="4" width="20" height="13" rx="2"/><path d="M8 21h8M12 17v4"/>',
 "box": '<rect x="3" y="9" width="18" height="7" rx="2"/><circle cx="7" cy="12.5" r="1"/><path d="M11 12.5h6"/>',
 "stick": '<rect x="2" y="9" width="14" height="6" rx="2"/><path d="M16 11h4v2h-4"/>',
 "tablet": '<rect x="4" y="2" width="16" height="20" rx="2"/><path d="M11 18h2"/>',
 "phone": '<rect x="7" y="2" width="10" height="20" rx="2"/><path d="M11 18h2"/>',
 "search": '<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>',
 "devices": '<rect x="2" y="4" width="14" height="10" rx="1.5"/><path d="M6 18h6M9 14v4"/><rect x="17" y="8" width="5" height="12" rx="1"/>',
 "music": '<path d="M9 18V5l11-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="17" cy="16" r="3"/>',
 "game": '<path d="M7 8h10a5 5 0 0 1 0 10c-1.6 0-2.4-1-3-2h-4c-.6 1-1.4 2-3 2A5 5 0 0 1 7 8z"/><path d="M8 11v4M6 13h4"/><circle cx="16" cy="12" r=".8"/><circle cx="17.5" cy="14.5" r=".8"/>',
 "globe": '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.5 2.6 3.8 5.6 3.8 9s-1.3 6.4-3.8 9c-2.5-2.6-3.8-5.6-3.8-9S9.5 5.6 12 3z"/>',
}
def svg(k, cls=""):
    c = f' class="{cls}"' if cls else ""
    return f'<svg{c} viewBox="0 0 24 24" aria-hidden="true">{SVG[k]}</svg>'

# Les 12 univers, dans l'ordre de la barre de l'appli : clé (= nom des captures), icône, FR, EN.
UNIS = [
 ("accueil", "home", "Accueil", "Home", "Le meilleur de chaque univers, réuni sur un seul écran.", "The best of every universe, on one screen."),
 ("films", "films", "Films", "Movies", "Les films à la une, rangés par catégorie et par source.", "Featured movies, sorted by category and source."),
 ("series", "series", "Séries", "Series", "Saisons et épisodes, avec reprise là où vous vous étiez arrêté.", "Seasons and episodes, resuming where you stopped."),
 ("docs-live", "documentaries", "Docs &amp; Live", "Docs &amp; Live", "Documentaires et chaînes d'information en direct.", "Documentaries and live news channels."),
 ("courts", "shorts", "Courts", "Shorts", "Courts-métrages et formats très courts.", "Short films and very short formats."),
 ("enfants", "kids", "Enfants", "Kids", "Dessins animés et séries jeunesse, dans un espace protégé par code parental.", "Cartoons and children's series, in a space protected by a parental PIN."),
 ("tv-direct", "live_tv", "TV Direct", "Live TV", "Plus de 11 000 chaînes, par pays et catégorie, à zapper à la télécommande.", "Over 11,000 channels by country and category, zapped with the remote."),
 ("sports", "sports", "Sports", "Sports", "Matchs en direct, scores en temps réel et programmes.", "Live matches, real-time scores and schedules."),
 ("musiques", "music", "Musiques", "Music", "Clips, nouveautés et playlists.", "Videos, new releases and playlists."),
 ("podcasts", "podcasts", "Podcasts", "Podcasts", "Des milliers d'émissions d'Afrique et du monde.", "Thousands of shows from Africa and the world."),
 ("radio", "radio", "Radio", "Radio", "RFI, Africa Radio, BBC Afrique et des radios du monde entier.", "RFI, Africa Radio, BBC Afrique and stations worldwide."),
 ("jeux", "games", "Jeux", "Games", "17 jeux d'arcade jouables à la télécommande, même hors connexion.", "17 arcade games played with the remote, even offline."),
]
UNI = {u[0]: u for u in UNIS}
HERO = ["accueil", "films", "series", "tv-direct", "sports", "radio", "jeux"]

L = {
 "fr": dict(
  lang="fr", b="", other="en/", other_hl="en", other_title="English version", other_label="EN", other_long="English version",
  title="MISSA X TV — Toute votre télé dans une seule appli",
  desc="MISSA X TV : films, séries, plus de 11 000 chaînes TV en direct, sports, musique, podcasts, radio et jeux, sur Android TV, box, tablette et téléphone. Pensée pour la télécommande. Essai gratuit 24 h.",
  canon="https://missatv.pages.dev/", skip="Aller au contenu", menu="Menu",
  nav=[("univers", "grid", "Univers"), ("fonctions", "star", "Fonctions"), ("tarifs", "tag", "Tarifs"), ("installer", "down", "Installer"), ("questions", "help", "Questions")],
  download="Télécharger",
  une="À la une · MISSA X TV 1.0.6",
  h1="Toute votre télé, dans une seule appli.",
  lead="Films, séries, plus de 11 000 chaînes en direct, sports, musique, podcasts, radio et jeux d'arcade. Rangés en univers clairs et pensés pour la télécommande.",
  chips=["Essai gratuit 24 h", "Sans carte bancaire", "Android 6 et plus"],
  dl="Télécharger l'APK", video_btn="Voir la vidéo",
  meta="Android TV, box, Fire TV, tablette et téléphone",
  warn="Votre appareil semble utiliser Android <span data-android-version></span> : l'application demande Android 6 ou plus récent et ne pourra pas s'installer.",
  hero_tabs="Écrans de l'appli", tv_alt="Sur la TV", phone_alt="Sur le téléphone",
  works="Fonctionne sur", devices=[("tv", "Android TV"), ("box", "Box Android"), ("stick", "Fire TV"), ("tablet", "Tablette"), ("phone", "Téléphone")],
  u_title="Douze univers, une seule barre", u_lead="Chaque contenu a sa place, comme les chaînes de votre télé. Choisissez un univers : voici son écran sur la TV et sur le téléphone.",
  f_title="Conçue pour votre salon", f_lead="Une application pensée pour le grand écran, qui reste simple sur tablette et téléphone.",
  rows=[("tv-direct", "Télécommande d'abord", "Tout se fait avec les flèches et OK.", ["Zapping rapide entre plus de 11 000 chaînes", "Retour revient toujours là où vous étiez", "Grands textes lisibles à 3 mètres"]),
        ("sports", "Le sport en direct", "Les matchs du moment, sans chercher.", ["Matchs en direct et à venir", "Scores mis à jour en temps réel", "Un direct se télécharge jusqu'à la fin de l'émission"]),
        ("enfants", "Un espace Enfants protégé", "Les plus jeunes restent dans leur univers.", ["Profil Enfant dédié", "Code parental pour en sortir", "Dessins animés et séries jeunesse"])],
  feats=[("search", "Recherche par univers", "Choisissez où chercher : films, séries, chaînes, radio ou jeux."),
         ("devices", "2 appareils par abonnement", "Votre télé et votre téléphone, avec un seul abonnement."),
         ("music", "Musique en continu", "Les clips s'enchaînent sans s'arrêter, avec titre et plein écran. Radios et podcasts en fond sonore."),
         ("game", "Jeux hors connexion", "17 jeux d'arcade, jouables à la télécommande."),
         ("tv", "Ajustée à votre écran", "L'appli détecte la taille de l'écran. Sur TV, réglez le cadre une fois pour ne rien voir coupé."),
         ("globe", "Français et anglais", "Une interface claire, dans la langue de votre choix.")],
  nums=[("11 000+", "chaînes TV en direct"), ("12", "univers"), ("17", "jeux d'arcade"), ("24 h", "d'essai gratuit")],
  v_title="MISSA X TV en 38 secondes", v_lead="Un tour rapide des univers, sur grand écran.",
  v_fallback='Votre navigateur ne lit pas cette vidéo. <a href="{b}assets/x/publicite.mp4">Télécharger la vidéo</a>.', v_play="Lire la vidéo",
  p_title="Essayez d'abord, abonnez-vous ensuite", p_lead="Un abonnement valable sur 2 appareils, payable par Mobile Money ou carte.",
  plans=[("Essai", "Pour découvrir l'application.", "Gratuit", "pendant 24 h", ["Toutes les fonctions", "Sans carte bancaire", "TV, box, tablette ou téléphone"], None),
         ("Mensuel", "De 1 à 9 mois, à votre rythme.", "1&nbsp;000", "FCFA / mois", ["2 appareils", "Mises à jour incluses", "Mobile Money ou carte"], None),
         ("Annuel", "12 mois pour le prix de 10.", "10&nbsp;000", "FCFA / an", ["2 appareils", "Mises à jour incluses", "Mobile Money ou carte"], "Le plus avantageux")],
  p_cta="Commencer l'essai",
  p_fine="Au-delà de 9 mois, c'est la formule annuelle qui s'applique. L'abonnement donne accès aux fonctions de l'application : il ne comprend aucun film, série ni chaîne.",
  i_title="Installée en quelques minutes", i_lead="Directement depuis ce site, sur tous les appareils Android.",
  steps=[("tv", "Android TV, box ou Fire TV", ["Installez l'application gratuite <strong>Downloader</strong> depuis la boutique de la TV.", "Dans Downloader, saisissez l'adresse <code id=\"site-url\">missatv.pages.dev</code>", "Sélectionnez <strong>Télécharger l'APK</strong> avec la télécommande.", "Autorisez Downloader à installer des applications inconnues, puis <strong>Installer</strong>."]),
         ("phone", "Téléphone ou tablette", ["Appuyez sur <strong>Télécharger l'APK</strong> depuis votre appareil.", "Ouvrez le fichier téléchargé.", "Si Android le demande, autorisez votre navigateur à <strong>installer des applications inconnues</strong>.", "Appuyez sur <strong>Installer</strong>. Si Play Protect affiche « Application inconnue », choisissez <strong>Plus de détails</strong> puis <strong>Installer quand même</strong>."])],
  fix_title="Un souci d'installation ou de mise à jour ?",
  fix=["<strong>Le téléchargement s'est arrêté avant la fin</strong> : le fichier doit peser environ <span data-apk-size>27 Mo</span>. Supprimez-le et téléchargez-le de nouveau depuis ce site, de préférence en Wi-Fi (pas par WhatsApp ou Bluetooth).",
       "<strong>Une copie reçue d'ailleurs est déjà installée</strong> : désinstallez-la, puis installez celle du site.",
       "<strong>Pas assez de place</strong> : gardez au moins 200 Mo libres.",
       "<strong>Téléphone Samsung</strong> : désactivez le <strong>Bloqueur automatique</strong> (Paramètres › Sécurité et confidentialité), installez, puis réactivez-le si vous voulez.",
       "<strong>Android 5 ou plus ancien</strong> : l'application demande Android 6 ou plus récent.",
       "<strong>L'icône a disparu de l'écran d'accueil de la TV</strong> : l'application est toujours installée. Ouvrez la liste de toutes les applications (ou Paramètres › Applications) pour la lancer : depuis la version 1.0.2, son icône revient d'elle-même.",
       "<strong>La mise à jour échoue</strong> : téléchargez la dernière version depuis ce site et installez-la par-dessus, sans désinstaller : votre code et votre abonnement sont gardés.",
       "<strong>Les bords de l'image sont coupés sur la TV</strong> : Paramètres › Ajuster l'écran, puis réduisez le cadre jusqu'à voir les 4 coins."],
  fix_more='Toujours bloqué ? <a href="contact.html">Écrivez-nous</a> avec une capture de l\'écran d\'erreur et le modèle de l\'appareil.',
  q_title="Questions fréquentes", q_lead='Une autre question ? <a href="contact.html">Contactez-nous</a>, nous répondons rapidement.',
  faq=[("Combien coûte l'application ?", "Vous l'essayez gratuitement pendant 24 heures. Ensuite, l'abonnement coûte 1 000 FCFA par mois (de 1 à 9 mois) ou 10 000 FCFA pour un an, pour 2 appareils, payable par Mobile Money ou carte."),
       ("Comment activer l'application ?", 'À la fin de l\'essai, l\'application affiche un code et, sur TV, un QR code. Scannez-le ou ouvrez <a href="activer/">missatv.pages.dev/activer</a>, choisissez la durée et payez : l\'application se débloque toute seule en quelques secondes.'),
       ("J'utilise MISSA TV 360 PLUS, que se passe-t-il ?", 'MISSA X TV est la nouvelle application. Elle s\'installe à côté de MISSA TV 360 PLUS, qui continue de fonctionner. Sur le même appareil, MISSA X TV reprend automatiquement votre code MISSA et votre abonnement en cours : rien à faire. Si vous l\'installez sur un autre appareil, <a href="contact.html">écrivez-nous</a> avec les deux codes pour y passer votre abonnement.'),
       ("Comment mettre à jour l'application ?", "L'application vérifie seule les nouvelles versions et propose de les installer, avec la liste des nouveautés. Vous pouvez aussi télécharger la dernière version depuis ce site et l'installer par-dessus : votre code, votre abonnement et vos réglages sont gardés."),
       ("Quels appareils sont compatibles ?", "Android TV, box Android, Fire TV, tablettes et téléphones sous Android 6 ou plus récent. Les télés Samsung (Tizen) et LG (webOS) ont besoin d'une box ou d'une clé Android TV."),
       ("D'où viennent les films et les séries ?", "MISSA X TV est un lecteur : il n'héberge aucun film, série ni chaîne. Il affiche des contenus diffusés publiquement par leurs éditeurs et ceux des sources que vous ajoutez, sous votre responsabilité. Radios, podcasts, musique et TV en direct fonctionnent tout de suite."),
       ("Android affiche « application inconnue », est-ce normal ?", "Oui : Android et Google Play Protect l'affichent pour toute application installée hors du Play Store. Choisissez « Plus de détails » puis « Installer quand même ». Téléchargez-la uniquement depuis ce site.")],
  final_t="Prêt à essayer MISSA X TV ?", final_p="24 heures gratuites, sans carte bancaire. Installée en quelques minutes.",
  foot_p="Toute votre télé dans une seule appli, pour Android TV, box, tablette et téléphone.",
  foot_nav=[("Produit", [("#univers", "Univers"), ("#fonctions", "Fonctions"), ("#tarifs", "Tarifs"), ("#video", "Vidéo")]),
            ("Aide", [("#installer", "Installer"), ("#questions", "Questions"), ("activer/", "Activer mon appareil"), ("contact.html", "Contact")]),
            ("Informations", [("mentions-legales.html", "Mentions légales"), ("confidentialite.html", "Confidentialité")])],
  rights="© 2026 MISSA Media. Tous droits réservés.",
 ),
 "en": dict(
  lang="en", b="../", other="../", other_hl="fr", other_title="Version française", other_label="FR", other_long="Version française",
  title="MISSA X TV — All your TV in one app",
  desc="MISSA X TV: movies, series, over 11,000 live TV channels, sports, music, podcasts, radio and games on Android TV, boxes, tablets and phones. Built for the remote. 24-hour free trial.",
  canon="https://missatv.pages.dev/en/", skip="Skip to content", menu="Menu",
  nav=[("univers", "grid", "Universes"), ("fonctions", "star", "Features"), ("tarifs", "tag", "Pricing"), ("installer", "down", "Install"), ("questions", "help", "FAQ")],
  download="Download",
  une="Featured · MISSA X TV 1.0.6",
  h1="All your TV, in one app.",
  lead="Movies, series, over 11,000 live channels, sports, music, podcasts, radio and arcade games. Sorted into clear universes and built for the remote.",
  chips=["24-hour free trial", "No bank card", "Android 6 and later"],
  dl="Download the APK", video_btn="Watch the video",
  meta="Android TV, boxes, Fire TV, tablets and phones",
  warn="Your device seems to run Android <span data-android-version></span>: the app needs Android 6 or later and cannot be installed.",
  hero_tabs="App screens", tv_alt="On TV", phone_alt="On a phone",
  works="Works on", devices=[("tv", "Android TV"), ("box", "Android box"), ("stick", "Fire TV"), ("tablet", "Tablet"), ("phone", "Phone")],
  u_title="Twelve universes, one bar", u_lead="Everything has its place, like the channels on your TV. Pick a universe: here is its screen on TV and on a phone.",
  f_title="Designed for your living room", f_lead="An app built for the big screen that stays simple on tablets and phones.",
  rows=[("tv-direct", "Remote first", "Everything works with the arrows and OK.", ["Fast zapping across over 11,000 channels", "Back always returns where you were", "Large text, readable from 3 metres"]),
        ("sports", "Live sports", "Today's matches, no searching.", ["Live and upcoming matches", "Scores updated in real time", "A downloaded live show records until it ends"]),
        ("enfants", "A protected Kids space", "Young ones stay in their universe.", ["Dedicated Kids profile", "Parental PIN to leave it", "Cartoons and children's series"])],
  feats=[("search", "Search by universe", "Choose where to search: movies, series, channels, radio or games."),
         ("devices", "2 devices per subscription", "Your TV and your phone, with one subscription."),
         ("music", "Non-stop music", "Music videos play one after another, with title and full screen. Radio and podcasts in the background."),
         ("game", "Offline games", "17 arcade games, played with the remote."),
         ("tv", "Fitted to your screen", "The app detects the screen size. On TV, set the frame once so nothing is cut off."),
         ("globe", "French and English", "A clear interface, in the language you choose.")],
  nums=[("11,000+", "live TV channels"), ("12", "universes"), ("17", "arcade games"), ("24 h", "free trial")],
  v_title="MISSA X TV in 38 seconds", v_lead="A quick tour of the universes, on the big screen.",
  v_fallback='Your browser cannot play this video. <a href="{b}assets/x/publicite.mp4">Download the video</a>.', v_play="Play the video",
  p_title="Try first, subscribe later", p_lead="One subscription for 2 devices, paid by Mobile Money or card.",
  plans=[("Trial", "To discover the app.", "Free", "for 24 hours", ["Every feature", "No bank card", "TV, box, tablet or phone"], None),
         ("Monthly", "1 to 9 months, at your pace.", "1,000", "FCFA / month", ["2 devices", "Updates included", "Mobile Money or card"], None),
         ("Yearly", "12 months for the price of 10.", "10,000", "FCFA / year", ["2 devices", "Updates included", "Mobile Money or card"], "Best value")],
  p_cta="Start the trial",
  p_fine="Beyond 9 months, the yearly plan applies. The subscription unlocks the app's features: it includes no movies, series or channels.",
  i_title="Installed in a few minutes", i_lead="Straight from this site, on every Android device.",
  steps=[("tv", "Android TV, box or Fire TV", ["Install the free <strong>Downloader</strong> app from the TV's store.", "In Downloader, enter the address <code id=\"site-url\">missatv.pages.dev/en</code>", "Select <strong>Download the APK</strong> with the remote.", "Allow Downloader to install unknown apps, then <strong>Install</strong>."]),
         ("phone", "Phone or tablet", ["Tap <strong>Download the APK</strong> on your device.", "Open the downloaded file.", "If Android asks, allow your browser to <strong>install unknown apps</strong>.", "Tap <strong>Install</strong>. If Play Protect says “Unknown app”, choose <strong>More details</strong> then <strong>Install anyway</strong>."])],
  fix_title="Trouble installing or updating?",
  fix=["<strong>The download stopped early</strong>: the file should weigh about <span data-apk-size>27 MB</span>. Delete it and download it again from this site, ideally over Wi-Fi (not via WhatsApp or Bluetooth).",
       "<strong>A copy from elsewhere is already installed</strong>: uninstall it, then install the one from this site.",
       "<strong>Not enough space</strong>: keep at least 200 MB free.",
       "<strong>Samsung phone</strong>: turn off <strong>Auto Blocker</strong> (Settings › Security and privacy), install, then turn it back on if you like.",
       "<strong>Android 5 or older</strong>: the app needs Android 6 or later.",
       "<strong>The icon vanished from the TV home screen</strong>: the app is still installed. Open the full list of apps (or Settings › Apps) to launch it: from version 1.0.2, its icon comes back by itself.",
       "<strong>The update fails</strong>: download the latest version from this site and install it over the old one, without uninstalling: your code and subscription are kept.",
       "<strong>The edges of the picture are cut off on the TV</strong>: Settings › Fit the screen, then make the frame smaller until you see all 4 corners."],
  fix_more='Still stuck? <a href="contact.html">Write to us</a> with a screenshot of the error and your device model.',
  q_title="Frequently asked questions", q_lead='Another question? <a href="contact.html">Contact us</a>, we answer quickly.',
  faq=[("How much does the app cost?", "You try it free for 24 hours. After that, the subscription costs 1,000 FCFA a month (1 to 9 months) or 10,000 FCFA a year, for 2 devices, paid by Mobile Money or card."),
       ("How do I activate the app?", 'When the trial ends, the app shows a code and, on TV, a QR code. Scan it or open <a href="../activer/">missatv.pages.dev/activer</a>, choose the length and pay: the app unlocks by itself within seconds.'),
       ("I use MISSA TV 360 PLUS, what happens?", 'MISSA X TV is the new app. It installs alongside MISSA TV 360 PLUS, which keeps working. On the same device, MISSA X TV automatically picks up your MISSA code and your current subscription: nothing to do. If you install it on another device, <a href="contact.html">write to us</a> with both codes to move your subscription.'),
       ("How do I update the app?", "The app checks for new versions by itself and offers to install them, with the list of what's new. You can also download the latest version from this site and install it over the old one: your code, subscription and settings are kept."),
       ("Which devices are supported?", "Android TV, Android boxes, Fire TV, tablets and phones running Android 6 or later. Samsung (Tizen) and LG (webOS) TVs need an Android TV box or stick."),
       ("Where do movies and series come from?", "MISSA X TV is a player: it hosts no movies, series or channels. It shows content published openly by its owners and content from sources you add, at your own responsibility. Radio, podcasts, music and live TV work straight away."),
       ("Android says “unknown app”, is that normal?", "Yes: Android and Google Play Protect show it for any app installed outside the Play Store. Choose “More details” then “Install anyway”. Only download it from this site.")],
  final_t="Ready to try MISSA X TV?", final_p="24 hours free, no bank card. Installed in a few minutes.",
  foot_p="All your TV in one app, for Android TV, boxes, tablets and phones.",
  foot_nav=[("Product", [("#univers", "Universes"), ("#fonctions", "Features"), ("#tarifs", "Pricing"), ("#video", "Video")]),
            ("Help", [("#installer", "Install"), ("#questions", "FAQ"), ("../activer/", "Activate my device"), ("contact.html", "Contact")]),
            ("Information", [("legal-notice.html", "Legal notice"), ("privacy.html", "Privacy")])],
  rights="© 2026 MISSA Media. All rights reserved.",
 ),
}

def esc(s):
    return html.escape(html.unescape(s), quote=True)

def uname(k, t):
    u = UNI[k]
    return u[2] if t["lang"] == "fr" else u[3]

def udesc(k, t):
    u = UNI[k]
    return u[4] if t["lang"] == "fr" else u[5]

def devices_pair(t, k, eager=False, cls=""):
    """TV + téléphone montrant le même univers."""
    b = t["b"]
    name = html.unescape(uname(k, t))
    load = 'fetchpriority="high"' if eager else 'loading="lazy"'
    return (f'<div class="pair{cls}">'
            f'<div class="tv"><img src="{b}assets/x/ecrans/{k}.webp" alt="{esc(t["tv_alt"] + " : " + name)}" width="1280" height="720" {load}></div>'
            f'<div class="phone"><img src="{b}assets/x/ecrans/tel-{k}.webp" alt="{esc(t["phone_alt"] + " : " + name)}" width="450" height="956" loading="lazy"></div>'
            f'</div>')

def page(t):
    b = t["b"]
    o = []
    a = o.append
    a(f'''<!DOCTYPE html>
<html lang="{t["lang"]}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{t["title"]}</title>
  <meta name="description" content="{t["desc"]}">
  <meta name="theme-color" content="#0b0f17">
  <meta name="color-scheme" content="dark">
  <link rel="canonical" href="{t["canon"]}">
  <link rel="alternate" hreflang="fr" href="https://missatv.pages.dev/">
  <link rel="alternate" hreflang="en" href="https://missatv.pages.dev/en/">
  <meta property="og:title" content="MISSA X TV">
  <meta property="og:description" content="{t["desc"]}">
  <meta property="og:type" content="website">
  <meta property="og:image" content="https://missatv.pages.dev/assets/x/ecrans/accueil.webp">
  <meta property="og:video" content="https://missatv.pages.dev/assets/x/publicite.mp4">
  <meta name="twitter:card" content="summary_large_image">
  <link rel="icon" type="image/png" href="{b}assets/favicon.png">
  <link rel="apple-touch-icon" href="{b}assets/apple-touch-icon.png">
  <link rel="preload" as="image" href="{b}assets/x/ecrans/accueil.webp">
  <link rel="stylesheet" href="{b}accueil.css">
  <script>document.documentElement.classList.add("js");</script>
  <script type="application/ld+json">{{"@context":"https://schema.org","@type":"SoftwareApplication","name":"MISSA X TV","operatingSystem":"Android 6+","applicationCategory":"EntertainmentApplication","offers":{{"@type":"Offer","price":"1000","priceCurrency":"XOF"}}}}</script>
</head>
<body>
<a class="skip" href="#contenu">{t["skip"]}</a>

<header class="bar" data-bar>
  <div class="wrap">
    <a class="logo" href="./" aria-label="MISSA X TV"><img src="{b}assets/x/logo-missax-480.webp" alt="MISSA X TV" width="108" height="48"></a>
    <nav class="menu" aria-label="{t["menu"]}">
''')
    for anchor, ic, lab in t["nav"]:
        a(f'      <a href="#{anchor}" data-spy="{anchor}">{svg(ic)}<span>{lab}</span></a>\n')
    a(f'''      <span class="ink" aria-hidden="true"></span>
    </nav>
    <div class="bar-end">
      <a class="lang" href="{t["other"]}" hreflang="{t["other_hl"]}" title="{t["other_title"]}">{t["other_label"]}</a>
      <a class="btn btn-y btn-sm" href="{DL}" data-apk>{DOWN}{t["download"]}</a>
    </div>
  </div>
</header>

<main id="contenu">
  <section class="hero" data-hero>
    <div class="ambient" aria-hidden="true"><img src="{b}assets/x/ecrans/accueil-mini.webp" alt="" width="480" height="270" data-ambient></div>
    <div class="wrap hero-grid">
      <div class="hero-text">
        <p class="une">{t["une"]}</p>
        <h1>{t["h1"]}</h1>
        <ul class="chips">{"".join(f"<li>{c}</li>" for c in t["chips"])}</ul>
        <p class="lead">{t["lead"]}</p>
        <div class="cta">
          <a class="btn btn-y btn-lg" id="download-btn" href="{DL}">{PLAY}{t["dl"]}</a>
          <a class="btn btn-text btn-lg" href="#video">{t["video_btn"]}</a>
        </div>
        <p class="meta" id="release-meta" aria-live="polite">{t["meta"]}</p>
        <p class="warn-old" data-android-warn hidden>{t["warn"]}</p>
      </div>
      <div class="hero-stage">
        <div class="pair pair-hero" data-hero-screens>
          <div class="tv"><div class="screen">
''')
    for i, k in enumerate(HERO):
        load = 'fetchpriority="high"' if i == 0 else 'loading="lazy"'
        a(f'            <img class="{"on" if i == 0 else ""}" src="{b}assets/x/ecrans/{k}.webp" alt="{esc(t["tv_alt"] + " : " + html.unescape(uname(k, t)))}" width="1280" height="720" {load}>\n')
    a('          </div></div>\n          <div class="phone"><div class="screen">\n')
    for i, k in enumerate(HERO):
        a(f'            <img class="{"on" if i == 0 else ""}" src="{b}assets/x/ecrans/tel-{k}.webp" alt="{esc(t["phone_alt"] + " : " + html.unescape(uname(k, t)))}" width="450" height="956" loading="lazy">\n')
    a(f'''          </div></div>
        </div>
      </div>
    </div>
    <div class="wrap">
      <div class="unibar unibar-hero" role="group" aria-label="{t["hero_tabs"]}" data-hero-tabs>
''')
    for i, k in enumerate(HERO):
        u = UNI[k]
        a(f'        <button type="button" class="{"on" if i == 0 else ""}" data-go="{i}" data-key="{k}" aria-pressed="{"true" if i == 0 else "false"}"><img src="{b}assets/x/univers/{u[1]}.webp" alt="" width="40" height="40"><span>{uname(k, t)}</span><i aria-hidden="true"></i></button>\n')
    a(f'''      </div>
    </div>
  </section>

  <section class="works" aria-label="{t["works"]}">
    <div class="wrap">
      <p>{t["works"]} :</p>
      <ul>{"".join(f"<li>{svg(ic)}<span>{lab}</span></li>" for ic, lab in t["devices"])}</ul>
    </div>
  </section>

  <section class="sec" id="univers">
    <div class="wrap">
      <div class="head"><h2>{t["u_title"]}</h2><p>{t["u_lead"]}</p></div>
      <div class="unibar unibar-full" role="group" aria-label="{t["nav"][0][2]}">
''')
    for i, (k, ic, fr, en, dfr, den) in enumerate(UNIS):
        sel = k == "films"
        name = fr if t["lang"] == "fr" else en
        desc = dfr if t["lang"] == "fr" else den
        a(f'        <button type="button" class="{"on" if sel else ""}" data-uni="{k}" data-name="{esc(name)}" data-desc="{esc(desc)}" aria-pressed="{"true" if sel else "false"}"><img src="{b}assets/x/univers/{ic}.webp" alt="" width="40" height="40" loading="lazy"><span>{name}</span><i aria-hidden="true"></i></button>\n')
    a(f'''        <span class="ink" aria-hidden="true"></span>
      </div>
      <div class="show" data-viewer>
        {devices_pair(t, "films")}
        <div class="show-cap"><h3 data-viewer-name>{uname("films", t)}</h3><p data-viewer-desc>{udesc("films", t)}</p></div>
      </div>
    </div>
  </section>

  <section class="sec" id="fonctions">
    <div class="wrap">
      <div class="head"><h2>{t["f_title"]}</h2><p>{t["f_lead"]}</p></div>
''')
    for i, (k, h, sub, items) in enumerate(t["rows"]):
        a(f'''      <div class="row{" flip" if i % 2 else ""}">
        <div class="row-text">
          <h3>{h}</h3>
          <p class="sub">{sub}</p>
          <ul>{"".join(f"<li>{CHECK}{x}</li>" for x in items)}</ul>
        </div>
        {devices_pair(t, k)}
      </div>
''')
    a('      <div class="feats">\n')
    for ic, h, p in t["feats"]:
        a(f'        <article class="feat"><div class="ico">{svg(ic)}</div><div><h3>{h}</h3><p>{p}</p></div></article>\n')
    a('      </div>\n      <ul class="nums">\n')
    for n, lab in t["nums"]:
        a(f'        <li><b>{n}</b><span>{lab}</span></li>\n')
    a(f'''      </ul>
    </div>
  </section>

  <section class="sec" id="video">
    <div class="wrap">
      <div class="head"><h2>{t["v_title"]}</h2><p>{t["v_lead"]}</p></div>
      <div class="video" data-video>
        <video preload="none" playsinline poster="{b}assets/x/publicite.webp" width="1920" height="1080">
          <source src="{b}assets/x/publicite.mp4" type="video/mp4">
          <p>{t["v_fallback"].format(b=b)}</p>
        </video>
        <button type="button" class="play" data-play aria-label="{t["v_play"]}">{PLAY}</button>
      </div>
    </div>
  </section>

  <section class="sec" id="tarifs">
    <div class="wrap">
      <div class="head"><h2>{t["p_title"]}</h2><p>{t["p_lead"]}</p></div>
      <div class="plans">
''')
    for name, desc, amount, per, items, badge in t["plans"]:
        best = badge is not None
        bd = f'<p class="badge">{badge}</p>' if best else ""
        a(f'''        <article class="plan{" best" if best else ""}">{bd}
          <h3>{name}</h3><p class="pdesc">{desc}</p>
          <p class="price"><b>{amount}</b><span>{per}</span></p>
          <a class="btn {"btn-y" if best else "btn-line"}" href="{DL}" data-apk>{t["p_cta"]}</a>
          <ul>{"".join(f"<li>{CHECK}{x}</li>" for x in items)}</ul>
        </article>
''')
    a(f'''      </div>
      <p class="note">{t["p_fine"]}</p>
    </div>
  </section>

  <section class="sec" id="installer">
    <div class="wrap">
      <div class="head"><h2>{t["i_title"]}</h2><p>{t["i_lead"]}</p></div>
      <div class="steps">
''')
    for ic, h, items in t["steps"]:
        a(f'        <article class="step"><h3><span class="ico">{svg(ic)}</span>{h}</h3><ol>{"".join(f"<li>{x}</li>" for x in items)}</ol></article>\n')
    a(f'''      </div>
      <details class="fix" id="depannage">
        <summary>{t["fix_title"]}</summary>
        <ul>
{"".join(f"          <li>{x}</li>{chr(10)}" for x in t["fix"])}        </ul>
        <p class="more">{t["fix_more"]}</p>
      </details>
      <p class="warn-old" data-android-warn hidden>{t["warn"]}</p>
      <div class="cta"><a class="btn btn-y btn-lg" id="download-btn-2" href="{DL}">{DOWN}{t["dl"]}</a></div>
    </div>
  </section>

  <section class="sec" id="questions">
    <div class="wrap faq-wrap">
      <div class="head"><h2>{t["q_title"]}</h2><p>{t["q_lead"]}</p></div>
      <div class="faq">
''')
    for q, r in t["faq"]:
        a(f'        <details><summary>{q}</summary><p>{r}</p></details>\n')
    a(f'''      </div>
    </div>
  </section>

  <section class="final">
    <div class="wrap">
      <div class="final-box">
        <div><h2>{t["final_t"]}</h2><p>{t["final_p"]}</p></div>
        <a class="btn btn-dark btn-lg" href="{DL}" data-apk>{DOWN}{t["dl"]}</a>
      </div>
    </div>
  </section>
</main>

<footer class="foot">
  <div class="wrap">
    <div class="foot-top">
      <div class="foot-about">
        <img src="{b}assets/x/logo-missax-480.webp" alt="MISSA X TV" width="126" height="56" loading="lazy">
        <p>{t["foot_p"]}</p>
      </div>
''')
    for h, links in t["foot_nav"]:
        a(f'      <nav aria-label="{h}"><h2>{h}</h2>' + "".join(f'<a href="{u}">{l}</a>' for u, l in links) + '</nav>\n')
    a(f'''    </div>
    <div class="foot-bottom">
      <p>{t["rights"]}</p>
      <a class="lang" href="{t["other"]}" hreflang="{t["other_hl"]}">{t["other_long"]}</a>
    </div>
  </div>
</footer>

<script src="{b}app.js" defer></script>
<script src="{b}accueil.js" defer></script>
<script src="{b}mesure.js" defer></script>
</body>
</html>
''')
    return "".join(o)

for k, path in (("fr", "/site/index.html"), ("en", "/site/en/index.html")):
    with open(ROOT + path, "w", encoding="utf-8", newline="\n") as f:
        f.write(page(L[k]))
print("ok")
