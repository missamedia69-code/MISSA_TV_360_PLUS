// MISSA X TV — mesure des publicités Meta (Facebook / Instagram).
//
// 1. Provenance des téléchargements, sans cookie : si la page est ouverte avec ?src=facebook
//    (ou depuis une pub Meta, qui ajoute fbclid), les boutons « Télécharger » envoient cette
//    provenance au serveur (/api/dl?src=...). Elle apparaît dans la page /admin/.
// 2. Pixel Meta, seulement si le visiteur clique « Accepter » sur le bandeau. Sans PIXEL_ID,
//    ni bandeau ni pixel : le site reste sans traceur.
//
// Le choix est gardé dans le navigateur (localStorage « missa-consent » : yes / no). Le bouton
// [data-consent-reset] de la page de confidentialité permet de le changer.

(function () {
  "use strict";

  // Identifiant du pixel (Gestionnaire d'événements Meta → Sources de données). Vide = désactivé.
  var PIXEL_ID = "1949482769368544";

  var KEY = "missa-consent";
  var EN = (document.documentElement.lang || "fr").toLowerCase().indexOf("en") === 0;
  var T = EN
    ? { title: "Measuring our ads", text: "With your consent, we use a Meta (Facebook) cookie to find out whether our ads brought you here. Nothing is added to the app.", more: "Learn more", href: "privacy.html", no: "Decline", yes: "Accept", reset: "Your choice has been cleared." }
    : { title: "Mesure de nos publicités", text: "Avec votre accord, nous utilisons un cookie de Meta (Facebook) pour savoir si nos publicités vous ont amené ici. Rien n'est ajouté dans l'application.", more: "En savoir plus", href: "confidentialite.html", no: "Refuser", yes: "Accepter", reset: "Votre choix a été effacé." };

  function get() { try { return localStorage.getItem(KEY); } catch (e) { return null; } }
  function set(v) { try { if (v) localStorage.setItem(KEY, v); else localStorage.removeItem(KEY); } catch (e) {} }

  // ---- 1. Provenance (?src=...) ajoutée aux liens de téléchargement
  var params = new URLSearchParams(location.search);
  var src = (params.get("src") || params.get("utm_source") || (params.get("fbclid") ? "facebook" : "") || "")
    .toLowerCase().replace(/[^a-z0-9_-]/g, "").slice(0, 24);
  var links = document.querySelectorAll('a[href$="/api/dl"], a[href$="/api/dl?app=missax"]');
  for (var i = 0; i < links.length; i++) {
    if (src) links[i].setAttribute("href", "/api/dl?app=missax&src=" + encodeURIComponent(src));
    links[i].addEventListener("click", function () {
      if (window.fbq) window.fbq("track", "Lead", { content_name: "APK" });
    });
  }

  // ---- Bouton « Modifier mon choix » (page de confidentialité)
  var resets = document.querySelectorAll("[data-consent-reset]");
  for (var r = 0; r < resets.length; r++) {
    resets[r].hidden = !PIXEL_ID;
    resets[r].addEventListener("click", function (ev) {
      ev.preventDefault();
      set(null);
      alert(T.reset);
      location.reload();
    });
  }

  if (!/^[0-9]{10,20}$/.test(PIXEL_ID)) return;

  // ---- 2. Pixel Meta (code officiel de Meta, chargé seulement après « Accepter »)
  function loadPixel() {
    if (window.fbq) return;
    /* eslint-disable */
    !function(f,b,e,v,n,t,s){if(f.fbq)return;n=f.fbq=function(){n.callMethod?
    n.callMethod.apply(n,arguments):n.queue.push(arguments)};if(!f._fbq)f._fbq=n;
    n.push=n;n.loaded=!0;n.version='2.0';n.queue=[];t=b.createElement(e);t.async=!0;
    t.src=v;s=b.getElementsByTagName(e)[0];s.parentNode.insertBefore(t,s)}(window,
    document,'script','https://connect.facebook.net/en_US/fbevents.js');
    /* eslint-enable */
    window.fbq("init", PIXEL_ID);
    window.fbq("track", "PageView");
  }

  var choice = get();
  if (choice === "yes") { loadPixel(); return; }
  if (choice === "no") return;

  // ---- Bandeau d'accord
  var box = document.createElement("div");
  box.className = "consent";
  box.setAttribute("role", "dialog");
  box.setAttribute("aria-live", "polite");
  box.setAttribute("aria-label", T.title);
  box.innerHTML =
    '<p class="consent-title"></p><p class="consent-text"><span></span> <a></a></p>' +
    '<div class="consent-actions"><button type="button" class="consent-no"></button>' +
    '<button type="button" class="consent-yes"></button></div>';
  box.querySelector(".consent-title").textContent = T.title;
  box.querySelector(".consent-text span").textContent = T.text;
  var more = box.querySelector(".consent-text a");
  more.textContent = T.more;
  more.href = T.href;
  box.querySelector(".consent-no").textContent = T.no;
  box.querySelector(".consent-yes").textContent = T.yes;
  box.querySelector(".consent-no").addEventListener("click", function () { set("no"); box.remove(); });
  box.querySelector(".consent-yes").addEventListener("click", function () { set("yes"); box.remove(); loadPixel(); });
  document.body.appendChild(box);
})();
