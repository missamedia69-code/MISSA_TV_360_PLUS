"""Génère site/index.html (FR) et site/en/index.html (EN) de la refonte MISSA X TV."""
import html

ROOT = "/home/user/MISSA_TV_360_PLUS/site/"

# Captures réelles (Android TV) : clé, fichier, légende FR, légende EN
SHOTS = [
    ("accueil", "accueil", "Accueil : la une et les rangées de chaque univers", "Home: featured titles and rows from every universe"),
    ("tv-direct", "tv-direct", "TV Direct : plus de 11 000 chaînes, par pays et catégorie", "Live TV: over 11,000 channels by country and category"),
    ("sports", "sports", "Sports : matchs en direct et scores en temps réel", "Sports: live matches and real-time scores"),
    ("films", "films", "Films et séries : à la une, catégories, sources et tri", "Movies and series: featured, categories, sources and sorting"),
    ("docs-live", "docs-live", "Docs & Live : chaînes d'info et documentaires en direct", "Docs & Live: live news channels and documentaries"),
    ("enfants", "enfants", "Enfants : dessins animés et séries jeunesse", "Kids: cartoons and children's series"),
    ("musiques", "musiques", "Musiques : clips et nouveautés", "Music: videos and new releases"),
    ("podcasts", "podcasts", "Podcasts : émissions d'Afrique et du monde", "Podcasts: shows from Africa and the world"),
    ("radio", "radio", "Radio : RFI, Africa Radio, BBC Afrique et le monde entier", "Radio: RFI, Africa Radio, BBC Afrique and the whole world"),
    ("jeux", "jeux", "Jeux : arcade Neo Geo à la télécommande", "Games: Neo Geo arcade with the remote"),
]
HERO = ["accueil", "tv-direct", "sports", "films", "radio", "jeux"]

# Univers : icône de l'appli, capture associée, nom et description FR / EN
UNIS = [
    ("films", "films", "Films", "Les films à la une, triés par catégorie", "Movies", "Featured movies, sorted by category"),
    ("series", "films", "Séries", "Saisons et épisodes, reprise là où vous étiez", "Series", "Seasons and episodes, resume where you left off"),
    ("documentaries", "docs-live", "Docs & Live", "Documentaires et chaînes d'info en direct", "Docs & Live", "Documentaries and live news channels"),
    ("shorts", "accueil", "Courts", "Courts-métrages et vidéos courtes", "Shorts", "Short films and short videos"),
    ("kids", "enfants", "Enfants", "Un espace protégé par code parental", "Kids", "A space protected by a parental PIN"),
    ("live_tv", "tv-direct", "TV Direct", "Plus de 11 000 chaînes, zapping à la télécommande", "Live TV", "Over 11,000 channels, zap with the remote"),
    ("sports", "sports", "Sports", "Matchs en direct, scores et programmes", "Sports", "Live matches, scores and schedules"),
    ("music", "musiques", "Musiques", "Clips, nouveautés et playlists", "Music", "Videos, new releases and playlists"),
    ("podcasts", "podcasts", "Podcasts", "Des milliers d'émissions à écouter", "Podcasts", "Thousands of shows to listen to"),
    ("radio", "radio", "Radio", "Les radios d'Afrique et du monde", "Radio", "Radio stations from Africa and the world"),
    ("games", "jeux", "Jeux", "17 jeux d'arcade, jouables hors connexion", "Games", "17 arcade games, playable offline"),
    ("home", "accueil", "Accueil", "Le meilleur de chaque univers, au même endroit", "Home", "The best of every universe in one place"),
]

ICONS = {
    "remote": '<path d="M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z"/><circle cx="12" cy="8" r="2.5"/><path d="M10 14h4M10 17h4"/>',
    "search": '<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>',
    "shield": '<path d="M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z"/><path d="M9 12l2 2 4-4"/>',
    "rec": '<rect x="3" y="6" width="18" height="12" rx="2"/><circle cx="12" cy="12" r="3"/>',
    "devices": '<rect x="2" y="4" width="14" height="10" rx="1.5"/><path d="M6 18h6M9 14v4"/><rect x="17" y="8" width="5" height="12" rx="1"/>',
    "fr": '<path d="M4 5h16v11H8l-4 4z"/><path d="M8 9h8M8 12h5"/>',
}

T = {
    "fr": dict(
        lang="fr", base="", other="en/", other_lang="en", other_label="EN", other_title="English version",
        title="MISSA X TV — Toute votre télé dans une seule appli",
        desc="MISSA X TV : films, séries, plus de 11 000 chaînes TV en direct, sports, musique, podcasts, radio et jeux, sur Android TV, box, tablette et téléphone. Pensée pour la télécommande. Essai gratuit 24 h.",
        skip="Aller au contenu",
        menu=[("univers", "Univers"), ("apercu", "Aperçu"), ("video", "Vidéo"), ("tarifs", "Tarifs"), ("installer", "Installer"), ("questions", "Questions")],
        dl="Télécharger", dl_apk="Télécharger l'APK", how="Comment l'installer", watch="Voir la vidéo",
        tags=["Nouvelle application", "Essai gratuit 24 h"],
        h1='Toute votre télé,<br><em>dans une seule appli.</em>',
        lead="Films, séries, plus de 11 000 chaînes en direct, sports, musique, podcasts, radio et jeux d'arcade. Rangés en univers clairs, pensés pour la télécommande.",
        meta="Android 6 et plus · Android TV, box, tablette et téléphone",
        warn="Votre appareil semble utiliser Android <span data-android-version></span> : l'application demande Android 6 ou plus récent et ne pourra pas s'installer.",
        nums=[("11 000+", "chaînes TV en direct"), ("12", "univers"), ("17", "jeux d'arcade"), ("2", "appareils par abonnement")],
        u_kick="Univers", u_h="Tout est rangé, rien à chercher",
        u_p="Chaque univers a sa place dans la barre, comme sur votre télé. Touchez-en un pour voir l'écran.",
        a_kick="Aperçu", a_h="Les vrais écrans de l'application",
        a_p="Captures prises sur Android TV avec la version publiée. Choisissez un écran.",
        a_note="Captures réelles de MISSA X TV sur Android TV (1920×1080).",
        v_kick="Vidéo", v_h="MISSA X TV en 35 secondes", v_p="Un tour rapide des univers, sur grand écran.",
        v_fallback='Votre navigateur ne lit pas cette vidéo. <a href="assets/x/publicite.mp4">Télécharger la vidéo</a>.',
        f_kick="Pourquoi MISSA X TV", f_h="Pensée pour votre salon",
        feats=[
            ("remote", "Télécommande d'abord", "Tout se fait avec les flèches et OK. Retour revient toujours là où vous étiez."),
            ("search", "Recherche par univers", "Choisissez où chercher : films, séries, chaînes, radio ou jeux. Les résultats arrivent au fil de l'eau."),
            ("shield", "Espace Enfants protégé", "Un profil Enfant et un code parental gardent les plus jeunes dans leur univers."),
            ("rec", "Directs enregistrés", "Téléchargez un direct : il s'enregistre jusqu'à la fin de l'émission, pour le revoir plus tard."),
            ("devices", "TV, box, tablette, téléphone", "Une seule appli pour tous vos appareils Android, avec un abonnement pour 2 appareils."),
            ("fr", "En français", "Une interface claire en français, et en anglais si vous préférez."),
        ],
        p_kick="Tarifs", p_h="Essayez d'abord, abonnez-vous ensuite",
        p_p="Un abonnement valable sur 2 appareils, par exemple votre télé et votre téléphone.",
        plans=[
            ("", "Essai", "Pour découvrir l'application.", "Gratuit", "pendant 24 h", ["Toutes les fonctions", "TV, box, tablette ou téléphone"], "Commencer l'essai", False),
            ("", "De 1 à 9 mois", "Payez le nombre de mois voulu.", "1&nbsp;000", "FCFA / mois", ["2 appareils", "Mises à jour incluses", "Mobile Money ou carte"], "Commencer l'essai", False),
            ("Le plus avantageux", "1 an", "12 mois pour le prix de 10.", "10&nbsp;000", "FCFA / an", ["2 appareils", "Mises à jour incluses", "Mobile Money ou carte"], "Commencer l'essai", True),
        ],
        p_note="Au-delà de 9 mois, c'est la formule 1 an qui s'applique. L'abonnement donne accès aux fonctions de l'application : il ne comprend aucun film, série ni chaîne.",
        i_kick="Installer", i_h="Installée en quelques minutes", i_p="Directement depuis ce site, sur tous les appareils Android.",
        steps=[
            ("live_tv", "Android TV, box ou Fire TV", [
                "Installez l'application gratuite <strong>Downloader</strong> depuis la boutique de la TV.",
                'Dans Downloader, saisissez l\'adresse :<br><code id="site-url">missatv.pages.dev</code>',
                "Sélectionnez <strong>Télécharger l'APK</strong> avec la télécommande.",
                "Autorisez Downloader à installer des applications inconnues, puis <strong>Installer</strong>.",
            ]),
            ("home", "Téléphone ou tablette", [
                "Appuyez sur <strong>Télécharger l'APK</strong> depuis votre appareil.",
                "Ouvrez le fichier téléchargé.",
                "Si Android le demande, autorisez votre navigateur à <strong>installer des applications inconnues</strong>.",
                "Appuyez sur <strong>Installer</strong>. Si Play Protect affiche « Application inconnue », appuyez sur <strong>Plus de détails</strong> puis <strong>Installer quand même</strong>.",
            ]),
        ],
        fix_h="L'installation ne marche pas ?",
        fix=[
            "<strong>Le téléchargement s'est arrêté avant la fin</strong> : le fichier doit peser environ <span data-apk-size>27 Mo</span>. Supprimez-le et téléchargez-le de nouveau depuis ce site, de préférence en Wi-Fi (pas par WhatsApp ou Bluetooth).",
            "<strong>Une copie reçue d'ailleurs est déjà installée</strong> : désinstallez-la, puis installez celle du site.",
            "<strong>Pas assez de place</strong> : gardez au moins 200 Mo libres.",
            "<strong>Téléphone Samsung</strong> : désactivez le <strong>Bloqueur automatique</strong> (Paramètres › Sécurité et confidentialité), installez, puis réactivez-le si vous voulez.",
            "<strong>Android 5 ou plus ancien</strong> : l'application demande Android 6 ou plus récent.",
        ],
        fix_more='Toujours bloqué ? <a href="contact.html">Écrivez-nous</a> avec une capture de l\'écran d\'erreur et le modèle de l\'appareil.',
        q_kick="Questions", q_h="Questions fréquentes",
        faq=[
            ("Combien coûte l'application ?", "Vous l'essayez gratuitement pendant 24 heures. Ensuite, l'abonnement coûte 1 000 FCFA par mois (de 1 à 9 mois) ou 10 000 FCFA pour un an, pour 2 appareils, payable par Mobile Money ou carte."),
            ("Comment j'active l'application ?", 'À la fin de l\'essai, l\'application affiche un code et, sur TV, un QR code. Scannez-le ou ouvrez <a href="activer/">missatv.pages.dev/activer</a>, choisissez la durée et payez : l\'application se débloque toute seule en quelques secondes.'),
            ("J'utilise MISSA TV 360 PLUS, que se passe-t-il ?", "MISSA X TV est la nouvelle application. Elle s'installe à côté de MISSA TV 360 PLUS, qui continue de fonctionner. Sur le même appareil, MISSA X TV reprend automatiquement votre code MISSA et votre abonnement en cours : rien à faire. Si vous l'installez sur un autre appareil, <a href=\"contact.html\">écrivez-nous</a> avec les deux codes pour y passer votre abonnement."),
            ("Quels appareils sont compatibles ?", "Android TV, box Android, Fire TV, tablettes et téléphones sous Android 6 ou plus récent. Les télés Samsung (Tizen) et LG (webOS) ont besoin d'une box ou d'une clé Android TV."),
            ("D'où viennent les films et les séries ?", "MISSA X TV est un lecteur : il n'héberge aucun film, série ni chaîne. Il affiche des contenus diffusés publiquement par leurs éditeurs et ceux des sources que vous ajoutez, sous votre responsabilité. Radios, podcasts, musique et TV en direct fonctionnent tout de suite."),
            ("Android affiche « application inconnue », est-ce normal ?", "Oui : Android et Google Play Protect l'affichent pour toute application installée hors du Play Store. Appuyez sur « Plus de détails » puis « Installer quand même ». Téléchargez-la uniquement depuis ce site."),
        ],
        fin_h="Prêt à essayer ?", fin_p="24 heures gratuites, sans carte bancaire.",
        foot_links=[("mentions-legales.html", "Mentions légales"), ("confidentialite.html", "Confidentialité"), ("contact.html", "Contact"), ("activer/", "Activer mon appareil")],
        foot_small="© 2026 MISSA Media · MISSA X TV",
        logo_alt="MISSA X TV",
    ),
    "en": dict(
        lang="en", base="../", other="../", other_lang="fr", other_label="FR", other_title="Version française",
        title="MISSA X TV — All your TV in one app",
        desc="MISSA X TV: movies, series, over 11,000 live TV channels, sports, music, podcasts, radio and games on Android TV, boxes, tablets and phones. Built for the remote. 24-hour free trial.",
        skip="Skip to content",
        menu=[("univers", "Universes"), ("apercu", "Screens"), ("video", "Video"), ("tarifs", "Pricing"), ("installer", "Install"), ("questions", "FAQ")],
        dl="Download", dl_apk="Download the APK", how="How to install", watch="Watch the video",
        tags=["New app", "24-hour free trial"],
        h1='All your TV,<br><em>in one app.</em>',
        lead="Movies, series, over 11,000 live channels, sports, music, podcasts, radio and arcade games. Sorted into clear universes, built for the remote.",
        meta="Android 6 and later · Android TV, boxes, tablets and phones",
        warn="Your device seems to run Android <span data-android-version></span>: the app needs Android 6 or later and cannot be installed.",
        nums=[("11,000+", "live TV channels"), ("12", "universes"), ("17", "arcade games"), ("2", "devices per subscription")],
        u_kick="Universes", u_h="Everything in its place",
        u_p="Each universe has its spot in the bar, just like on your TV. Tap one to see the screen.",
        a_kick="Screens", a_h="The app's real screens",
        a_p="Captured on Android TV with the released version. Pick a screen.",
        a_note="Real screenshots of MISSA X TV on Android TV (1920×1080). The app is in French or English.",
        v_kick="Video", v_h="MISSA X TV in 35 seconds", v_p="A quick tour of the universes, on the big screen.",
        v_fallback='Your browser cannot play this video. <a href="../assets/x/publicite.mp4">Download the video</a>.',
        f_kick="Why MISSA X TV", f_h="Built for your living room",
        feats=[
            ("remote", "Remote first", "Everything works with the arrows and OK. Back always returns where you were."),
            ("search", "Search by universe", "Choose where to search: movies, series, channels, radio or games. Results stream in as they come."),
            ("shield", "Protected Kids space", "A Kids profile and a parental PIN keep young ones in their universe."),
            ("rec", "Recorded live shows", "Download a live stream: it records until the show ends, to watch later."),
            ("devices", "TV, box, tablet, phone", "One app for all your Android devices, with one subscription for 2 devices."),
            ("fr", "French and English", "A clear interface in French or English."),
        ],
        p_kick="Pricing", p_h="Try first, subscribe later",
        p_p="One subscription for 2 devices, for example your TV and your phone.",
        plans=[
            ("", "Trial", "To discover the app.", "Free", "for 24 hours", ["Every feature", "TV, box, tablet or phone"], "Start the trial", False),
            ("", "1 to 9 months", "Pay for the months you want.", "1,000", "FCFA / month", ["2 devices", "Updates included", "Mobile Money or card"], "Start the trial", False),
            ("Best value", "1 year", "12 months for the price of 10.", "10,000", "FCFA / year", ["2 devices", "Updates included", "Mobile Money or card"], "Start the trial", True),
        ],
        p_note="Beyond 9 months, the 1-year plan applies. The subscription unlocks the app's features: it includes no movies, series or channels.",
        i_kick="Install", i_h="Installed in a few minutes", i_p="Straight from this site, on every Android device.",
        steps=[
            ("live_tv", "Android TV, box or Fire TV", [
                "Install the free <strong>Downloader</strong> app from the TV's store.",
                'In Downloader, enter the address:<br><code id="site-url">missatv.pages.dev/en</code>',
                "Select <strong>Download the APK</strong> with the remote.",
                "Allow Downloader to install unknown apps, then <strong>Install</strong>.",
            ]),
            ("home", "Phone or tablet", [
                "Tap <strong>Download the APK</strong> on your device.",
                "Open the downloaded file.",
                "If Android asks, allow your browser to <strong>install unknown apps</strong>.",
                "Tap <strong>Install</strong>. If Play Protect says “Unknown app”, tap <strong>More details</strong> then <strong>Install anyway</strong>.",
            ]),
        ],
        fix_h="Installation not working?",
        fix=[
            "<strong>The download stopped early</strong>: the file should weigh about <span data-apk-size>27 MB</span>. Delete it and download it again from this site, ideally over Wi-Fi (not via WhatsApp or Bluetooth).",
            "<strong>A copy from elsewhere is already installed</strong>: uninstall it, then install the one from this site.",
            "<strong>Not enough space</strong>: keep at least 200 MB free.",
            "<strong>Samsung phone</strong>: turn off <strong>Auto Blocker</strong> (Settings › Security and privacy), install, then turn it back on if you like.",
            "<strong>Android 5 or older</strong>: the app needs Android 6 or later.",
        ],
        fix_more='Still stuck? <a href="contact.html">Write to us</a> with a screenshot of the error and your device model.',
        q_kick="FAQ", q_h="Frequently asked questions",
        faq=[
            ("How much does the app cost?", "You try it free for 24 hours. After that, the subscription costs 1,000 FCFA a month (1 to 9 months) or 10,000 FCFA a year, for 2 devices, paid by Mobile Money or card."),
            ("How do I activate the app?", 'When the trial ends, the app shows a code and, on TV, a QR code. Scan it or open <a href="../activer/">missatv.pages.dev/activer</a>, choose the length and pay: the app unlocks by itself within seconds.'),
            ("I use MISSA TV 360 PLUS, what happens?", "MISSA X TV is the new app. It installs alongside MISSA TV 360 PLUS, which keeps working. On the same device, MISSA X TV automatically picks up your MISSA code and your current subscription: nothing to do. If you install it on another device, <a href=\"contact.html\">write to us</a> with both codes to move your subscription."),
            ("Which devices are supported?", "Android TV, Android boxes, Fire TV, tablets and phones running Android 6 or later. Samsung (Tizen) and LG (webOS) TVs need an Android TV box or stick."),
            ("Where do movies and series come from?", "MISSA X TV is a player: it hosts no movies, series or channels. It shows content published openly by its owners and content from sources you add, at your own responsibility. Radio, podcasts, music and live TV work straight away."),
            ("Android says “unknown app”, is that normal?", "Yes: Android and Google Play Protect show it for any app installed outside the Play Store. Tap “More details” then “Install anyway”. Only download it from this site."),
        ],
        fin_h="Ready to try?", fin_p="24 hours free, no bank card needed.",
        foot_links=[("legal-notice.html", "Legal notice"), ("privacy.html", "Privacy"), ("contact.html", "Contact"), ("../activer/", "Activate my device")],
        foot_small="© 2026 MISSA Media · MISSA X TV",
        logo_alt="MISSA X TV",
    ),
}


def svg(name):
    return f'<svg viewBox="0 0 24 24" aria-hidden="true">{ICONS[name]}</svg>'


def page(L):
    t = T[L]; b = t["base"]; fr = L == "fr"
    cap = {k: (f, c_fr if fr else c_en) for k, f, c_fr, c_en in SHOTS}
    o = []
    w = o.append
    w(f'''<!DOCTYPE html>
<html lang="{t["lang"]}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{t["title"]}</title>
  <meta name="description" content="{html.escape(t["desc"])}">
  <meta name="theme-color" content="#facc15">
  <link rel="alternate" hreflang="fr" href="https://missatv.pages.dev/">
  <link rel="alternate" hreflang="en" href="https://missatv.pages.dev/en/">
  <meta property="og:title" content="MISSA X TV">
  <meta property="og:description" content="{html.escape(t["desc"])}">
  <meta property="og:type" content="website">
  <meta property="og:image" content="https://missatv.pages.dev/assets/x/ecrans/accueil.webp">
  <meta property="og:video" content="https://missatv.pages.dev/assets/x/publicite.mp4">
  <link rel="icon" type="image/png" href="{b}assets/favicon.png">
  <link rel="apple-touch-icon" href="{b}assets/apple-touch-icon.png">
  <link rel="preload" as="image" href="{b}assets/x/ecrans/accueil.webp">
  <link rel="stylesheet" href="{b}accueil.css">
  <script>document.documentElement.classList.add("js");</script>
</head>
<body>
<a class="skip" href="#contenu">{t["skip"]}</a>

<header class="bar">
  <div class="wrap">
    <a class="logo" href="./" aria-label="{t["logo_alt"]}"><img src="{b}assets/x/logo-missax-480.webp" alt="{t["logo_alt"]}" width="94" height="42"></a>
    <nav class="menu" aria-label="Menu">''')
    for a, lab in t["menu"]:
        w(f'      <a href="#{a}">{lab}</a>')
    w(f'''    </nav>
    <div class="bar-end">
      <a class="lang" href="{t["other"]}" hreflang="{t["other_lang"]}" title="{t["other_title"]}">{t["other_label"]}</a>
      <a class="btn btn-dark btn-sm" href="/api/dl?app=missax" data-apk>{t["dl"]}</a>
    </div>
  </div>
</header>

<main id="contenu">
  <section class="hero">
    <div class="wrap">
      <div>
        <img class="hero-logo" src="{b}assets/x/logo-missax.webp" alt="{t["logo_alt"]}" width="960" height="430">
        <p class="tag"><span>{t["tags"][0]}</span><span class="y">{t["tags"][1]}</span></p>
        <h1>{t["h1"]}</h1>
        <p class="lead">{t["lead"]}</p>
        <div class="cta">
          <a class="btn btn-y" id="download-btn" href="/api/dl?app=missax"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M11 3h2v10.2l3.6-3.6 1.4 1.4L12 17 6 11l1.4-1.4 3.6 3.6zM5 19h14v2H5z"/></svg>{t["dl_apk"]}</a>
          <a class="btn btn-line" href="#video">{t["watch"]}</a>
        </div>
        <p class="meta" id="release-meta" aria-live="polite">{t["meta"]}</p>
        <p class="warn-old" data-android-warn hidden>{t["warn"]}</p>
      </div>
      <div class="tv">
        <div class="tv-screen" data-hero-tv>''')
    for n, k in enumerate(HERO):
        f, c = cap[k]
        lazy = "" if n == 0 else ' loading="lazy"'
        w(f'          <img class="{"on" if n == 0 else ""}" src="{b}assets/x/ecrans/{f}.webp" alt="{html.escape(c)}" data-label="{html.escape(c)}" width="1280" height="720"{lazy}>')
    w(f'''        </div>
        <div class="tv-foot" aria-hidden="true"></div>
        <p class="tv-label" data-hero-label aria-live="polite"></p>
      </div>
    </div>
  </section>

  <section class="nums" aria-label="MISSA X TV">
    <ul class="wrap">''')
    for v, lab in t["nums"]:
        w(f'      <li><b>{v}</b><span>{lab}</span></li>')
    w(f'''    </ul>
  </section>

  <section class="sec" id="univers">
    <div class="wrap">
      <div class="head rise"><p class="kick">{t["u_kick"]}</p><h2>{t["u_h"]}</h2><p>{t["u_p"]}</p></div>
      <div class="unis rise">''')
    for icon, shot, nfr, dfr, nen, den in UNIS:
        n, d = (nfr, dfr) if fr else (nen, den)
        w(f'        <button type="button" class="uni" data-uni="{shot}"><img src="{b}assets/x/univers/{icon}.webp" alt="" width="44" height="44" loading="lazy"><span><b>{n}</b><small>{d}</small></span></button>')
    first_f, first_c = cap[SHOTS[0][0]]
    w(f'''      </div>
    </div>
  </section>

  <section class="sec alt" id="apercu">
    <div class="wrap">
      <div class="head rise"><p class="kick">{t["a_kick"]}</p><h2>{t["a_h"]}</h2><p>{t["a_p"]}</p></div>
      <div class="viewer rise">
        <div>
          <div class="tv-screen" data-viewer><img class="on" src="{b}assets/x/ecrans/{first_f}.webp" alt="{html.escape(first_c)}" width="1280" height="720" loading="lazy"></div>
          <p class="tv-label" data-viewer-label>{html.escape(first_c)}</p>
        </div>
        <div class="thumbs">''')
    for n, (k, f, cfr, cen) in enumerate(SHOTS):
        c = cfr if fr else cen
        short = c.split(" : ")[0] if fr else c.split(": ")[0]
        w(f'          <button type="button" class="thumb{" on" if n == 0 else ""}" data-shot="{k}" data-src="{b}assets/x/ecrans/{f}.webp" data-alt="{html.escape(c)}" aria-pressed="{"true" if n == 0 else "false"}"><img src="{b}assets/x/ecrans/{f}-mini.webp" alt="" width="480" height="270" loading="lazy"><span>{html.escape(short)}</span></button>')
    w(f'''        </div>
      </div>
      <p class="note">{t["a_note"]}</p>
    </div>
  </section>

  <section class="sec" id="video">
    <div class="wrap">
      <div class="head center rise"><p class="kick">{t["v_kick"]}</p><h2>{t["v_h"]}</h2><p>{t["v_p"]}</p></div>
      <div class="video rise">
        <video controls preload="none" playsinline poster="{b}assets/x/publicite.webp" width="1920" height="1080">
          <source src="{b}assets/x/publicite.mp4" type="video/mp4">
          <p>{t["v_fallback"]}</p>
        </video>
      </div>
    </div>
  </section>

  <section class="sec alt">
    <div class="wrap">
      <div class="head rise"><p class="kick">{t["f_kick"]}</p><h2>{t["f_h"]}</h2></div>
      <div class="feats rise">''')
    for ic, h, p in t["feats"]:
        w(f'        <article class="feat"><div class="ico">{svg(ic)}</div><h3>{h}</h3><p>{p}</p></article>')
    w(f'''      </div>
    </div>
  </section>

  <section class="sec" id="tarifs">
    <div class="wrap">
      <div class="head rise"><p class="kick">{t["p_kick"]}</p><h2>{t["p_h"]}</h2><p>{t["p_p"]}</p></div>
      <div class="plans rise">''')
    for badge, h, d, price, unit, items, btn, best in t["plans"]:
        w(f'        <article class="plan{" best" if best else ""}">' + (f'<span class="badge">{badge}</span>' if badge else ""))
        w(f'          <h3>{h}</h3><p class="pdesc">{d}</p>')
        w(f'          <p class="price"><b>{price}</b> <span>{unit}</span></p>')
        w('          <ul>' + "".join(f"<li>{x}</li>" for x in items) + '</ul>')
        w(f'          <a class="btn {"btn-y" if best else "btn-ghost"}" href="/api/dl?app=missax" data-apk>{btn}</a>')
        w('        </article>')
    w(f'''      </div>
      <p class="note">{t["p_note"]}</p>
    </div>
  </section>

  <section class="sec alt" id="installer">
    <div class="wrap">
      <div class="head rise"><p class="kick">{t["i_kick"]}</p><h2>{t["i_h"]}</h2><p>{t["i_p"]}</p></div>
      <div class="steps rise">''')
    for ic, h, lis in t["steps"]:
        w(f'        <article class="step"><h3><img src="{b}assets/x/univers/{ic}.webp" alt="" width="34" height="34" loading="lazy">{h}</h3><ol>' + "".join(f"<li>{x}</li>" for x in lis) + '</ol></article>')
    w(f'''      </div>
      <article class="fix rise" id="depannage">
        <h3>{t["fix_h"]}</h3>
        <ul>''')
    for x in t["fix"]:
        w(f'          <li>{x}</li>')
    w(f'''        </ul>
        <p class="more">{t["fix_more"]}</p>
      </article>
      <p class="warn-old" data-android-warn hidden>{t["warn"]}</p>
      <div class="cta"><a class="btn btn-y" id="download-btn-2" href="/api/dl?app=missax">{t["dl_apk"]}</a></div>
    </div>
  </section>

  <section class="sec" id="questions">
    <div class="wrap">
      <div class="head rise"><p class="kick">{t["q_kick"]}</p><h2>{t["q_h"]}</h2></div>
      <div class="faq rise">''')
    for q, a in t["faq"]:
        w(f'        <details><summary>{q}</summary><p>{a}</p></details>')
    w(f'''      </div>
    </div>
  </section>

  <section class="final">
    <div class="wrap">
      <h2>{t["fin_h"]}</h2>
      <p>{t["fin_p"]}</p>
      <div class="cta"><a class="btn btn-dark" href="/api/dl?app=missax" data-apk>{t["dl_apk"]}</a></div>
    </div>
  </section>
</main>

<footer class="foot">
  <div class="wrap">
    <img src="{b}assets/x/logo-missax-480.webp" alt="{t["logo_alt"]}" width="103" height="46" loading="lazy">
    <nav>''')
    for href, lab in t["foot_links"]:
        w(f'      <a href="{href}">{lab}</a>')
    w(f'''    </nav>
    <p class="small">{t["foot_small"]}</p>
  </div>
</footer>

<script src="{b}app.js" defer></script>
<script src="{b}accueil.js" defer></script>
<script src="{b}mesure.js" defer></script>
</body>
</html>
''')
    return "\n".join(o)


open(ROOT + "index.html", "w", encoding="utf-8").write(page("fr"))
open(ROOT + "en/index.html", "w", encoding="utf-8").write(page("en"))
print("ok")
