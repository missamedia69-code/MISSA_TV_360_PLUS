// MISSA X TV — site vitrine.
// Lit la dernière version publiée (/api/version, serveur du site) pour afficher son numéro,
// sa taille et sa date. Sans réponse, les boutons gardent leur lien /api/dl : rien ne casse.

(function () {
  "use strict";

  var EN = (document.documentElement.lang || "fr").toLowerCase().indexOf("en") === 0;
  var T = EN
    ? { locale: "en-GB", mb: " MB", version: "Version ", published: "released on ", android: "Android 6 and later",
        downloads: function (n) { return n + (n === "1" ? " download" : " downloads"); } }
    : { locale: "fr-FR", mb: " Mo", version: "Version ", published: "publiée le ", android: "Android 6 et plus",
        downloads: function (n) { return n + (n === "1" ? " téléchargement" : " téléchargements"); } };
  var API = "/api/version?app=missax";

  // L'adresse de la page, à saisir dans l'application Downloader sur une TV.
  var siteUrl = document.getElementById("site-url");
  if (siteUrl && location.host) {
    siteUrl.textContent = (location.host + location.pathname).replace(/index\.html$/, "").replace(/\/$/, "");
  }

  function formatSize(bytes) {
    if (!bytes) return "";
    var mb = (bytes / (1024 * 1024)).toFixed(1);
    return (EN ? mb : mb.replace(".", ",")) + T.mb;
  }

  function formatDate(iso) {
    try {
      return new Date(iso).toLocaleDateString(T.locale, { day: "numeric", month: "long", year: "numeric" });
    } catch (e) {
      return "";
    }
  }

  // Android 5 ou plus ancien : l'application ne peut pas s'installer, on le dit tout de suite.
  // (Les navigateurs récents annoncent toujours « Android 10 » : seuls les vieux appareils
  // donnent leur vraie version, ce qui suffit ici.)
  var droid = /Android (\d+)(?:\.(\d+))?/.exec(navigator.userAgent || "");
  if (droid && parseInt(droid[1], 10) < 6) {
    var warns = document.querySelectorAll("[data-android-warn]");
    for (var w = 0; w < warns.length; w++) {
      var slot = warns[w].querySelector("[data-android-version]");
      if (slot) slot.textContent = droid[1] + (droid[2] ? "." + droid[2] : "");
      warns[w].hidden = false;
    }
  }

  if (!window.fetch) return;

  fetch(API)
    .then(function (res) { return res.ok ? res.json() : null; })
    .then(function (release) {
      if (!release || !release.version) return;

      // Les boutons gardent leur lien /api/dl : le serveur compte le téléchargement puis
      // renvoie vers l'APK de la dernière version. Rien à changer ici.

      var meta = document.getElementById("release-meta");
      if (meta) {
        var parts = [T.version + String(release.version)];
        var size = formatSize(release.bytes);
        if (size) parts.push(size);
        // Taille attendue du fichier, rappelée dans « Installation impossible ».
        var sizeSlots = document.querySelectorAll("[data-apk-size]");
        for (var k = 0; size && k < sizeSlots.length; k++) sizeSlots[k].textContent = size;
        // 4.9.8 : version légère (processeur 64 bits) : sa taille, ou l'offre masquée si elle
        // n'a pas été publiée avec cette version.
        var light = release.abis && release.abis["arm64-v8a"];
        var lightSize = light ? formatSize(light.bytes) : "";
        var lightSlots = document.querySelectorAll("[data-apk-light-size]");
        for (var m = 0; lightSize && m < lightSlots.length; m++) lightSlots[m].textContent = lightSize;
        if (!light) {
          var offers = document.querySelectorAll("[data-light-offer]");
          for (var o = 0; o < offers.length; o++) offers[o].hidden = true;
        }
        var date = release.publishedAt ? formatDate(release.publishedAt) : "";
        if (date) parts.push(T.published + date);
        parts.push(T.android);
        meta.textContent = parts.join(" · ");
        meta.setAttribute("data-base", meta.textContent);
        showDownloads();
      }
    })
    .catch(function () { /* on garde le lien de secours */ });

  // Nombre de téléchargements (compté par le serveur à chaque appui sur « Télécharger »).
  var downloads = null;
  function showDownloads() {
    var meta = document.getElementById("release-meta");
    if (!meta || downloads === null || downloads < 1) return;
    var base = meta.getAttribute("data-base") || meta.textContent;
    meta.setAttribute("data-base", base);
    meta.textContent = base + " · " + T.downloads(downloads.toLocaleString(T.locale));
  }
  fetch("/api/stats")
    .then(function (res) { return res.ok ? res.json() : null; })
    .then(function (st) {
      if (!st || typeof st.downloads !== "number") return;
      downloads = st.downloads;
      showDownloads();
    })
    .catch(function () {});
})();
