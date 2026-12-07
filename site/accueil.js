// MISSA X TV — page d'accueil : défilement des captures dans le téléviseur de l'ouverture,
// visionneuse « Aperçu » (vignettes et cartes Univers), apparition douce des sections.
(function () {
  "use strict";
  var reduce = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  // ---- Téléviseur de l'ouverture : une capture toutes les 3,5 s.
  var hero = document.querySelector("[data-hero-tv]");
  if (hero) {
    var shots = hero.querySelectorAll("img");
    var label = document.querySelector("[data-hero-label]");
    var i = 0;
    var show = function (n) {
      shots[i].classList.remove("on");
      i = (n + shots.length) % shots.length;
      shots[i].classList.add("on");
      if (label) label.textContent = shots[i].getAttribute("data-label") || "";
    };
    if (label && shots[0]) label.textContent = shots[0].getAttribute("data-label") || "";
    if (!reduce && shots.length > 1) setInterval(function () { if (!document.hidden) show(i + 1); }, 3500);
  }

  // ---- Visionneuse « Aperçu ».
  var big = document.querySelector("[data-viewer]");
  var bigImg = big && big.querySelector("img");
  var bigLabel = document.querySelector("[data-viewer-label]");
  var thumbs = document.querySelectorAll("[data-shot]");
  var unis = document.querySelectorAll("[data-uni]");
  function select(key, scroll) {
    if (!bigImg) return;
    var t = document.querySelector('[data-shot="' + key + '"]');
    if (!t) return;
    bigImg.classList.remove("on");
    var src = t.getAttribute("data-src"), alt = t.getAttribute("data-alt") || "";
    var img = new Image();
    img.onload = function () { bigImg.src = src; bigImg.alt = alt; bigImg.classList.add("on"); };
    img.src = src;
    if (bigLabel) bigLabel.textContent = alt;
    for (var k = 0; k < thumbs.length; k++) {
      var on = thumbs[k] === t;
      thumbs[k].classList.toggle("on", on);
      thumbs[k].setAttribute("aria-pressed", on ? "true" : "false");
    }
    for (var u = 0; u < unis.length; u++) unis[u].classList.toggle("on", unis[u].getAttribute("data-uni") === key);
    if (scroll) document.getElementById("apercu").scrollIntoView({ behavior: reduce ? "auto" : "smooth", block: "start" });
  }
  for (var a = 0; a < thumbs.length; a++) {
    thumbs[a].addEventListener("click", function () { select(this.getAttribute("data-shot"), false); });
  }
  for (var b = 0; b < unis.length; b++) {
    unis[b].addEventListener("click", function () { select(this.getAttribute("data-uni"), true); });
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
