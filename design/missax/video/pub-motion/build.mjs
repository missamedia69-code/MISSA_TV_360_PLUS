// Génère index.html dans l'un des trois formats (16:9, 9:16, 1:1) à partir d'un seul modèle.
// Modifier ce fichier, puis : node build.mjs 16x9 | 9x16 | 1x1
import { writeFileSync } from "node:fs";

const DUR = 38;

// Dispositions par format (px). tv.w = largeur extérieure de la TV ; ph.w = largeur du téléphone.
const FORMATS = {
  "index.html": {
    W: 1920, H: 1080,
    stop: { top: 250, size: 330 },
    grid: { x: 300, y: 560, cols: 3, w: 400, gap: 40 },
    hookLine: { top: 470, size: 54 },
    logo: { w: 760 },
    tv: { x: 140, y: 150, w: 1080 },
    ph: { x: 1010, y: 400, w: 250 },
    col: { x: 1300, y: 420, w: 600, size: 100, align: "left" },
    sub: { size: 44 },
    pay: { x: 1310, y: 400, w: 560, size: 110 },
    srch: { x: 150, y: 860, size: 64 },
    fl: { phx: 520, phy: 120, phw: 380, x: 1010, y: 340, w: 800, size: 150, bars: 70 },
    big: { size: 380, sub: 90, top: 250 },
    price: { size: 150, sub: 64, top1: 260, top2: 560 },
    endLogo: { w: 640, top: 190 },
    cta: { top: 610, size: 46 },
    last: { top: 820, size: 76 },
  },
  "vertical.html": {
    W: 1080, H: 1920,
    stop: { top: 420, size: 260 },
    grid: { x: 150, y: 820, cols: 2, w: 360, gap: 30 },
    hookLine: { top: 700, size: 52 },
    logo: { w: 720 },
    tv: { x: 140, y: 330, w: 740 },
    ph: { x: 640, y: 560, w: 220 },
    col: { x: 140, y: 1110, w: 740, size: 104, align: "left" },
    sub: { size: 42 },
    pay: { x: 140, y: 1090, w: 740, size: 104 },
    srch: { x: 140, y: 1120, size: 60 },
    fl: { phx: 330, phy: 300, phw: 330, x: 140, y: 1060, w: 740, size: 120, bars: 60, stack: true },
    big: { size: 300, sub: 80, top: 520 },
    price: { size: 120, sub: 56, top1: 470, top2: 800 },
    endLogo: { w: 680, top: 420 },
    cta: { top: 820, size: 46 },
    last: { top: 1030, size: 72 },
  },
  "square.html": {
    W: 1080, H: 1080,
    stop: { top: 150, size: 250 },
    grid: { x: 120, y: 520, cols: 3, w: 260, gap: 30 },
    hookLine: { top: 420, size: 46 },
    logo: { w: 660 },
    tv: { x: 90, y: 110, w: 900 },
    ph: { x: 780, y: 320, w: 190 },
    col: { x: 90, y: 760, w: 900, size: 96, align: "left" },
    sub: { size: 40 },
    pay: { x: 90, y: 760, w: 900, size: 96 },
    srch: { x: 90, y: 860, size: 56 },
    fl: { phx: 140, phy: 140, phw: 340, x: 540, y: 380, w: 480, size: 110, bars: 56 },
    big: { size: 280, sub: 72, top: 200 },
    price: { size: 112, sub: 52, top1: 250, top2: 520 },
    endLogo: { w: 600, top: 170 },
    cta: { top: 520, size: 42 },
    last: { top: 720, size: 64 },
  },
};

// Univers montrés pendant la preuve : [mot à l'écran, image TV, image téléphone ou null, temps du mot dit]
const UNIVERS = [
  ["Films", "films", null, 5.12],
  ["Séries", "series", null, 6.16],
  ["Mangas", null, null, 6.64],
  ["Chaînes", "direct", null, 7.2],
  ["Sport", "sports", "sports", 9.12],
  ["Musique", "musiques", "musiques", 9.92],
  ["Podcasts", "podcasts", "podcasts", 10.72],
  ["Radio", "radio", "radio", 11.68],
  ["Jeux vidéo", "jeux", "jeux", 12.56],
  ["Enfants", "enfants", "enfants", 13.52],
];

function page(file, L) {
  const tvSH = Math.round(((L.tv.w - 28) * 9) / 16); // hauteur d'écran
  const tvH = tvSH + 28;
  const phH = Math.round(L.ph.w * 2.2222);
  const flPhH = Math.round(L.fl.phw * 2.2222);
  const rollLH = Math.round(L.col.size * 1.18);
  const gridH = Math.round((L.grid.w * 9) / 16);
  const tvImgs = UNIVERS.filter((u) => u[1])
    .map((u) => `<img class="scr" id="scr-${u[1]}" src="assets/img/tv-${u[1] === "direct" ? "direct" : u[1]}.jpg" alt="" />`)
    .join("\n              ");
  const phImgs = UNIVERS.filter((u) => u[2])
    .map((u) => `<img class="pscr" id="pscr-${u[2]}" src="assets/img/tel-${u[2]}.jpg" alt="" />`)
    .join("\n            ");
  const rollWords = UNIVERS.map((u) => `<div class="rw">${u[0]}</div>`).join("");
  const gridCells = Array.from({ length: 6 }, (_, i) => {
    const c = i % L.grid.cols, r = Math.floor(i / L.grid.cols);
    return `<div class="gs" id="gs${i}" style="left:${L.grid.x + c * (L.grid.w + L.grid.gap)}px;top:${L.grid.y + r * (gridH + L.grid.gap)}px"><img src="assets/img/meme-chose.jpg" alt="" /></div>`;
  }).slice(0, L.grid.cols * 2).join("\n        ");
  const cards = ["films", "sports", "musiques", "radio", "jeux", "enfants", "podcasts", "series"]
    .map((k, i) => `<div class="mini" id="mini${i}"><img src="assets/img/tv-${k}.jpg" alt="" /></div>`)
    .join("\n            ");

  return `<!doctype html>
<html lang="fr">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=${L.W}, height=${L.H}" />
    <!-- Fichier généré par build.mjs : modifier build.mjs puis relancer « node build.mjs ». -->
    <script src="https://cdn.jsdelivr.net/npm/gsap@3.15.0/dist/gsap.min.js"></script>
    <style>
      :root { --jaune: #ffd60a; --vert: #1fc02a; --noir: #000; --blanc: #fff; }
      * { margin: 0; padding: 0; box-sizing: border-box; }
      html, body { width: ${L.W}px; height: ${L.H}px; overflow: hidden; background: #000; }
      #root { position: relative; width: 100%; height: 100%; overflow: hidden; font-family: "Inter", sans-serif; }
      .full { position: absolute; left: 0; top: 0; width: ${L.W}px; height: ${L.H}px; }
      .d { font-family: "Montserrat", sans-serif; font-weight: 900; font-style: italic; letter-spacing: -0.03em; line-height: 1; }
      .w { display: inline-block; }
      #bg-black { background: #000; }
      #bg-yellow { background: var(--jaune); }
      #bg-white, #bg-white2 { background: #fff; }
      #bg-green { background: var(--vert); }

      /* Accroche */
      #stop { position: absolute; left: 0; width: 100%; top: ${L.stop.top}px; text-align: center; color: var(--jaune); font-size: ${L.stop.size}px; }
      #hook-line { position: absolute; left: 0; width: 100%; top: ${L.hookLine.top}px; text-align: center; color: #fff; font-size: ${L.hookLine.size}px; font-weight: 700; }
      .gs { position: absolute; width: ${L.grid.w}px; height: ${gridH}px; border: 6px solid #2a2a2a; border-radius: 10px; overflow: hidden; background: #111; }
      .gs img { width: 100%; height: 100%; object-fit: cover; display: block; }

      /* Révélation */
      #logo-big { position: absolute; width: ${L.logo.w}px; left: ${(L.W - L.logo.w) / 2}px; top: ${Math.round((L.H - L.logo.w * 0.4476) / 2)}px; }

      /* TV */
      #tv-cam { position: absolute; left: 0; top: 0; width: ${L.W}px; height: ${L.H}px; }
      #tv { position: absolute; left: ${L.tv.x}px; top: ${L.tv.y}px; width: ${L.tv.w}px; height: ${tvH}px; }
      #tv-frame { position: absolute; inset: 0; background: #0d0d0d; border-radius: 14px; box-shadow: 0 40px 60px rgba(0, 0, 0, 0.35); }
      #tv-screen { position: absolute; left: 14px; top: 14px; width: ${L.tv.w - 28}px; height: ${tvSH}px; overflow: hidden; background: #0b0f17; border-radius: 4px; }
      #tv-stand { position: absolute; left: ${L.tv.w / 2 - 90}px; top: ${tvH}px; width: 180px; height: 26px; background: #0d0d0d; border-radius: 0 0 10px 10px; }
      .scr { position: absolute; left: 0; top: 0; width: 100%; height: 100%; object-fit: cover; }
      #scr-accueil, #scr-tvlist { position: absolute; left: 0; top: 0; width: 100%; height: 100%; object-fit: cover; }
      #search-type { position: absolute; left: 3.0%; top: 9.2%; width: 22.6%; height: 4.6%; background: rgb(31, 41, 55); color: #fff; font-size: ${Math.round(tvSH * 0.03)}px; font-weight: 600; display: flex; align-items: center; padding-left: 0.6%; }
      #search-type span { display: inline-block; }
      #search-ring { position: absolute; left: 1.7%; top: 33.0%; width: 23.3%; height: 6.2%; border: ${Math.max(3, Math.round(tvSH * 0.005))}px solid var(--jaune); border-radius: 8px; }

      /* Téléphone */
      #ph { position: absolute; left: ${L.ph.x}px; top: ${L.ph.y}px; width: ${L.ph.w}px; height: ${phH}px; }
      .ph-frame { position: absolute; inset: 0; background: #0d0d0d; border-radius: ${Math.round(L.ph.w * 0.12)}px; box-shadow: 0 30px 50px rgba(0, 0, 0, 0.35); }
      .ph-screen { position: absolute; left: 7px; top: 7px; right: 7px; bottom: 7px; overflow: hidden; border-radius: ${Math.round(L.ph.w * 0.1)}px; background: #0b0f17; }
      .pscr, .pscr2 { position: absolute; left: 0; top: 0; width: 100%; height: 100%; object-fit: cover; }

      /* Mot roulant */
      #roll { position: absolute; left: ${L.col.x}px; top: ${L.col.y}px; width: ${L.col.w}px; height: ${rollLH}px; overflow: hidden; }
      #roll-in .rw { height: ${rollLH}px; font-size: ${L.col.size}px; color: #000; white-space: nowrap; font-family: "Montserrat", sans-serif; font-weight: 900; font-style: italic; letter-spacing: -0.03em; line-height: ${rollLH}px; }
      #sub-ch { position: absolute; left: ${L.col.x}px; top: ${L.col.y + rollLH + 12}px; width: ${L.col.w}px; font-size: ${L.sub.size}px; font-weight: 700; color: #000; }
      #pay { position: absolute; left: ${L.pay.x}px; top: ${L.pay.y}px; width: ${L.pay.w}px; font-size: ${L.pay.size}px; color: #000; }
      .mini { position: absolute; width: ${Math.round(L.tv.w * 0.2)}px; height: ${Math.round(L.tv.w * 0.1125)}px; border-radius: 8px; overflow: hidden; border: 4px solid #000; }
      .mini img { width: 100%; height: 100%; object-fit: cover; display: block; }
      #srch-title { position: absolute; left: ${L.srch.x}px; top: ${L.srch.y}px; padding: 10px 22px 14px; background: var(--jaune); color: #000; font-size: ${L.srch.size}px; }

      /* Fluidité */
      #ph2 { position: absolute; left: ${L.fl.phx}px; top: ${L.fl.phy}px; width: ${L.fl.phw}px; height: ${flPhH}px; }
      #fl-txt { position: absolute; left: ${L.fl.x}px; top: ${L.fl.y}px; width: ${L.fl.w}px; color: #000; }
      #fl-big { font-size: ${L.fl.size}px; }
      #fl-small { margin-top: 18px; font-size: ${Math.round(L.fl.size * 0.36)}px; font-weight: 700; }
      #bars { display: flex; align-items: flex-end; gap: ${Math.round(L.fl.bars * 0.22)}px; height: ${L.fl.bars * 1.5}px; margin-bottom: 26px; }
      .bar { width: ${Math.round(L.fl.bars * 0.36)}px; background: #000; border-radius: 4px; }

      /* Offre */
      #h24 { position: absolute; left: 0; width: 100%; top: ${L.big.top}px; text-align: center; color: #000; font-size: ${L.big.size}px; }
      #h24-sub { position: absolute; left: 0; width: 100%; top: ${L.big.top + L.big.size * 1.02}px; text-align: center; color: #000; font-size: ${L.big.sub}px; }
      .price { position: absolute; left: 0; width: 100%; text-align: center; color: #000; font-size: ${L.price.size}px; }
      .price small { font-size: ${L.price.sub}px; font-family: "Inter", sans-serif; font-style: normal; font-weight: 700; letter-spacing: 0; }
      #pr1 { top: ${L.price.top1}px; }
      #pr2 { top: ${L.price.top2}px; }
      #stamp-wrap { position: absolute; left: 0; width: 100%; top: ${L.price.top2 + L.price.size * 1.1}px; text-align: center; }
      #stamp { display: inline-block; background: var(--jaune); color: #000; border: 5px solid #000; padding: 8px 26px 12px; font-size: ${Math.round(L.price.sub * 1.05)}px; }

      /* Fin */
      #end-logo { position: absolute; width: ${L.endLogo.w}px; left: ${(L.W - L.endLogo.w) / 2}px; top: ${L.endLogo.top}px; }
      #cta { position: absolute; left: 0; width: 100%; top: ${L.cta.top}px; text-align: center; }
      #cta-btn { display: inline-block; background: #000; color: var(--jaune); font-family: "Montserrat", sans-serif; font-weight: 900; font-size: ${L.cta.size}px; padding: 20px 46px 24px; border-radius: 14px; }
      #cta-url { margin-top: 18px; color: #000; font-size: ${Math.round(L.cta.size * 0.8)}px; font-weight: 700; }
      #last { position: absolute; left: 0; width: 100%; top: ${L.last.top}px; text-align: center; color: #000; font-size: ${L.last.size}px; }
    </style>
  </head>
  <body>
    <div id="root" data-composition-id="main" data-start="0" data-duration="${DUR}" data-width="${L.W}" data-height="${L.H}">
      <audio id="vo" class="clip" src="assets/audio/pub.wav" data-start="0" data-track-index="9" data-volume="1"></audio>

      <div id="bg-black" class="clip full" data-start="0" data-duration="3.8" data-track-index="0"></div>
      <div id="bg-white" class="clip full" data-start="3.38" data-duration="1.9" data-track-index="1"></div>
      <div id="bg-yellow" class="clip full" data-start="4.85" data-duration="19.1" data-track-index="0"></div>
      <div id="bg-green" class="clip full" data-start="23.8" data-duration="9.3" data-track-index="1"></div>
      <div id="bg-white2" class="clip full" data-start="32.66" data-duration="${(DUR - 32.66).toFixed(2)}" data-track-index="1"></div>

      <div id="hook" class="clip full" data-start="0" data-duration="3.8" data-track-index="2">
        ${gridCells}
        <div id="stop" class="d">STOP</div>
        <div id="hook-line"><span class="w">Chaque</span> <span class="w">mois.</span> <span class="w">La</span> <span class="w">même</span> <span class="w">chose.</span></div>
      </div>

      <div id="reveal" class="clip full" data-start="3.38" data-duration="1.82" data-track-index="2">
        <img id="logo-big" src="assets/img/logo_missax_complet.png" alt="MISSA X TV" />
      </div>

      <div id="proof" class="clip full" data-start="4.9" data-duration="15.1" data-track-index="3">
        <div id="tv-cam">
          <div id="tv">
            <div id="tv-frame"></div>
            <div id="tv-stand"></div>
            <div id="tv-screen">
              ${tvImgs}
              <img id="scr-accueil" src="assets/img/tv-accueil.jpg" alt="" />
              <img id="scr-tvlist" src="assets/img/tv-tvlist.jpg" alt="" />
              <div id="search-type"><span>A</span><span>f</span><span>r</span><span>i</span><span>c</span><span>a</span></div>
              <div id="search-ring"></div>
            </div>
          </div>
          <div id="ph">
            <div class="ph-frame"></div>
            <div class="ph-screen">
            ${phImgs}
            <img class="pscr" id="pscr-accueil" src="assets/img/tel-accueil.jpg" alt="" />
            </div>
          </div>
          <div id="minis">
            ${cards}
          </div>
        </div>
        <div id="roll" data-layout-allow-overflow><div id="roll-in">${rollWords}</div></div>
        <div id="sub-ch">11 577 chaînes dans l'appli</div>
        <div id="pay" class="d"><span class="w">Une</span> <span class="w">seule</span> <span class="w">appli.</span></div>
        <div id="srch-title" class="d">Cherche. Trouve.</div>
      </div>

      <div id="fluid" class="clip full" data-start="19.6" data-duration="4.4" data-track-index="2">
        <div id="ph2">
          <div class="ph-frame"></div>
          <div class="ph-screen"><img class="pscr2" src="assets/img/tel-lecteur.jpg" alt="" /></div>
        </div>
        <div id="fl-txt">
          <div id="bars"><div class="bar" id="b1" style="height:25%"></div><div class="bar" id="b2" style="height:50%"></div><div class="bar" id="b3" style="height:75%"></div><div class="bar" id="b4" style="height:100%"></div></div>
          <div id="fl-big" class="d">Fluide.</div>
          <div id="fl-small">même en petit débit</div>
        </div>
      </div>

      <div id="offer" class="clip full" data-start="23.8" data-duration="9.0" data-track-index="2">
        <div id="h24" class="d"><span id="h24-n">0</span> h</div>
        <div id="h24-sub" class="d"><span class="w">d'essai</span> <span class="w">gratuit</span></div>
        <div id="pr1" class="price d">1 000 <small>FCFA / mois</small></div>
        <div id="pr2" class="price d">10 000 <small>FCFA / an</small></div>
        <div id="stamp-wrap"><div id="stamp" class="d">2 mois offerts</div></div>
      </div>

      <div id="end" class="clip full" data-start="32.66" data-duration="${(DUR - 32.66).toFixed(2)}" data-track-index="2">
        <img id="end-logo" src="assets/img/logo_missax_complet.png" alt="MISSA X TV" />
        <div id="cta"><div id="cta-btn">Télécharger l'appli</div><div id="cta-url">missatv.pages.dev</div></div>
        <div id="last" class="d"><span class="w">Ton</span> <span class="w">écran</span> <span class="w">mérite</span> <span class="w">mieux.</span></div>
      </div>
    </div>
    <script>
      const L = ${JSON.stringify({ W: L.W, H: L.H, tv: L.tv, tvSH, rollLH, ph: L.ph, phH })};
      const UNIV = ${JSON.stringify(UNIVERS)};
      const tl = gsap.timeline({ paused: true });
      const ab = (t) => t; // temps absolus (racine)

      // ---------- Accroche (0 - 3.4) ----------
      tl.fromTo("#stop", { scale: 1.25, opacity: 1 }, { scale: 1, duration: 0.45, ease: "expo.out" }, 0);
      tl.to("#stop", { y: -${Math.round(L.stop.size * 0.35)}, scale: 0.62, duration: 0.5, ease: "power2.inOut" }, 0.62);
      gsap.utils.toArray(".gs").forEach((el, i) => {
        tl.fromTo(el, { opacity: 0, scale: 0.92 }, { opacity: 1, scale: 1, duration: 0.25, ease: "power4.out" }, 0.75 + i * 0.22);
      });
      tl.fromTo("#hook-line .w", { opacity: 0, filter: "blur(6px)" }, { opacity: 1, filter: "blur(0px)", duration: 0.13, stagger: 0.12, ease: "none" }, 1.45);
      tl.to("#hook", { opacity: 0.0, duration: 0.2, ease: "power2.in" }, 3.38);

      // ---------- Révélation (3.4 - 5.1) ----------
      tl.fromTo("#bg-white", { clipPath: "circle(0% at 50% 50%)" }, { clipPath: "circle(75% at 50% 50%)", duration: 0.4, ease: "power3.in" }, 3.38);
      tl.fromTo("#bg-yellow", { clipPath: "circle(0% at 50% 50%)" }, { clipPath: "circle(80% at 50% 50%)", duration: 0.4, ease: "power3.in" }, 4.85);
      tl.fromTo("#logo-big", { scale: 0.3, opacity: 0, rotation: -6 }, { scale: 1, opacity: 1, rotation: 0, duration: 0.55, ease: "back.out(1.6)" }, 3.78);
      tl.to("#logo-big", { scale: 7, opacity: 0, duration: 0.38, ease: "power3.in" }, 4.78);

      // ---------- Preuve (5.1 - 15.3) ----------
      tl.fromTo("#tv", { scale: 1.9, opacity: 0, filter: "blur(16px)" }, { scale: 1, opacity: 1, filter: "blur(0px)", duration: 0.7, ease: "expo.out" }, 4.98);
      tl.fromTo("#tv-stand", { opacity: 0 }, { opacity: 1, duration: 0.3 }, 5.3);
      // écrans : tous cachés sauf le premier
      tl.set(".scr, #scr-accueil, #scr-tvlist, #search-type, #search-ring, .pscr", { opacity: 0 }, 0);
      tl.set("#scr-films", { opacity: 1 }, 4.9);
      let prevTv = "films";
      UNIV.forEach(([word, tv, ph, t], i) => {
        if (i > 0 && tv && tv !== prevTv) {
          tl.fromTo("#scr-" + tv, { opacity: 1, xPercent: 100, filter: "blur(14px)" }, { xPercent: 0, filter: "blur(0px)", duration: 0.28, ease: "expo.out" }, t - 0.06);
          tl.to("#scr-" + prevTv, { xPercent: -35, duration: 0.28, ease: "expo.out" }, t - 0.06);
          tl.set("#scr-" + prevTv, { opacity: 0 }, t + 0.24);
          prevTv = tv;
        }
        if (i > 0) tl.to("#roll-in", { y: -i * L.rollLH, duration: 0.22, ease: "power3.out" }, t - 0.04);
      });
      tl.fromTo("#roll", { opacity: 0, x: 40 }, { opacity: 1, x: 0, duration: 0.5, ease: "expo.out" }, 5.1);
      // chaînes : poussée caméra + chiffre réel
      tl.fromTo("#sub-ch", { opacity: 0, filter: "blur(8px)" }, { opacity: 1, filter: "blur(0px)", duration: 0.2, ease: "power2.out" }, 7.5);
      tl.to("#sub-ch", { opacity: 0, filter: "blur(8px)", duration: 0.18, ease: "power2.in" }, 8.95);
      // le téléphone rejoint la TV au sport
      let prevPh = null;
      UNIV.forEach(([word, tv, ph, t]) => {
        if (!ph) return;
        tl.set("#pscr-" + ph, { opacity: 1 }, t - 0.06);
        if (prevPh) tl.set("#pscr-" + prevPh, { opacity: 0 }, t - 0.06);
        prevPh = ph;
      });
      tl.fromTo("#ph", { y: L.H, rotation: 8 }, { y: 0, rotation: 0, duration: 0.6, ease: "expo.out" }, 9.0);

      // ---------- Une seule appli (15.3 - 17.0) ----------
      tl.to("#roll", { opacity: 0, filter: "blur(10px)", duration: 0.2, ease: "power2.in" }, 15.1);
      const cx = L.tv.x + L.tv.w / 2, cy = L.tv.y + L.tvSH / 2;
      const mw = Math.round(L.tv.w * 0.2), mh = Math.round(L.tv.w * 0.1125);
      const ring = [[-0.62, -0.55], [0, -0.78], [0.62, -0.55], [0.78, 0.05], [0.62, 0.62], [0, 0.8], [-0.62, 0.62], [-0.78, 0.05]];
      ring.forEach(([dx, dy], i) => {
        const sel = "#mini" + i;
        tl.set(sel, { left: cx - mw / 2, top: cy - mh / 2 }, 0);
        tl.fromTo(sel, { x: dx * L.tv.w * 0.62, y: dy * L.tvSH * 0.9, scale: 0, opacity: 0 }, { scale: 1, opacity: 1, duration: 0.3, ease: "expo.out" }, 15.15 + i * 0.03);
        tl.to(sel, { x: 0, y: 0, scale: 0.15, opacity: 0, duration: 0.38, ease: "power3.in" }, 15.62 + i * 0.025);
      });
      tl.fromTo("#scr-accueil", { opacity: 0, scale: 1.12 }, { opacity: 1, scale: 1, duration: 0.45, ease: "expo.out" }, 15.95);
      tl.set("#pscr-accueil", { opacity: 1 }, 15.95);
      tl.fromTo("#pay .w", { opacity: 0, filter: "blur(6px)" }, { opacity: 1, filter: "blur(0px)", duration: 0.13, stagger: 0.07, ease: "none" }, 15.6);
      tl.to("#pay", { opacity: 0, filter: "blur(8px)", duration: 0.2, ease: "power2.in" }, 16.85);

      // ---------- Recherche (17.0 - 19.8) ----------
      tl.to("#ph", { y: L.H, duration: 0.4, ease: "power3.in" }, 16.8);
      tl.set("#scr-tvlist", { opacity: 1 }, 17.02);
      tl.set("#scr-accueil", { opacity: 0 }, 17.1);
      // zoom vers le champ de recherche (coin haut gauche de l'écran)
      const fx = L.tv.x + 14 + L.tvSH * (16 / 9) * 0.02, fy = L.tv.y + 14 + L.tvSH * 0.24;
      tl.set("#tv-cam", { transformOrigin: fx + "px " + fy + "px" }, 0);
      tl.to("#tv-cam", { scale: ${(L.W / L.tv.w * 1.6).toFixed(2)}, duration: 0.6, ease: "power2.inOut" }, 17.04);
      tl.set("#search-type", { opacity: 1 }, 17.55);
      tl.set("#search-type span", { opacity: 0 }, 0);
      tl.to("#search-type span", { opacity: 1, duration: 0.01, stagger: 0.11 }, 17.7);
      tl.fromTo("#search-ring", { opacity: 0, scale: 1.06 }, { opacity: 1, scale: 1, duration: 0.25, ease: "expo.out" }, 18.5);
      tl.fromTo("#srch-title", { opacity: 0, x: -30 }, { opacity: 1, x: 0, duration: 0.4, ease: "expo.out" }, 18.2);
      tl.to("#tv-cam", { x: -L.W * 1.2, duration: 0.35, ease: "power3.in" }, 19.55);
      tl.to("#srch-title", { opacity: 0, duration: 0.15 }, 19.55);

      // ---------- Fluidité (19.8 - 23.8) ----------
      tl.fromTo("#ph2", { x: L.W * 0.9, filter: "blur(12px)" }, { x: 0, filter: "blur(0px)", duration: 0.5, ease: "expo.out" }, 19.75);
      tl.fromTo("#fl-big", { opacity: 0, filter: "blur(8px)" }, { opacity: 1, filter: "blur(0px)", duration: 0.18, ease: "power2.out" }, 20.85);
      tl.fromTo("#bars", { opacity: 0 }, { opacity: 1, duration: 0.2 }, 20.3);
      tl.to(["#b4", "#b3", "#b2"], { opacity: 0.15, duration: 0.12, stagger: 0.16, ease: "none" }, 22.15);
      tl.fromTo("#fl-small", { opacity: 0, filter: "blur(6px)" }, { opacity: 1, filter: "blur(0px)", duration: 0.18 }, 22.25);

      // ---------- Offre (23.8 - 32.7) ----------
      tl.fromTo("#bg-green", { clipPath: "circle(0% at 50% 50%)" }, { clipPath: "circle(75% at 50% 50%)", duration: 0.45, ease: "power2.inOut" }, 23.8);
      const cnt = { v: 0 };
      tl.fromTo("#h24", { opacity: 0, scale: 0.8 }, { opacity: 1, scale: 1, duration: 0.4, ease: "expo.out" }, 23.9);
      tl.fromTo(cnt, { v: 0 }, { v: 24, duration: 1.3, ease: "power2.out", onUpdate: () => { document.getElementById("h24-n").textContent = Math.round(cnt.v); } }, 23.95);
      tl.fromTo("#h24-sub .w", { opacity: 0, filter: "blur(6px)" }, { opacity: 1, filter: "blur(0px)", duration: 0.13, stagger: 0.1, ease: "none" }, 24.5);
      tl.to(["#h24", "#h24-sub"], { opacity: 0, filter: "blur(10px)", duration: 0.2, ease: "power2.in" }, 26.75);
      tl.fromTo("#pr1", { opacity: 0, y: 60, filter: "blur(10px)" }, { opacity: 1, y: 0, filter: "blur(0px)", duration: 0.45, ease: "expo.out" }, 27.7);
      tl.fromTo("#pr2", { opacity: 0, y: 60, filter: "blur(10px)" }, { opacity: 1, y: 0, filter: "blur(0px)", duration: 0.45, ease: "expo.out" }, 29.55);
      tl.to("#pr1", { opacity: 0.35, duration: 0.3 }, 29.6);
      tl.fromTo("#stamp", { opacity: 0, scale: 1.8, rotation: -14 }, { opacity: 1, scale: 1, rotation: -6, duration: 0.3, ease: "back.out(2)" }, 31.55);

      // ---------- Fin (32.7 - 38) ----------
      tl.fromTo("#bg-white2", { clipPath: "circle(0% at 50% 70%)" }, { clipPath: "circle(120% at 50% 70%)", duration: 0.45, ease: "power3.in" }, 32.62);
      tl.fromTo("#end-logo", { scale: 0.4, opacity: 0, rotation: -5 }, { scale: 1, opacity: 1, rotation: 0, duration: 0.6, ease: "back.out(1.6)" }, 32.95);
      tl.fromTo("#cta-btn", { opacity: 0, scaleX: 0.4 }, { opacity: 1, scaleX: 1, duration: 0.4, ease: "expo.out" }, 33.4);
      tl.fromTo("#cta-url", { opacity: 0, filter: "blur(6px)" }, { opacity: 1, filter: "blur(0px)", duration: 0.2 }, 33.7);
      tl.fromTo("#last .w", { opacity: 0, filter: "blur(6px)" }, { opacity: 1, filter: "blur(0px)", duration: 0.13, stagger: 0.25, ease: "none" }, 35.0);

      window.__timelines["main"] = tl;
    </script>
  </body>
</html>
`;
}

// node build.mjs [16x9|9x16|1x1] : écrit index.html dans le format choisi (16x9 par défaut).
const NOMS = { "16x9": "index.html", "9x16": "vertical.html", "1x1": "square.html" };
const fmt = process.argv[2] || "16x9";
writeFileSync(new URL("index.html", import.meta.url), page("index.html", FORMATS[NOMS[fmt]]));
console.log("index.html écrit au format", fmt);
