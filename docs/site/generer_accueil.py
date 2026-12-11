"""Génère site/index.html (FR) et site/en/index.html (EN) du site MISSA X TV.

Version « professionnelle » (décembre 2026) : thème clair et sobre, les vrais écrans de
l'appli dans de grands cadres, une vitrine des univers, trois arguments illustrés, une
section vidéo sombre, des tarifs, l'installation, les questions et un pied de page en colonnes.
Le logo n'est jamais posé sur du noir. Lancer : python3 docs/site/generer_accueil.py
"""
import html
import os

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "site") + "/"

# Captures réelles (Android TV) : clé, nom court FR, légende FR, nom court EN, légende EN
SHOTS = {
    "accueil": ("Accueil", "La une et les rangées de chaque univers", "Home", "Featured titles and rows from every universe"),
    "tv-direct": ("TV Direct", "Plus de 11 000 chaînes, par pays et catégorie", "Live TV", "Over 11,000 channels by country and category"),
    "sports": ("Sports", "Matchs en direct et scores en temps réel", "Sports", "Live matches and real-time scores"),
    "films": ("Films et séries", "À la une, catégories, sources et tri", "Movies and series", "Featured, categories, sources and sorting"),
    "docs-live": ("Docs & Live", "Chaînes d'info et documentaires en direct", "Docs & Live", "Live news channels and documentaries"),
    "enfants": ("Enfants", "Dessins animés et séries jeunesse", "Kids", "Cartoons and children's series"),
    "musiques": ("Musiques", "Clips et nouveautés", "Music", "Videos and new releases"),
    "podcasts": ("Podcasts", "Émissions d'Afrique et du monde", "Podcasts", "Shows from Africa and the world"),
    "radio": ("Radio", "RFI, Africa Radio, BBC Afrique et le monde entier", "Radio", "RFI, Africa Radio, BBC Afrique and the whole world"),
    "jeux": ("Jeux", "Arcade Neo Geo à la télécommande", "Games", "Neo Geo arcade with the remote"),
}
HERO = ["accueil", "tv-direct", "sports", "films", "radio", "jeux"]

# Univers : icône de l'appli, capture associée, nom et description FR / EN
UNIS = [
    ("films", "films", "Films", "Les films à la une, rangés par catégorie et par source.", "Movies", "Featured movies, sorted by category and source."),
    ("series", "films", "Séries", "Saisons et épisodes, avec reprise là où vous vous étiez arrêté.", "Series", "Seasons and episodes, resuming where you stopped."),
    ("live_tv", "tv-direct", "TV Direct", "Plus de 11 000 chaînes, par pays et catégorie, à zapper à la télécommande.", "Live TV", "Over 11,000 channels by country and category, zapped with the remote."),
    ("sports", "sports", "Sports", "Matchs en direct, scores en temps réel et programmes.", "Sports", "Live matches, real-time scores and schedules."),
    ("documentaries", "docs-live", "Docs & Live", "Documentaires et chaînes d'information en direct.", "Docs & Live", "Documentaries and live news channels."),
    ("kids", "enfants", "Enfants", "Dessins animés et séries jeunesse, dans un espace protégé par code parental.", "Kids", "Cartoons and children's series, in a space protected by a parental PIN."),
    ("music", "musiques", "Musiques", "Clips, nouveautés et playlists.", "Music", "Videos, new releases and playlists."),
    ("podcasts", "podcasts", "Podcasts", "Des milliers d'émissions d'Afrique et du monde.", "Podcasts", "Thousands of shows from Africa and the world."),
    ("radio", "radio", "Radio", "RFI, Africa Radio, BBC Afrique et des radios du monde entier.", "Radio", "RFI, Africa Radio, BBC Afrique and stations worldwide."),
    ("games", "jeux", "Jeux", "17 jeux d'arcade jouables à la télécommande, même hors connexion.", "Games", "17 arcade games played with the remote, even offline."),
    ("shorts", "accueil", "Courts", "Courts-métrages et vidéos courtes.", "Shorts", "Short films and short videos."),
    ("home", "accueil", "Accueil", "Le meilleur de chaque univers, réuni sur un seul écran.", "Home", "The best of every universe, on one screen."),
]

ICONS = {
    "remote": '<path d="M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z"/><circle cx="12" cy="8" r="2.5"/><path d="M10 14h4M10 17h4"/>',
    "search": '<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>',
    "shield": '<path d="M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z"/><path d="M9 12l2 2 4-4"/>',
    "rec": '<rect x="3" y="6" width="18" height="12" rx="2"/><circle cx="12" cy="12" r="3"/>',
    "devices": '<rect x="2" y="4" width="14" height="10" rx="1.5"/><path d="M6 18h6M9 14v4"/><rect x="17" y="8" width="5" height="12" rx="1"/>',
    "lang": '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.5 2.6 3.8 5.6 3.8 9s-1.3 6.4-3.8 9c-2.5-2.6-3.8-5.6-3.8-9S9.5 5.6 12 3z"/>',
    "radio": '<rect x="3" y="8" width="18" height="12" rx="2"/><path d="M7 8l10-4"/><circle cx="15" cy="14" r="3"/><path d="M6 12h3M6 16h3"/>',
    "pad": '<path d="M7 8h10a5 5 0 0 1 0 10c-1.6 0-2.4-1-3-2h-4c-.6 1-1.4 2-3 2A5 5 0 0 1 7 8z"/><path d="M8 11v4M6 13h4"/><circle cx="16" cy="12" r=".8"/><circle cx="17.5" cy="14.5" r=".8"/>',
    "tv": '<rect x="2" y="4" width="20" height="13" rx="2"/><path d="M8 21h8M12 17v4"/>',
    "box": '<rect x="3" y="9" width="18" height="7" rx="2"/><circle cx="7" cy="12.5" r="1"/><path d="M11 12.5h6"/>',
    "stick": '<rect x="2" y="9" width="14" height="6" rx="2"/><path d="M16 11h4v2h-4"/>',
    "tablet": '<rect x="4" y="2" width="16" height="20" rx="2"/><path d="M11 18h2"/>',
    "phone": '<rect x="7" y="2" width="10" height="20" rx="2"/><path d="M11 18h2"/>',
    "check": '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    "play": '<path d="M8 5v14l11-7z"/>',
    "down": '<path d="M12 3v12M6 10l6 6 6-6M5 20h14"/>',
    "arrow": '<path d="M5 12h14M13 6l6 6-6 6"/>',
}

T = {
    "fr": dict(
        lang="fr", base="", other="en/", other_lang="en", other_label="EN", other_title="English version",
        title="MISSA X TV — Toute votre télé dans une seule appli",
        desc="MISSA X TV : films, séries, plus de 11 000 chaînes TV en direct, sports, musique, podcasts, radio et jeux, sur Android TV, box, tablette et téléphone. Pensée pour la télécommande. Essai gratuit 24 h.",
        skip="Aller au contenu",
        menu=[("univers", "Univers"), ("fonctions", "Fonctions"), ("tarifs", "Tarifs"), ("installer", "Installer"), ("questions", "Questions")],
        dl="Télécharger", dl_apk="Télécharger l'APK", watch="Voir la vidéo",
        eyebrow="Nouveau : MISSA X TV 1.0.4",
        h1='Toute votre télé,<br><span>dans une seule appli.</span>',
        lead="Films, séries, plus de 11 000 chaînes en direct, sports, musique, podcasts, radio et jeux d'arcade. Rangés en univers clairs et pensés pour la télécommande.",
        checks=["Essai gratuit 24 h", "Sans carte bancaire", "Android 6 et plus"],
        meta="Android TV, box, Fire TV, tablette et téléphone",
        warn="Votre appareil semble utiliser Android <span data-android-version></span> : l'application demande Android 6 ou plus récent et ne pourra pas s'installer.",
        works="Fonctionne sur",
        devices=[("tv", "Android TV"), ("box", "Box Android"), ("stick", "Fire TV"), ("tablet", "Tablette"), ("phone", "Téléphone")],
        u_kick="Univers", u_h="Douze univers. Une seule barre de navigation.",
        u_p="Chaque contenu a sa place, comme les chaînes de votre télé. Choisissez un univers pour voir son écran.",
        f_kick="Fonctions", f_h="Conçue pour votre salon",
        f_p="Une application pensée pour le grand écran, qui reste simple sur tablette et téléphone.",
        rows=[
            ("tv-direct", "Télécommande d'abord", "Tout se fait avec les flèches et OK.",
             ["Zapping rapide entre plus de 11 000 chaînes", "Retour revient toujours là où vous étiez", "Grands textes lisibles à 3 mètres"]),
            ("sports", "Le sport en direct", "Les matchs du moment, sans chercher.",
             ["Matchs en direct et à venir", "Scores mis à jour en temps réel", "Un direct se télécharge jusqu'à la fin de l'émission"]),
            ("enfants", "Un espace Enfants protégé", "Les plus jeunes restent dans leur univers.",
             ["Profil Enfant dédié", "Code parental pour en sortir", "Dessins animés et séries jeunesse"]),
        ],
        feats=[
            ("search", "Recherche par univers", "Choisissez où chercher : films, séries, chaînes, radio ou jeux."),
            ("devices", "2 appareils par abonnement", "Votre télé et votre téléphone, avec un seul abonnement."),
            ("radio", "Musique en continu", "Les clips s'enchaînent sans s'arrêter, avec titre et plein écran. Radios et podcasts en fond sonore."),
            ("pad", "Jeux hors connexion", "17 jeux d'arcade, jouables à la télécommande."),
            ("tv", "Ajustée à votre écran", "L'appli détecte la taille de l'écran. Sur TV, réglez le cadre une fois pour ne rien voir coupé."),
            ("lang", "Français et anglais", "Une interface claire, dans la langue de votre choix."),
        ],
        nums=[("11 000+", "chaînes TV en direct"), ("12", "univers"), ("17", "jeux d'arcade"), ("24 h", "d'essai gratuit")],
        v_kick="Vidéo", v_h="MISSA X TV en 35 secondes", v_p="Un tour rapide des univers, sur grand écran.",
        v_play="Lire la vidéo",
        v_fallback='Votre navigateur ne lit pas cette vidéo. <a href="assets/x/publicite.mp4">Télécharger la vidéo</a>.',
        p_kick="Tarifs", p_h="Essayez d'abord, abonnez-vous ensuite",
        p_p="Un abonnement valable sur 2 appareils, payable par Mobile Money ou carte.",
        plans=[
            ("", "Essai", "Pour découvrir l'application.", "Gratuit", "pendant 24 h", ["Toutes les fonctions", "Sans carte bancaire", "TV, box, tablette ou téléphone"], False),
            ("", "Mensuel", "De 1 à 9 mois, à votre rythme.", "1&nbsp;000", "FCFA / mois", ["2 appareils", "Mises à jour incluses", "Mobile Money ou carte"], False),
            ("Le plus avantageux", "Annuel", "12 mois pour le prix de 10.", "10&nbsp;000", "FCFA / an", ["2 appareils", "Mises à jour incluses", "Mobile Money ou carte"], True),
        ],
        p_btn="Commencer l'essai",
        p_note="Au-delà de 9 mois, c'est la formule annuelle qui s'applique. L'abonnement donne accès aux fonctions de l'application : il ne comprend aucun film, série ni chaîne.",
        i_kick="Installer", i_h="Installée en quelques minutes", i_p="Directement depuis ce site, sur tous les appareils Android.",
        steps=[
            ("tv", "Android TV, box ou Fire TV", [
                "Installez l'application gratuite <strong>Downloader</strong> depuis la boutique de la TV.",
                'Dans Downloader, saisissez l\'adresse <code id="site-url">missatv.pages.dev</code>',
                "Sélectionnez <strong>Télécharger l'APK</strong> avec la télécommande.",
                "Autorisez Downloader à installer des applications inconnues, puis <strong>Installer</strong>.",
            ]),
            ("phone", "Téléphone ou tablette", [
                "Appuyez sur <strong>Télécharger l'APK</strong> depuis votre appareil.",
                "Ouvrez le fichier téléchargé.",
                "Si Android le demande, autorisez votre navigateur à <strong>installer des applications inconnues</strong>.",
                "Appuyez sur <strong>Installer</strong>. Si Play Protect affiche « Application inconnue », choisissez <strong>Plus de détails</strong> puis <strong>Installer quand même</strong>.",
            ]),
        ],
        fix_h="Un souci d'installation ou de mise à jour ?",
        fix=[
            "<strong>Le téléchargement s'est arrêté avant la fin</strong> : le fichier doit peser environ <span data-apk-size>27 Mo</span>. Supprimez-le et téléchargez-le de nouveau depuis ce site, de préférence en Wi-Fi (pas par WhatsApp ou Bluetooth).",
            "<strong>Une copie reçue d'ailleurs est déjà installée</strong> : désinstallez-la, puis installez celle du site.",
            "<strong>Pas assez de place</strong> : gardez au moins 200 Mo libres.",
            "<strong>Téléphone Samsung</strong> : désactivez le <strong>Bloqueur automatique</strong> (Paramètres › Sécurité et confidentialité), installez, puis réactivez-le si vous voulez.",
            "<strong>Android 5 ou plus ancien</strong> : l'application demande Android 6 ou plus récent.",
            "<strong>L'icône a disparu de l'écran d'accueil de la TV</strong> : l'application est toujours installée. Ouvrez la liste de toutes les applications (ou Paramètres › Applications) pour la lancer : depuis la version 1.0.2, son icône revient d'elle-même.",
            "<strong>La mise à jour échoue</strong> : téléchargez la dernière version depuis ce site et installez-la par-dessus, sans désinstaller : votre code et votre abonnement sont gardés.",
            "<strong>Les bords de l'image sont coupés sur la TV</strong> : Paramètres › Ajuster l'écran, puis réduisez le cadre jusqu'à voir les 4 coins.",
        ],
        fix_more='Toujours bloqué ? <a href="contact.html">Écrivez-nous</a> avec une capture de l\'écran d\'erreur et le modèle de l\'appareil.',
        q_kick="Questions", q_h="Questions fréquentes",
        q_p='Une autre question ? <a href="contact.html">Contactez-nous</a>, nous répondons rapidement.',
        faq=[
            ("Combien coûte l'application ?", "Vous l'essayez gratuitement pendant 24 heures. Ensuite, l'abonnement coûte 1 000 FCFA par mois (de 1 à 9 mois) ou 10 000 FCFA pour un an, pour 2 appareils, payable par Mobile Money ou carte."),
            ("Comment activer l'application ?", 'À la fin de l\'essai, l\'application affiche un code et, sur TV, un QR code. Scannez-le ou ouvrez <a href="activer/">missatv.pages.dev/activer</a>, choisissez la durée et payez : l\'application se débloque toute seule en quelques secondes.'),
            ("J'utilise MISSA TV 360 PLUS, que se passe-t-il ?", "MISSA X TV est la nouvelle application. Elle s'installe à côté de MISSA TV 360 PLUS, qui continue de fonctionner. Sur le même appareil, MISSA X TV reprend automatiquement votre code MISSA et votre abonnement en cours : rien à faire. Si vous l'installez sur un autre appareil, <a href=\"contact.html\">écrivez-nous</a> avec les deux codes pour y passer votre abonnement."),
            ("Comment mettre à jour l'application ?", "L'application vérifie seule les nouvelles versions et propose de les installer, avec la liste des nouveautés. Vous pouvez aussi télécharger la dernière version depuis ce site et l'installer par-dessus : votre code, votre abonnement et vos réglages sont gardés."),
            ("Quels appareils sont compatibles ?", "Android TV, box Android, Fire TV, tablettes et téléphones sous Android 6 ou plus récent. Les télés Samsung (Tizen) et LG (webOS) ont besoin d'une box ou d'une clé Android TV."),
            ("D'où viennent les films et les séries ?", "MISSA X TV est un lecteur : il n'héberge aucun film, série ni chaîne. Il affiche des contenus diffusés publiquement par leurs éditeurs et ceux des sources que vous ajoutez, sous votre responsabilité. Radios, podcasts, musique et TV en direct fonctionnent tout de suite."),
            ("Android affiche « application inconnue », est-ce normal ?", "Oui : Android et Google Play Protect l'affichent pour toute application installée hors du Play Store. Choisissez « Plus de détails » puis « Installer quand même ». Téléchargez-la uniquement depuis ce site."),
        ],
        fin_h="Prêt à essayer MISSA X TV ?", fin_p="24 heures gratuites, sans carte bancaire. Installée en quelques minutes.",
        foot_about="Toute votre télé dans une seule appli, pour Android TV, box, tablette et téléphone.",
        foot_cols=[
            ("Produit", [("#univers", "Univers"), ("#fonctions", "Fonctions"), ("#tarifs", "Tarifs"), ("#video", "Vidéo")]),
            ("Aide", [("#installer", "Installer"), ("#questions", "Questions"), ("activer/", "Activer mon appareil"), ("contact.html", "Contact")]),
            ("Informations", [("mentions-legales.html", "Mentions légales"), ("confidentialite.html", "Confidentialité")]),
        ],
        foot_small="© 2026 MISSA Media. Tous droits réservés.",
        logo_alt="MISSA X TV",
    ),
    "en": dict(
        lang="en", base="../", other="../", other_lang="fr", other_label="FR", other_title="Version française",
        title="MISSA X TV — All your TV in one app",
        desc="MISSA X TV: movies, series, over 11,000 live TV channels, sports, music, podcasts, radio and games on Android TV, boxes, tablets and phones. Built for the remote. 24-hour free trial.",
        skip="Skip to content",
        menu=[("univers", "Universes"), ("fonctions", "Features"), ("tarifs", "Pricing"), ("installer", "Install"), ("questions", "FAQ")],
        dl="Download", dl_apk="Download the APK", watch="Watch the video",
        eyebrow="New: MISSA X TV 1.0.4",
        h1='All your TV,<br><span>in one app.</span>',
        lead="Movies, series, over 11,000 live channels, sports, music, podcasts, radio and arcade games. Sorted into clear universes and built for the remote.",
        checks=["24-hour free trial", "No bank card", "Android 6 and later"],
        meta="Android TV, boxes, Fire TV, tablets and phones",
        warn="Your device seems to run Android <span data-android-version></span>: the app needs Android 6 or later and cannot be installed.",
        works="Works on",
        devices=[("tv", "Android TV"), ("box", "Android box"), ("stick", "Fire TV"), ("tablet", "Tablet"), ("phone", "Phone")],
        u_kick="Universes", u_h="Twelve universes. One navigation bar.",
        u_p="Everything has its place, like the channels on your TV. Pick a universe to see its screen.",
        f_kick="Features", f_h="Designed for your living room",
        f_p="An app built for the big screen that stays simple on tablets and phones.",
        rows=[
            ("tv-direct", "Remote first", "Everything works with the arrows and OK.",
             ["Fast zapping across over 11,000 channels", "Back always returns where you were", "Large text, readable from 3 metres"]),
            ("sports", "Live sports", "Today's matches, no searching.",
             ["Live and upcoming matches", "Scores updated in real time", "A downloaded live show records until it ends"]),
            ("enfants", "A protected Kids space", "Young ones stay in their universe.",
             ["Dedicated Kids profile", "Parental PIN to leave it", "Cartoons and children's series"]),
        ],
        feats=[
            ("search", "Search by universe", "Choose where to search: movies, series, channels, radio or games."),
            ("devices", "2 devices per subscription", "Your TV and your phone, with one subscription."),
            ("radio", "Non-stop music", "Music videos play one after another, with title and full screen. Radio and podcasts in the background."),
            ("pad", "Offline games", "17 arcade games, played with the remote."),
            ("tv", "Fitted to your screen", "The app detects the screen size. On TV, set the frame once so nothing is cut off."),
            ("lang", "French and English", "A clear interface, in the language you choose."),
        ],
        nums=[("11,000+", "live TV channels"), ("12", "universes"), ("17", "arcade games"), ("24 h", "free trial")],
        v_kick="Video", v_h="MISSA X TV in 35 seconds", v_p="A quick tour of the universes, on the big screen.",
        v_play="Play the video",
        v_fallback='Your browser cannot play this video. <a href="../assets/x/publicite.mp4">Download the video</a>.',
        p_kick="Pricing", p_h="Try first, subscribe later",
        p_p="One subscription for 2 devices, paid by Mobile Money or card.",
        plans=[
            ("", "Trial", "To discover the app.", "Free", "for 24 hours", ["Every feature", "No bank card", "TV, box, tablet or phone"], False),
            ("", "Monthly", "1 to 9 months, at your pace.", "1,000", "FCFA / month", ["2 devices", "Updates included", "Mobile Money or card"], False),
            ("Best value", "Yearly", "12 months for the price of 10.", "10,000", "FCFA / year", ["2 devices", "Updates included", "Mobile Money or card"], True),
        ],
        p_btn="Start the trial",
        p_note="Beyond 9 months, the yearly plan applies. The subscription unlocks the app's features: it includes no movies, series or channels.",
        i_kick="Install", i_h="Installed in a few minutes", i_p="Straight from this site, on every Android device.",
        steps=[
            ("tv", "Android TV, box or Fire TV", [
                "Install the free <strong>Downloader</strong> app from the TV's store.",
                'In Downloader, enter the address <code id="site-url">missatv.pages.dev/en</code>',
                "Select <strong>Download the APK</strong> with the remote.",
                "Allow Downloader to install unknown apps, then <strong>Install</strong>.",
            ]),
            ("phone", "Phone or tablet", [
                "Tap <strong>Download the APK</strong> on your device.",
                "Open the downloaded file.",
                "If Android asks, allow your browser to <strong>install unknown apps</strong>.",
                "Tap <strong>Install</strong>. If Play Protect says “Unknown app”, choose <strong>More details</strong> then <strong>Install anyway</strong>.",
            ]),
        ],
        fix_h="Trouble installing or updating?",
        fix=[
            "<strong>The download stopped early</strong>: the file should weigh about <span data-apk-size>27 MB</span>. Delete it and download it again from this site, ideally over Wi-Fi (not via WhatsApp or Bluetooth).",
            "<strong>A copy from elsewhere is already installed</strong>: uninstall it, then install the one from this site.",
            "<strong>Not enough space</strong>: keep at least 200 MB free.",
            "<strong>Samsung phone</strong>: turn off <strong>Auto Blocker</strong> (Settings › Security and privacy), install, then turn it back on if you like.",
            "<strong>Android 5 or older</strong>: the app needs Android 6 or later.",
            "<strong>The icon vanished from the TV home screen</strong>: the app is still installed. Open the full list of apps (or Settings › Apps) to launch it: from version 1.0.2, its icon comes back by itself.",
            "<strong>The update fails</strong>: download the latest version from this site and install it over the old one, without uninstalling: your code and subscription are kept.",
            "<strong>The edges of the picture are cut off on the TV</strong>: Settings › Fit the screen, then make the frame smaller until you see all 4 corners.",
        ],
        fix_more='Still stuck? <a href="contact.html">Write to us</a> with a screenshot of the error and your device model.',
        q_kick="FAQ", q_h="Frequently asked questions",
        q_p='Another question? <a href="contact.html">Contact us</a>, we answer quickly.',
        faq=[
            ("How much does the app cost?", "You try it free for 24 hours. After that, the subscription costs 1,000 FCFA a month (1 to 9 months) or 10,000 FCFA a year, for 2 devices, paid by Mobile Money or card."),
            ("How do I activate the app?", 'When the trial ends, the app shows a code and, on TV, a QR code. Scan it or open <a href="../activer/">missatv.pages.dev/activer</a>, choose the length and pay: the app unlocks by itself within seconds.'),
            ("I use MISSA TV 360 PLUS, what happens?", "MISSA X TV is the new app. It installs alongside MISSA TV 360 PLUS, which keeps working. On the same device, MISSA X TV automatically picks up your MISSA code and your current subscription: nothing to do. If you install it on another device, <a href=\"contact.html\">write to us</a> with both codes to move your subscription."),
            ("How do I update the app?", "The app checks for new versions by itself and offers to install them, with the list of what's new. You can also download the latest version from this site and install it over the old one: your code, subscription and settings are kept."),
            ("Which devices are supported?", "Android TV, Android boxes, Fire TV, tablets and phones running Android 6 or later. Samsung (Tizen) and LG (webOS) TVs need an Android TV box or stick."),
            ("Where do movies and series come from?", "MISSA X TV is a player: it hosts no movies, series or channels. It shows content published openly by its owners and content from sources you add, at your own responsibility. Radio, podcasts, music and live TV work straight away."),
            ("Android says “unknown app”, is that normal?", "Yes: Android and Google Play Protect show it for any app installed outside the Play Store. Choose “More details” then “Install anyway”. Only download it from this site."),
        ],
        fin_h="Ready to try MISSA X TV?", fin_p="24 hours free, no bank card. Installed in a few minutes.",
        foot_about="All your TV in one app, for Android TV, boxes, tablets and phones.",
        foot_cols=[
            ("Product", [("#univers", "Universes"), ("#fonctions", "Features"), ("#tarifs", "Pricing"), ("#video", "Video")]),
            ("Help", [("#installer", "Install"), ("#questions", "FAQ"), ("../activer/", "Activate my device"), ("contact.html", "Contact")]),
            ("Information", [("legal-notice.html", "Legal notice"), ("privacy.html", "Privacy")]),
        ],
        foot_small="© 2026 MISSA Media. All rights reserved.",
        logo_alt="MISSA X TV",
    ),
}


def svg(name, cls=""):
    c = f' class="{cls}"' if cls else ""
    return f'<svg{c} viewBox="0 0 24 24" aria-hidden="true">{ICONS[name]}</svg>'


def esc(s):
    return html.escape(s, quote=True)


def page(L):
    t = T[L]; b = t["base"]; fr = L == "fr"

    def shot(k):
        nfr, cfr, nen, cen = SHOTS[k]
        return (nfr, cfr) if fr else (nen, cen)

    def screen(k, cls="on", lazy=True, extra=""):
        n, c = shot(k)
        lz = ' loading="lazy"' if lazy else ' fetchpriority="high"'
        return f'<img class="{cls}" src="{b}assets/x/ecrans/{k}.webp" alt="MISSA X TV — {esc(n)} : {esc(c)}" width="1280" height="720"{lz}{extra}>'

    o = []
    w = o.append
    w(f'''<!DOCTYPE html>
<html lang="{t["lang"]}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{t["title"]}</title>
  <meta name="description" content="{esc(t["desc"])}">
  <meta name="theme-color" content="#ffffff">
  <link rel="canonical" href="https://missatv.pages.dev/{"" if fr else "en/"}">
  <link rel="alternate" hreflang="fr" href="https://missatv.pages.dev/">
  <link rel="alternate" hreflang="en" href="https://missatv.pages.dev/en/">
  <meta property="og:title" content="MISSA X TV">
  <meta property="og:description" content="{esc(t["desc"])}">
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
    <a class="logo" href="./" aria-label="{t["logo_alt"]}"><img src="{b}assets/x/logo-missax-480.webp" alt="{t["logo_alt"]}" width="108" height="48"></a>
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
      <div class="hero-text">
        <p class="eyebrow"><span class="dot" aria-hidden="true"></span>{t["eyebrow"]}</p>
        <h1>{t["h1"]}</h1>
        <p class="lead">{t["lead"]}</p>
        <div class="cta">
          <a class="btn btn-y btn-lg" id="download-btn" href="/api/dl?app=missax">{svg("down")}{t["dl_apk"]}</a>
          <a class="btn btn-line btn-lg" href="#video">{svg("play", "fill")}{t["watch"]}</a>
        </div>
        <ul class="checks">''')
    for c in t["checks"]:
        w(f'          <li>{svg("check")}{c}</li>')
    w(f'''        </ul>
        <p class="meta" id="release-meta" aria-live="polite">{t["meta"]}</p>
        <p class="warn-old" data-android-warn hidden>{t["warn"]}</p>
      </div>
      <figure class="stage">
        <div class="tv">
          <div class="tv-screen" data-hero-tv>''')
    for n, k in enumerate(HERO):
        w("            " + screen(k, "on" if n == 0 else "", lazy=n > 0))
    w('''          </div>
        </div>
        <div class="tv-stand" aria-hidden="true"></div>
        <figcaption class="tabs" data-hero-tabs>''')
    for n, k in enumerate(HERO):
        nm, _ = shot(k)
        w(f'          <button type="button" class="{"on" if n == 0 else ""}" data-go="{n}" aria-pressed="{"true" if n == 0 else "false"}"><i aria-hidden="true"></i>{esc(nm)}</button>')
    w(f'''        </figcaption>
      </figure>
    </div>
  </section>

  <section class="works" aria-label="{t["works"]}">
    <div class="wrap">
      <p>{t["works"]}</p>
      <ul>''')
    for ic, lab in t["devices"]:
        w(f'        <li>{svg(ic)}<span>{lab}</span></li>')
    first = UNIS[0]
    fn, fd = (first[2], first[3]) if fr else (first[4], first[5])
    w(f'''      </ul>
    </div>
  </section>

  <section class="sec" id="univers">
    <div class="wrap">
      <div class="head rise"><p class="kick">{t["u_kick"]}</p><h2>{t["u_h"]}</h2><p>{t["u_p"]}</p></div>
      <div class="show rise">
        <div class="unis" role="group" aria-label="{t["u_kick"]}">''')
    for n, (icon, sk, nfr, dfr, nen, den) in enumerate(UNIS):
        nm, d = (nfr, dfr) if fr else (nen, den)
        w(f'          <button type="button" class="uni{" on" if n == 0 else ""}" data-uni="{sk}" data-name="{esc(nm)}" data-desc="{esc(d)}" aria-pressed="{"true" if n == 0 else "false"}"><img src="{b}assets/x/univers/{icon}.webp" alt="" width="40" height="40" loading="lazy"><span>{nm}</span></button>')
    w(f'''        </div>
        <div class="show-view">
          <div class="frame"><div class="tv-screen" data-viewer>{screen(first[1])}</div></div>
          <div class="show-cap"><h3 data-viewer-name>{fn}</h3><p data-viewer-desc>{fd}</p></div>
        </div>
      </div>
    </div>
  </section>

  <section class="sec soft" id="fonctions">
    <div class="wrap">
      <div class="head center rise"><p class="kick">{t["f_kick"]}</p><h2>{t["f_h"]}</h2><p>{t["f_p"]}</p></div>''')
    for n, (k, h, sub, items) in enumerate(t["rows"]):
        w(f'''      <div class="row{" flip" if n % 2 else ""} rise">
        <div class="row-text">
          <p class="num">0{n + 1}</p>
          <h3>{h}</h3>
          <p class="sub">{sub}</p>
          <ul>{"".join(f"<li>{svg('check')}{x}</li>" for x in items)}</ul>
        </div>
        <div class="frame">{screen(k, "")}</div>
      </div>''')
    w('''      <div class="feats rise">''')
    for ic, h, p in t["feats"]:
        w(f'        <article class="feat"><div class="ico">{svg(ic)}</div><div><h3>{h}</h3><p>{p}</p></div></article>')
    w(f'''      </div>
    </div>
  </section>

  <section class="nums" aria-label="MISSA X TV">
    <div class="wrap">
      <ul>''')
    for v, lab in t["nums"]:
        w(f'        <li><b>{v}</b><span>{lab}</span></li>')
    w(f'''      </ul>
    </div>
  </section>

  <section class="sec dark" id="video">
    <div class="wrap">
      <div class="head center rise"><p class="kick">{t["v_kick"]}</p><h2>{t["v_h"]}</h2><p>{t["v_p"]}</p></div>
      <div class="video rise" data-video>
        <video preload="none" playsinline poster="{b}assets/x/publicite.webp" width="1920" height="1080">
          <source src="{b}assets/x/publicite.mp4" type="video/mp4">
          <p>{t["v_fallback"]}</p>
        </video>
        <button type="button" class="play" data-play aria-label="{t["v_play"]}">{svg("play", "fill")}</button>
      </div>
    </div>
  </section>

  <section class="sec" id="tarifs">
    <div class="wrap">
      <div class="head center rise"><p class="kick">{t["p_kick"]}</p><h2>{t["p_h"]}</h2><p>{t["p_p"]}</p></div>
      <div class="plans rise">''')
    for badge, h, d, price, unit, items, best in t["plans"]:
        w(f'        <article class="plan{" best" if best else ""}">' + (f'<p class="badge">{badge}</p>' if badge else ""))
        w(f'          <h3>{h}</h3><p class="pdesc">{d}</p>')
        w(f'          <p class="price"><b>{price}</b><span>{unit}</span></p>')
        w(f'          <a class="btn {"btn-y" if best else "btn-line"}" href="/api/dl?app=missax" data-apk>{t["p_btn"]}</a>')
        w('          <ul>' + "".join(f"<li>{svg('check')}{x}</li>" for x in items) + '</ul>')
        w('        </article>')
    w(f'''      </div>
      <p class="note center">{t["p_note"]}</p>
    </div>
  </section>

  <section class="sec soft" id="installer">
    <div class="wrap">
      <div class="head center rise"><p class="kick">{t["i_kick"]}</p><h2>{t["i_h"]}</h2><p>{t["i_p"]}</p></div>
      <div class="steps rise">''')
    for ic, h, lis in t["steps"]:
        w(f'        <article class="step"><h3><span class="ico">{svg(ic)}</span>{h}</h3><ol>' + "".join(f"<li>{x}</li>" for x in lis) + '</ol></article>')
    w(f'''      </div>
      <details class="fix rise" id="depannage">
        <summary>{t["fix_h"]}</summary>
        <ul>''')
    for x in t["fix"]:
        w(f'          <li>{x}</li>')
    w(f'''        </ul>
        <p class="more">{t["fix_more"]}</p>
      </details>
      <p class="warn-old" data-android-warn hidden>{t["warn"]}</p>
      <div class="cta center"><a class="btn btn-y btn-lg" id="download-btn-2" href="/api/dl?app=missax">{svg("down")}{t["dl_apk"]}</a></div>
    </div>
  </section>

  <section class="sec" id="questions">
    <div class="wrap faq-wrap">
      <div class="head rise"><p class="kick">{t["q_kick"]}</p><h2>{t["q_h"]}</h2><p>{t["q_p"]}</p></div>
      <div class="faq rise">''')
    for q, a in t["faq"]:
        w(f'        <details><summary>{q}</summary><p>{a}</p></details>')
    w(f'''      </div>
    </div>
  </section>

  <section class="final">
    <div class="wrap">
      <div class="final-box rise">
        <div><h2>{t["fin_h"]}</h2><p>{t["fin_p"]}</p></div>
        <a class="btn btn-dark btn-lg" href="/api/dl?app=missax" data-apk>{svg("down")}{t["dl_apk"]}</a>
      </div>
    </div>
  </section>
</main>

<footer class="foot">
  <div class="wrap">
    <div class="foot-top">
      <div class="foot-about">
        <img src="{b}assets/x/logo-missax-480.webp" alt="{t["logo_alt"]}" width="126" height="56" loading="lazy">
        <p>{t["foot_about"]}</p>
      </div>''')
    for h, links in t["foot_cols"]:
        w(f'      <nav aria-label="{h}"><h2>{h}</h2>' + "".join(f'<a href="{href}">{lab}</a>' for href, lab in links) + '</nav>')
    w(f'''    </div>
    <div class="foot-bottom">
      <p>{t["foot_small"]}</p>
      <a class="lang" href="{t["other"]}" hreflang="{t["other_lang"]}">{t["other_title"]}</a>
    </div>
  </div>
</footer>

<script src="{b}app.js" defer></script>
<script src="{b}accueil.js" defer></script>
<script src="{b}mesure.js" defer></script>
</body>
</html>
''')
    out = "\n".join(o)
    if fr:  # espaces insécables : jamais de « » ? ! : seuls en début de ligne
        for a, z in (("« ", "«\u00a0"), (" »", "\u00a0»"), (" ?", "\u00a0?"), (" !", "\u00a0!"), (" : ", "\u00a0: ")):
            out = out.replace(a, z)
    return out


open(ROOT + "index.html", "w", encoding="utf-8").write(page("fr"))
open(ROOT + "en/index.html", "w", encoding="utf-8").write(page("en"))
print("ok")
