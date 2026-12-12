// MISSA X TV — page d'accueil : la TV et le téléphone de l'ouverture changent d'univers ensemble
// (barre d'univers cliquable, halo flouté de l'écran en cours), vitrine des 12 univers, menu qui
// suit le défilement, lecteur vidéo.
(function () {
  "use strict";
  var reduce = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  // ---- Soulignement jaune qui glisse sous l'onglet actif (menu et barre des univers).
  function placeInk(box, el, width) {
    var ink = box && box.querySelector(".ink");
    if (!ink || !el) return;
    var w = Math.min(width, el.offsetWidth);
    ink.style.setProperty("--x", (el.offsetLeft + (el.offsetWidth - w) / 2) + "px");
    ink.style.setProperty("--w", w);
    if (!box.classList.contains("has-ink")) {
      box.classList.add("has-ink");
      void ink.offsetWidth; // première position sans glissement
    }
    ink.classList.add("moving");
  }
  // Fait défiler une barre (sur téléphone) pour garder l'onglet actif visible, sans bouger la page.
  function keepVisible(box, el) {
    if (!box || !el || box.scrollWidth <= box.clientWidth) return;
    var left = el.offsetLeft - (box.clientWidth - el.offsetWidth) / 2;
    if (box.scrollTo) box.scrollTo({ left: left, behavior: reduce ? "auto" : "smooth" });
    else box.scrollLeft = left;
  }

  // ---- En-tête : filet dès qu'on a défilé, et onglet de la section visible souligné.
  var bar = document.querySelector("[data-bar]");
  if (bar) {
    var onScroll = function () { bar.classList.toggle("scrolled", window.scrollY > 8); };
    window.addEventListener("scroll", onScroll, { passive: true });
    onScroll();
  }
  var spies = document.querySelectorAll("[data-spy]");
  if (spies.length && "IntersectionObserver" in window) {
    var byId = {};
    for (var s = 0; s < spies.length; s++) byId[spies[s].getAttribute("data-spy")] = spies[s];
    var spyIo = new IntersectionObserver(function (entries) {
      entries.forEach(function (e) {
        if (!e.isIntersecting) return;
        for (var k in byId) byId[k].classList.toggle("on", k === e.target.id);
        placeInk(menu, byId[e.target.id], 28);
        menu.classList.remove("ink-off");
      });
    }, { rootMargin: "-45% 0px -50% 0px" });
    var menu = spies[0].parentNode;
    // En haut de page (ouverture), aucun onglet du menu n'est actif.
    var top = document.querySelector("[data-hero]");
    if (top) new IntersectionObserver(function (en) {
      if (en[0].isIntersecting) {
        menu.classList.add("ink-off");
        for (var k in byId) byId[k].classList.remove("on");
      }
    }, { rootMargin: "-45% 0px -50% 0px" }).observe(top);
    for (var id in byId) { var sec = document.getElementById(id); if (sec) spyIo.observe(sec); }
  }

  // ---- Ouverture : un univers toutes les 5 s sur la TV et le téléphone.
  var screens = document.querySelector("[data-hero-screens]");
  var tabsBox = document.querySelector("[data-hero-tabs]");
  var ambient = document.querySelector("[data-ambient]");
  if (screens && tabsBox) {
    var tvShots = screens.querySelectorAll(".tv img");
    var telShots = screens.querySelectorAll(".phone img");
    var tabs = tabsBox.querySelectorAll("button");
    var DUR = 5000, i = 0, timer = null;
    var ambBase = ambient ? ambient.getAttribute("src").replace(/[^/]*$/, "") : "";
    tabsBox.style.setProperty("--dur", DUR + "ms");
    var setAmbient = function (key) {
      if (!ambient) return;
      ambient.classList.add("fade");
      setTimeout(function () {
        ambient.src = ambBase + key + "-mini.webp";
        ambient.onload = function () { ambient.classList.remove("fade"); };
      }, 450);
    };
    var show = function (n) {
      tvShots[i].classList.remove("on");
      telShots[i].classList.remove("on");
      tabs[i].classList.remove("on");
      tabs[i].setAttribute("aria-pressed", "false");
      i = (n + tabs.length) % tabs.length;
      tvShots[i].classList.add("on");
      telShots[i].classList.add("on");
      tabs[i].classList.add("on");
      tabs[i].setAttribute("aria-pressed", "true");
      keepVisible(tabsBox, tabs[i]);
      setAmbient(tabs[i].getAttribute("data-key"));
    };
    var start = function () {
      if (tabs.length < 2) return;
      clearInterval(timer);
      tabsBox.classList.add("run");
      timer = setInterval(function () { if (!document.hidden) show(i + 1); }, DUR);
    };
    for (var t = 0; t < tabs.length; t++) {
      tabs[t].addEventListener("click", function () {
        show(+this.getAttribute("data-go"));
        // Relance la barre jaune de l'univers choisi.
        tabsBox.classList.remove("run"); void tabsBox.offsetWidth; start();
      });
    }
    start();
  }

  // ---- Vitrine des 12 univers : la TV et le téléphone montrent l'univers choisi.
  var viewer = document.querySelector("[data-viewer]");
  var tvImg = viewer && viewer.querySelector(".tv img");
  var telImg = viewer && viewer.querySelector(".phone img");
  var nameEl = document.querySelector("[data-viewer-name]");
  var descEl = document.querySelector("[data-viewer-desc]");
  var unis = document.querySelectorAll("[data-uni]");
  var base = tvImg ? tvImg.getAttribute("src").replace(/[^/]*$/, "") : "";
  var tvWord = tvImg ? tvImg.alt.split(" : ")[0] : "";
  var telWord = telImg ? telImg.alt.split(" : ")[0] : "";
  function load(src) {
    return new Promise(function (ok) { var im = new Image(); im.onload = im.onerror = ok; im.src = src; });
  }
  var uniBar = unis.length ? unis[0].parentNode : null;
  var current = 0;
  for (var c = 0; c < unis.length; c++) if (unis[c].classList.contains("on")) current = c;
  function select(btn) {
    var idx = Array.prototype.indexOf.call(unis, btn);
    var dir = idx >= current ? "enter-r" : "enter-l";
    current = idx;
    placeInk(uniBar, btn, 36);
    keepVisible(uniBar, btn);
    var key = btn.getAttribute("data-uni");
    var name = btn.getAttribute("data-name");
    if (nameEl) nameEl.textContent = name;
    if (descEl) descEl.textContent = btn.getAttribute("data-desc");
    for (var u = 0; u < unis.length; u++) {
      var on = unis[u] === btn;
      unis[u].classList.toggle("on", on);
      unis[u].setAttribute("aria-pressed", on ? "true" : "false");
    }
    if (!tvImg || !telImg) return;
    var tvSrc = base + key + ".webp", telSrc = base + "tel-" + key + ".webp";
    if (tvImg.getAttribute("src") === tvSrc) return;
    viewer.classList.add("loading");
    Promise.all([load(tvSrc), load(telSrc)]).then(function () {
      tvImg.src = tvSrc; tvImg.alt = tvWord + " : " + name;
      telImg.src = telSrc; telImg.alt = telWord + " : " + name;
      viewer.classList.remove("loading", "enter-l", "enter-r");
      void viewer.offsetWidth; // relance l'entrée des écrans
      viewer.classList.add(dir);
    });
  }
  for (var b = 0; b < unis.length; b++) {
    unis[b].addEventListener("click", function () { select(this); });
  }
  if (uniBar) placeInk(uniBar, unis[current], 36);
  window.addEventListener("resize", function () {
    if (uniBar) placeInk(uniBar, unis[current], 36);
    var on = document.querySelector("[data-spy].on");
    if (on) placeInk(on.parentNode, on, 28);
  });

  // ---- Fonctions : le téléphone rejoint la TV quand la ligne arrive à l'écran.
  var rows = document.querySelectorAll(".row");
  if ("IntersectionObserver" in window) {
    var rowIo = new IntersectionObserver(function (entries) {
      entries.forEach(function (e) {
        if (e.isIntersecting) { e.target.classList.remove("wait"); rowIo.unobserve(e.target); }
      });
    }, { rootMargin: "0px 0px -15% 0px" });
    for (var r = 0; r < rows.length; r++) {
      // Seulement les lignes encore sous l'écran : rien ne disparaît sous les yeux.
      if (rows[r].getBoundingClientRect().top > window.innerHeight) {
        rows[r].classList.add("wait");
        rowIo.observe(rows[r]);
      }
    }
  }


  // ---- 3D : appareils en perspective qui suivent la souris (ouverture) ou le défilement,
  // cartes qui s'inclinent vers le pointeur. Seulement transform, une mise à jour par image.
  var fine = window.matchMedia && window.matchMedia("(hover: hover) and (pointer: fine)").matches;
  var amp = reduce ? 0.5 : 1;
  var setTilt = function (el, rx, ry) {
    el.style.setProperty("--rx", (rx * amp).toFixed(2) + "deg");
    el.style.setProperty("--ry", (ry * amp).toFixed(2) + "deg");
    el.style.setProperty("--gx", (50 - ry * 4 * amp).toFixed(1) + "%");
  };
  var heroPair = document.querySelector(".pair-hero");
  var REST = [4, -12]; // pose de repos : tournée vers le texte
  if (heroPair) {
    setTilt(heroPair, REST[0], REST[1]);
    var stage = document.querySelector("[data-hero]");
    if (fine && stage) {
      var raf = 0, px = 0, py = 0;
      stage.addEventListener("pointermove", function (e) {
        var r = heroPair.getBoundingClientRect();
        px = Math.max(-1, Math.min(1, (e.clientX - (r.left + r.width / 2)) / (r.width / 1.2)));
        py = Math.max(-1, Math.min(1, (e.clientY - (r.top + r.height / 2)) / (r.height / 1.2)));
        heroPair.classList.remove("tilt-ease");
        if (!raf) raf = requestAnimationFrame(function () { raf = 0; setTilt(heroPair, REST[0] - py * 7, REST[1] + px * 14); });
      });
      stage.addEventListener("pointerleave", function () {
        heroPair.classList.add("tilt-ease");
        setTilt(heroPair, REST[0], REST[1]);
      });
    }
  }
  // Autres paires : pivotent doucement en traversant l'écran (marche aussi au doigt).
  var scrollPairs = document.querySelectorAll(".row .pair, .show .pair");
  if (scrollPairs.length) {
    var sraf = 0;
    var onScroll = function () {
      sraf = 0;
      var vh = window.innerHeight;
      for (var s = 0; s < scrollPairs.length; s++) {
        var el = scrollPairs[s], r = el.getBoundingClientRect();
        if (r.bottom < -100 || r.top > vh + 100) continue;
        var t = Math.max(-1, Math.min(1, ((r.top + r.height / 2) - vh / 2) / (vh / 2))); // -1 haut, 1 bas
        var side = el.closest(".flip") ? 1 : -1;
        setTilt(el, t * 8, side * (6 + t * 10));
      }
    };
    window.addEventListener("scroll", function () { if (!sraf) sraf = requestAnimationFrame(onScroll); }, { passive: true });
    window.addEventListener("resize", onScroll);
    onScroll();
  }
  if (fine) {
    var cards = document.querySelectorAll(".feat, .plan, .step");
    for (var cc = 0; cc < cards.length; cc++) {
      var card = cards[cc];
      card.classList.add("card3d");
      card.addEventListener("pointermove", function (e) {
        var r = this.getBoundingClientRect();
        var x = (e.clientX - r.left) / r.width, y = (e.clientY - r.top) / r.height;
        this.classList.add("hot");
        this.style.setProperty("--cry", ((x - .5) * 10 * amp).toFixed(2) + "deg");
        this.style.setProperty("--crx", ((.5 - y) * 8 * amp).toFixed(2) + "deg");
        this.style.setProperty("--mx", (x * 100).toFixed(1) + "%");
        this.style.setProperty("--my", (y * 100).toFixed(1) + "%");
      });
      card.addEventListener("pointerleave", function () {
        this.classList.remove("hot");
        this.style.setProperty("--cry", "0deg");
        this.style.setProperty("--crx", "0deg");
        this.style.setProperty("--my", "-40%");
      });
    }
  }

  // ---- Chiffres : comptent jusqu'à leur valeur la première fois qu'on les voit.
  var nums = document.querySelectorAll(".nums b");
  var lang = document.documentElement.lang || "fr";
  if (nums.length && "IntersectionObserver" in window && window.requestAnimationFrame) {
    var countIo = new IntersectionObserver(function (entries) {
      entries.forEach(function (e) {
        if (!e.isIntersecting) return;
        countIo.unobserve(e.target);
        var el = e.target, text = el.textContent;
        var m = /^([^0-9]*)([0-9][0-9\s,.\u00a0\u202f]*[0-9]|[0-9])(.*)$/.exec(text);
        if (!m) return;
        var target = parseInt(m[2].replace(/[^0-9]/g, ""), 10);
        if (!(target > 1)) return;
        var t0 = null, DUR = 1200;
        var step = function (now) {
          if (t0 === null) t0 = now;
          var p = Math.min(1, (now - t0) / DUR);
          var v = Math.round(target * (1 - Math.pow(1 - p, 3)));
          el.textContent = p < 1 ? m[1] + v.toLocaleString(lang) + m[3] : text;
          if (p < 1) requestAnimationFrame(step);
        };
        requestAnimationFrame(step);
      });
    }, { threshold: .6 });
    for (var n = 0; n < nums.length; n++) countIo.observe(nums[n]);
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
})();
