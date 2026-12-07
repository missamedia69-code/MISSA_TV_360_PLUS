// MISSA X TV — page d'accueil : écrans qui défilent dans le téléviseur de l'ouverture (avec
// onglets cliquables), vitrine des univers, lecteur vidéo, en-tête au défilement, apparition douce.
(function () {
  "use strict";
  var reduce = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  // ---- En-tête : filet dès qu'on a défilé.
  var bar = document.querySelector("[data-bar]");
  if (bar) {
    var onScroll = function () { bar.classList.toggle("scrolled", window.scrollY > 8); };
    window.addEventListener("scroll", onScroll, { passive: true });
    onScroll();
  }

  // ---- Téléviseur de l'ouverture : un écran toutes les 4,5 s, onglets cliquables.
  var hero = document.querySelector("[data-hero-tv]");
  var tabsBox = document.querySelector("[data-hero-tabs]");
  if (hero && tabsBox) {
    var shots = hero.querySelectorAll("img");
    var tabs = tabsBox.querySelectorAll("button");
    var DUR = 4500, i = 0, timer = null;
    tabsBox.style.setProperty("--dur", DUR + "ms");
    var show = function (n) {
      shots[i].classList.remove("on");
      tabs[i].classList.remove("on");
      tabs[i].setAttribute("aria-pressed", "false");
      i = (n + shots.length) % shots.length;
      shots[i].classList.add("on");
      tabs[i].classList.add("on");
      tabs[i].setAttribute("aria-pressed", "true");
    };
    var start = function () {
      if (reduce || shots.length < 2) return;
      clearInterval(timer);
      tabsBox.classList.add("run");
      timer = setInterval(function () { if (!document.hidden) show(i + 1); }, DUR);
    };
    for (var t = 0; t < tabs.length; t++) {
      tabs[t].addEventListener("click", function () {
        show(+this.getAttribute("data-go"));
        // Relance la barre de progression de l'onglet choisi.
        tabsBox.classList.remove("run"); void tabsBox.offsetWidth; start();
      });
    }
    start();
  }

  // ---- Vitrine des univers.
  var big = document.querySelector("[data-viewer]");
  var bigImg = big && big.querySelector("img");
  var nameEl = document.querySelector("[data-viewer-name]");
  var descEl = document.querySelector("[data-viewer-desc]");
  var unis = document.querySelectorAll("[data-uni]");
  var base = bigImg ? bigImg.getAttribute("src").replace(/[^/]*$/, "") : "";
  function select(btn) {
    var key = btn.getAttribute("data-uni");
    var src = base + key + ".webp";
    if (nameEl) nameEl.textContent = btn.getAttribute("data-name");
    if (descEl) descEl.textContent = btn.getAttribute("data-desc");
    for (var u = 0; u < unis.length; u++) {
      var on = unis[u] === btn;
      unis[u].classList.toggle("on", on);
      unis[u].setAttribute("aria-pressed", on ? "true" : "false");
    }
    if (!bigImg || bigImg.getAttribute("src") === src) return;
    bigImg.classList.remove("on");
    var img = new Image();
    img.onload = function () {
      bigImg.src = src;
      bigImg.alt = "MISSA X TV — " + btn.getAttribute("data-name");
      bigImg.classList.add("on");
    };
    img.src = src;
  }
  for (var b = 0; b < unis.length; b++) {
    unis[b].addEventListener("click", function () { select(this); });
  }

  // ---- Vidéo : grand bouton de lecture, puis commandes natives.
  var vbox = document.querySelector("[data-video]");
  if (vbox) {
    var video = vbox.querySelector("video");
    var play = vbox.querySelector("[data-play]");
    play.addEventListener("click", function () {
      vbox.classList.add("playing");
      video.controls = true;
      var p = video.play();
      if (p && p.catch) p.catch(function () {});
    });
  }

  // ---- Apparition douce des sections.
  var rise = document.querySelectorAll(".rise");
  if (!("IntersectionObserver" in window) || reduce) {
    for (var r = 0; r < rise.length; r++) rise[r].classList.add("in");
  } else {
    var io = new IntersectionObserver(function (entries) {
      entries.forEach(function (e) { if (e.isIntersecting) { e.target.classList.add("in"); io.unobserve(e.target); } });
    }, { rootMargin: "0px 0px -8% 0px" });
    for (var s = 0; s < rise.length; s++) io.observe(rise[s]);
  }
})();
