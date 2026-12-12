-- Base D1 « missatv » : essais, abonnements et paiements de MISSA TV 360 PLUS.
-- Appliquée à chaque publication (instructions idempotentes).

CREATE TABLE IF NOT EXISTS devices (
  id              TEXT PRIMARY KEY,      -- empreinte SHA-256 envoyée par l'appli (jamais l'ID brut)
  code            TEXT NOT NULL UNIQUE,  -- code court affiché à l'écran, ex. MISSA-7K2Q9P
  first_seen      INTEGER NOT NULL,      -- début de l'essai (ms)
  last_seen       INTEGER NOT NULL,
  subscription_id TEXT,
  model           TEXT
);
CREATE INDEX IF NOT EXISTS devices_subscription ON devices(subscription_id);

CREATE TABLE IF NOT EXISTS subscriptions (
  id          TEXT PRIMARY KEY,
  owner_code  TEXT NOT NULL,             -- code de l'appareil qui a payé en premier
  expires_at  INTEGER NOT NULL,
  created_at  INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS payments (
  external_id  TEXT PRIMARY KEY,         -- notre identifiant (MTB- SebPay, CHW- Chariow, MTV- ancien KPay)
  device_id    TEXT NOT NULL,
  plan         TEXT NOT NULL,
  amount       INTEGER NOT NULL,
  currency     TEXT NOT NULL,
  kpay_ref     TEXT,                     -- référence du prestataire (session SebPay cs_…) ; nom historique
  status       TEXT NOT NULL,            -- PENDING, COMPLETED, FAILED, CANCELLED
  is_test      INTEGER NOT NULL DEFAULT 0,
  created_at   INTEGER NOT NULL,
  completed_at INTEGER,
  last_check   INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS payments_device ON payments(device_id, status);

-- Tentatives ratées d'association d'un 2e appareil (anti-devinette des codes) :
-- au plus 10 par appareil et par heure.
CREATE TABLE IF NOT EXISTS link_attempts (
  code  TEXT NOT NULL,
  at    INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS link_attempts_code ON link_attempts(code, at);

-- Téléchargements de l'APK depuis le bouton du site (/api/dl) : date et pays seulement.
CREATE TABLE IF NOT EXISTS downloads (
  at       INTEGER NOT NULL,
  country  TEXT
);
CREATE INDEX IF NOT EXISTS downloads_at ON downloads(at);

-- 4.9.8 : version téléchargée depuis le site (complete ou legere), sans autre donnée.
CREATE TABLE IF NOT EXISTS download_variants (
  at       INTEGER NOT NULL,
  variant  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS download_variants_at ON download_variants(at);

-- Provenance des téléchargements (lien suivi avec ?src=facebook, whatsapp...), sans cookie.
CREATE TABLE IF NOT EXISTS download_sources (
  at       INTEGER NOT NULL,
  source   TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS download_sources_at ON download_sources(at);

-- Signe de vie quotidien envoyé en arrière-plan par l'appli (4.9.2 et plus), même si elle
-- n'est pas ouverte : distingue « appli encore installée » de « désinstallée ».
-- Réglages du serveur (clé de signature des jetons d'accès, créée au premier usage).
CREATE TABLE IF NOT EXISTS settings (
  key    TEXT PRIMARY KEY,
  value  TEXT NOT NULL
);

-- Demandes de contenus protégés, par jour, avec ou sans jeton valide (voir lib/gate.js).
CREATE TABLE IF NOT EXISTS content_access (
  day   TEXT NOT NULL,
  kind  TEXT NOT NULL,
  ok    INTEGER NOT NULL,
  n     INTEGER NOT NULL,
  PRIMARY KEY (day, kind, ok)
);

CREATE TABLE IF NOT EXISTS device_pings (
  id         TEXT PRIMARY KEY,           -- même empreinte que devices.id
  last_ping  INTEGER NOT NULL,
  version    TEXT
);
CREATE INDEX IF NOT EXISTS devices_first_seen ON devices(first_seen);
CREATE INDEX IF NOT EXISTS devices_last_seen ON devices(last_seen);

-- Messages des utilisateurs (« Aide et contact » de l'appli, page Contact du site).
CREATE TABLE IF NOT EXISTS tickets (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  at           INTEGER NOT NULL,
  code         TEXT,                     -- code de l'appareil (absent depuis le site)
  category     TEXT NOT NULL,            -- probleme, paiement, contenu, suggestion, autre
  message      TEXT NOT NULL,
  contact      TEXT,                     -- WhatsApp, téléphone ou e-mail laissé par l'utilisateur
  app_version  TEXT,
  model        TEXT,
  source       TEXT NOT NULL,            -- app ou site
  status       TEXT NOT NULL DEFAULT 'open'
);
CREATE INDEX IF NOT EXISTS tickets_status ON tickets(status, at);
CREATE INDEX IF NOT EXISTS tickets_code ON tickets(code, at);

-- Annonces affichées à tous dans l'application (page /admin/ : publier, arrêter).
-- Une seule active à la fois ; ends_at nul = jusqu'à l'arrêt.
CREATE TABLE IF NOT EXISTS announcements (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  at         INTEGER NOT NULL,
  title      TEXT NOT NULL,
  message    TEXT NOT NULL,
  link       TEXT,
  ends_at    INTEGER,
  active     INTEGER NOT NULL DEFAULT 1
);
CREATE INDEX IF NOT EXISTS announcements_active ON announcements(active, id);

-- Appareils retirés d'un abonnement par l'abonné (« Mes appareils ») : 3 au plus par 30 jours.
CREATE TABLE IF NOT EXISTS device_detaches (
  subscription_id TEXT NOT NULL,
  device_code     TEXT NOT NULL,
  by_code         TEXT NOT NULL,
  at              INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS device_detaches_sub ON device_detaches(subscription_id, at);

-- Plantages de l'application (4.9.4 et plus), envoyés au redémarrage suivant, sans identifiant
-- de l'appareil : version, modèle, Android, type d'arrêt et trace de l'erreur.
CREATE TABLE IF NOT EXISTS crashes (
  id       INTEGER PRIMARY KEY AUTOINCREMENT,
  at       INTEGER NOT NULL,
  version  TEXT,
  android  TEXT,
  model    TEXT,
  kind     TEXT NOT NULL,                -- java, memoire, natif, bloquee, autre
  screen   TEXT,                         -- écran ouvert au moment de l'arrêt, si connu
  trace    TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS crashes_at ON crashes(at);

-- Détails des appareils pour la liste de l'administration (4.9.6) : version de l'appli et
-- d'Android, pays (donné par Cloudflare d'après la connexion ; l'adresse IP n'est pas gardée).
CREATE TABLE IF NOT EXISTS device_info (
  id          TEXT PRIMARY KEY,          -- même empreinte que devices.id
  version     TEXT,
  android     TEXT,
  country     TEXT,
  updated_at  INTEGER NOT NULL
);

-- 4.9.8 : appareils bloqués à la main depuis MISSA Admin (accès jugé non valide). L'appli
-- affiche alors un message et ne reçoit plus de jeton d'accès aux contenus.
CREATE TABLE IF NOT EXISTS device_bans (
  id    TEXT PRIMARY KEY,                -- même empreinte que devices.id
  at    INTEGER NOT NULL,
  note  TEXT
);

-- Client qui a payé (nom, e-mail, téléphone saisis sur la page SebPay), un enregistrement par
-- paiement réussi. Sert au support : retrouver et contacter un abonné.
CREATE TABLE IF NOT EXISTS payment_customers (
  external_id  TEXT PRIMARY KEY,         -- paiement (payments.external_id)
  device_id    TEXT NOT NULL,            -- appareil qui a payé
  name         TEXT,
  email        TEXT,
  phone        TEXT,
  at           INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS payment_customers_device ON payment_customers(device_id, at);

-- MISSA X TV (cloudflare/lib/missax.js) -------------------------------------------------------

-- Bannières publicitaires créées depuis l'administration, montrées dans le carrousel d'accueil.
-- Images dans R2 : promos/<id>-wide (16:9) et promos/<id>-mobile (facultative).
CREATE TABLE IF NOT EXISTS promos (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  title          TEXT NOT NULL,
  subtitle       TEXT,
  cta            TEXT,                   -- texte du bouton
  text_in_image  INTEGER NOT NULL DEFAULT 0, -- 1 : le texte est déjà dans l'image
  action         TEXT NOT NULL DEFAULT 'none', -- none, url, universe, search, channel, subscribe
  action_value   TEXT,
  universes      TEXT NOT NULL DEFAULT 'home', -- liste séparée par des virgules
  lang           TEXT NOT NULL DEFAULT 'all',  -- fr, en, all
  audience       TEXT NOT NULL DEFAULT 'all',  -- all, trial, subscribed, unpaid
  position       INTEGER NOT NULL DEFAULT 2,   -- place dans le carrousel (1 à 8)
  priority       INTEGER NOT NULL DEFAULT 50,
  starts_at      INTEGER,
  ends_at        INTEGER,
  active         INTEGER NOT NULL DEFAULT 1,
  has_mobile     INTEGER NOT NULL DEFAULT 0,
  updated_at     INTEGER NOT NULL,
  created_at     INTEGER NOT NULL
);

-- Affichages et clics par bannière et par jour (AAAA-MM-JJ).
CREATE TABLE IF NOT EXISTS promo_stats (
  promo_id  INTEGER NOT NULL,
  day       TEXT NOT NULL,
  views     INTEGER NOT NULL DEFAULT 0,
  clicks    INTEGER NOT NULL DEFAULT 0,
  UNIQUE (promo_id, day)
);

-- E-mail ou WhatsApp laissé volontairement par l'utilisateur (consentement obligatoire).
CREATE TABLE IF NOT EXISTS user_contacts (
  device_id   TEXT PRIMARY KEY,
  type        TEXT NOT NULL,             -- email, whatsapp
  value       TEXT NOT NULL,
  country     TEXT,
  lang        TEXT,
  consent     INTEGER NOT NULL DEFAULT 1,
  source      TEXT,                      -- app, qr
  app         TEXT,
  created_at  INTEGER NOT NULL,
  updated_at  INTEGER NOT NULL,
  changes     INTEGER NOT NULL DEFAULT 0
);

-- Temps d'abonnement reporté de MISSA TV 360 PLUS vers MISSA X TV par l'administrateur.
CREATE TABLE IF NOT EXISTS device_transfers (
  from_device      TEXT NOT NULL,
  to_device        TEXT NOT NULL,
  subscription_id  TEXT,
  ms               INTEGER NOT NULL DEFAULT 0,
  at               INTEGER NOT NULL
);

-- Appareils MISSA X TV de test de l'administrateur, apparus avant l'arrêt définitif de
-- MISSA TV 360 PLUS (réglage settings.legacy_cutoff) : ils restent utilisables.
CREATE TABLE IF NOT EXISTS legacy_exceptions (
  device_id  TEXT PRIMARY KEY,
  at         INTEGER NOT NULL
);

-- Message personnel de l'administrateur à un appareil (affiché une fois dans MISSA X TV).
CREATE TABLE IF NOT EXISTS device_messages (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id   TEXT NOT NULL,
  title       TEXT NOT NULL,
  body        TEXT NOT NULL,
  link        TEXT,
  created_at  INTEGER NOT NULL,
  read_at     INTEGER
);
CREATE INDEX IF NOT EXISTS device_messages_device ON device_messages(device_id, read_at);

-- MISSA X TV : application de chaque appareil, téléchargement et plantage. Les statistiques de
-- MISSA X Admin ne comptent que MISSA X TV, à partir de son premier téléchargement sur le site
-- (settings.missax_stats_since). Les appareils de l'ancienne appli restent servis normalement
-- et visibles dans la liste des appareils, hors statistiques.
CREATE TABLE IF NOT EXISTS device_apps (
  id   TEXT PRIMARY KEY,                 -- même empreinte que devices.id
  app  TEXT NOT NULL,                    -- missax
  at   INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS download_apps (
  at       INTEGER NOT NULL,             -- même instant que downloads.at
  app      TEXT NOT NULL,
  country  TEXT
);
CREATE INDEX IF NOT EXISTS download_apps_at ON download_apps (at);
CREATE TABLE IF NOT EXISTS crash_apps (
  crash_id  INTEGER PRIMARY KEY,         -- crashes.id
  app       TEXT NOT NULL
);

-- Clé d'appareil (Keystore Android) de MISSA X TV 1.0.6+ : voir lib/security.js.
CREATE TABLE IF NOT EXISTS device_keys (
  id            TEXT PRIMARY KEY,          -- même empreinte que devices.id
  pubkey        TEXT NOT NULL,             -- clé publique EC P-256 (SPKI, base64url)
  registered_at INTEGER NOT NULL,
  changed_at    INTEGER NOT NULL DEFAULT 0,
  changes       INTEGER NOT NULL DEFAULT 0, -- remplacements (réinstallations, ou partage d'identifiant)
  last_ts       INTEGER NOT NULL DEFAULT 0, -- dernier horodatage signé (anti-rejeu)
  last_seen     INTEGER NOT NULL DEFAULT 0
);

-- Version minimale de MISSA X TV : abonnés en cours au basculement, gardés jusqu'à l'échéance
-- de cet abonnement (lib/minversion.js).
CREATE TABLE IF NOT EXISTS version_exceptions (
  device_id TEXT PRIMARY KEY,
  until     INTEGER NOT NULL,
  at        INTEGER NOT NULL
);

-- Clés de licence achetées sur la boutique Chariow (clients hors d'Afrique, carte bancaire) :
-- chaque clé n'est utilisée qu'une fois, pour l'appareil qui l'a saisie.
CREATE TABLE IF NOT EXISTS chariow_redemptions (
  license_key      TEXT PRIMARY KEY,      -- clé saisie, ex. PS5T-2GW5-B5AZ-Z0UK
  license_id       TEXT,                  -- identifiant Chariow (license_...)
  product_id       TEXT,                  -- produit Chariow (prd_...)
  days             INTEGER NOT NULL,
  device_id        TEXT NOT NULL,
  subscription_id  TEXT,
  customer_email   TEXT,
  amount           INTEGER NOT NULL DEFAULT 0,
  currency         TEXT,
  redeemed_at      INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS chariow_redemptions_device ON chariow_redemptions(device_id);
