// Pub MISSA X TV — version « studio » : plans Higgsfield étalonnés + motion design intégré
// (vrais écrans de l'appli dans des TV / téléphones flottants, icônes 3D, recherche animée,
// cartes de prix, carton de fin) sur un mixage voix off + musique + bruitages (mix.py).
// node build.mjs 9x16 | 1x1 | 16x9   → écrit index.html dans ce format.
import { writeFileSync } from "node:fs";

const DUR = 38;
const fmt = process.argv[2] || "9x16";
const W = { "9x16": 1080, "1x1": 1080, "16x9": 1920 }[fmt];
const H = { "9x16": 1920, "1x1": 1080, "16x9": 1080 }[fmt];
const s = Math.min(W, H) / 1080;
const L = fmt === "16x9", P = fmt === "9x16";
const px = (v) => `${Math.round(v)}px`;

// Mise en page par format : zone de texte, téléphone, TV, icône
const G = {
  "9x16": { tx: 80, ty: 230, tw: 920, al: "center", title: 150, sub: 50,
    ph: { cx: 540, cy: 1270, h: 1060 }, tv: { cx: 540, cy: 1180, w: 980 }, ic: { cx: 830, cy: 760, z: 330 } },
  "1x1": { tx: 60, ty: 70, tw: 960, al: "center", title: 116, sub: 40,
    ph: { cx: 540, cy: 690, h: 640 }, tv: { cx: 540, cy: 690, w: 780 }, ic: { cx: 880, cy: 520, z: 250 } },
  "16x9": { tx: 130, ty: 330, tw: 820, al: "left", title: 140, sub: 46,
    ph: { cx: 1450, cy: 560, h: 880 }, tv: { cx: 1410, cy: 560, w: 940 }, ic: { cx: 1760, cy: 270, z: 300 } },
}[fmt];

const clip = L ? "-169" : "";
// [fichier, début, durée, décalage source (9:16), décalage source (16:9)]
const PLANS = [
  ["plan1-zapping", 0, 3.44, 0, 0],
  ["plan2-tv-allume", 3.44, 3.76, 0, 0],
  ["plan3-but", 7.2, 5.36, 0.3, 0.3],
  ["plan4-enfants", 12.56, 2.72, 1.2, 1.2],
  ["plan5-bus", 19.84, 3.96, 2.6, 0.9],
  ["plan6-ville", 23.8, 3.24, 1.5, 1.5],
];
const CUTS = [3.44, 7.2, 12.56, 15.28, 19.84, 23.8, 27.04, 32.72];

const vids = PLANS.map(([f, st, d, m9, m16], i) =>
  `<video id="v${i}" class="clip full vid" src="assets/clips/${f}${clip}.mp4" muted playsinline data-start="${st}" data-duration="${d}" data-media-start="${L ? m16 : m9}" data-track-index="1"></video>`).join("\n      ");

// Titres « masqués » : chaque ligne monte depuis un cache
const ln = (id, txt, cls = "") => `<div class="ln ${cls}" id="${id}"><span>${txt}</span></div>`;

const phone = (id, shots) => `<div class="phone" id="${id}"><div class="scr">${shots.map((f, i) =>
  `<img id="${id}-${i}" src="assets/img/${f}.jpg" alt="" />`).join("")}<div class="notch"></div><div class="glare"></div></div></div>`;
const tv = (id, shots) => `<div class="tv" id="${id}"><div class="scr">${shots.map((f, i) =>
  `<img id="${id}-${i}" src="assets/img/${f}.jpg" alt="" />`).join("")}<div class="glare"></div></div><div class="foot"></div></div>`;
const icon = (id, f) => `<img class="ico" id="${id}" src="assets/icons/${f}.png" alt="" />`;

const WALL = ["tv-films", "tv-series", "tv-sports", "tv-musiques", "tv-direct", "tv-enfants", "tv-jeux", "tv-radio",
  "tv-podcasts", "tv-accueil", "tv-tvlist", "tv-films", "tv-series", "tv-sports", "tv-jeux", "tv-enfants"];

const html = `<!doctype html>
<html lang="fr">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=${W}, height=${H}" />
    <!-- Fichier généré par build.mjs : modifier build.mjs puis relancer « node build.mjs ». -->
    <script src="https://cdn.jsdelivr.net/npm/gsap@3.15.0/dist/gsap.min.js"></script>
    <style>
      :root { --j: #ffd60a; --nuit: #050a1c; --bleu: #0f1c4a; }
      * { margin: 0; padding: 0; box-sizing: border-box; }
      html, body { width: ${W}px; height: ${H}px; overflow: hidden; background: #000; }
      #root { position: relative; width: 100%; height: 100%; overflow: hidden; font-family: "Inter", sans-serif; color: #fff; }
      .full { position: absolute; left: 0; top: 0; width: ${W}px; height: ${H}px; }
      .pw { overflow: hidden; }
      .vid { object-fit: cover; }
      #v0 { filter: saturate(0.4) contrast(1.12) brightness(1.05); }
      #v1, #v2, #v3, #v4, #v5 { filter: saturate(1.12) contrast(1.06); }
      .tint { background: linear-gradient(180deg, rgba(5,10,28,0.55) 0%, rgba(5,10,28,0) 30%, rgba(5,10,28,0) 52%, rgba(5,10,28,0.85) 100%); }
      .tintL { background: linear-gradient(90deg, rgba(5,10,28,0.88) 0%, rgba(5,10,28,0.55) 38%, rgba(5,10,28,0) 62%); }
      .cold { background: rgba(40,70,140,0.22); mix-blend-mode: soft-light; }
      .brand { background: radial-gradient(120% 90% at 50% 0%, #16245e 0%, #0a1233 45%, var(--nuit) 100%); overflow: hidden; }
      .blob { position: absolute; border-radius: 50%; filter: blur(${px(90 * s)}); opacity: 0.55; }
      .vig { background: radial-gradient(ellipse at 50% 50%, rgba(0,0,0,0) 55%, rgba(0,0,0,0.55) 100%); pointer-events: none; }
      .grain { background: url(assets/img/grain.png); opacity: 0.075; mix-blend-mode: overlay; width: ${W + 512}px; height: ${H + 512}px; }
      .leak { background: linear-gradient(100deg, rgba(255,214,10,0) 20%, rgba(255,190,40,0.85) 42%, rgba(255,250,220,1) 50%, rgba(255,140,30,0.7) 58%, rgba(255,214,10,0) 80%); mix-blend-mode: screen; width: ${W * 1.6}px; left: ${-W * 0.3}px; opacity: 0; }

      .d { font-family: "Montserrat", sans-serif; font-weight: 900; font-style: italic; letter-spacing: -0.035em; line-height: 0.95; }
      .ln { overflow: hidden; padding: ${px(6 * s)} ${px(14 * s)} ${px(14 * s)}; margin: 0 ${px(-14 * s)}; }
      .ln > span { display: inline-block; }
      .txt { position: absolute; left: ${px(G.tx)}; top: ${px(G.ty)}; width: ${px(G.tw)}; text-align: ${G.al}; }
      .ttl { font-size: ${px(G.title * s)}; color: var(--j); text-shadow: 0 ${px(10 * s)} ${px(40 * s)} rgba(0,0,0,0.45); }
      .pre { font-size: ${px(G.sub * s)}; font-weight: 700; color: rgba(255,255,255,0.92); letter-spacing: 0.01em; text-shadow: 0 2px 16px rgba(0,0,0,0.7); }
      .sub { font-size: ${px(G.sub * s)}; font-weight: 700; color: #fff; margin-top: ${px(6 * s)}; text-shadow: 0 2px 16px rgba(0,0,0,0.75); }
      .stack { position: relative; height: ${px(G.title * s * 1.12)}; }
      .stack .ln { position: absolute; left: 0; right: 0; top: 0; }

      /* Appareils */
      .phone { position: absolute; width: ${px(G.ph.h * 0.47)}; height: ${px(G.ph.h)}; left: ${px(G.ph.cx - G.ph.h * 0.235)}; top: ${px(G.ph.cy - G.ph.h / 2)};
        border-radius: ${px(G.ph.h * 0.075)}; background: #07080c; padding: ${px(G.ph.h * 0.014)};
        box-shadow: 0 0 0 ${px(2 * s)} #2b2f3a, 0 ${px(50 * s)} ${px(120 * s)} rgba(0,0,0,0.7), 0 0 ${px(120 * s)} rgba(255,214,10,0.18); }
      .tv { position: absolute; width: ${px(G.tv.w)}; height: ${px(G.tv.w * 0.5625 + G.tv.w * 0.03)}; left: ${px(G.tv.cx - G.tv.w / 2)}; top: ${px(G.tv.cy - G.tv.w * 0.3)};
        border-radius: ${px(G.tv.w * 0.012)}; background: #07080c; padding: ${px(G.tv.w * 0.012)};
        box-shadow: 0 0 0 ${px(2 * s)} #2b2f3a, 0 ${px(60 * s)} ${px(140 * s)} rgba(0,0,0,0.7), 0 0 ${px(140 * s)} rgba(255,214,10,0.16); }
      .scr { position: relative; width: 100%; height: 100%; overflow: hidden; border-radius: inherit; background: #000; }
      .phone .scr { border-radius: ${px(G.ph.h * 0.062)}; }
      .tv .scr { border-radius: ${px(G.tv.w * 0.006)}; }
      .scr img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; }
      .notch { position: absolute; top: ${px(G.ph.h * 0.018)}; left: 50%; width: ${px(G.ph.h * 0.1)}; height: ${px(G.ph.h * 0.028)}; margin-left: ${px(-G.ph.h * 0.05)}; border-radius: 99px; background: #000; }
      .glare { position: absolute; inset: 0; background: linear-gradient(115deg, rgba(255,255,255,0) 35%, rgba(255,255,255,0.16) 47%, rgba(255,255,255,0) 60%); background-size: 260% 100%; background-position: 120% 0; }
      .foot { position: absolute; left: 50%; bottom: ${px(-G.tv.w * 0.05)}; width: ${px(G.tv.w * 0.22)}; height: ${px(G.tv.w * 0.012)}; margin-left: ${px(-G.tv.w * 0.11)}; border-radius: 99px; background: linear-gradient(90deg, #1b1e27, #3a3f4d, #1b1e27); }
      .ico { position: absolute; width: ${px(G.ic.z * s)}; height: ${px(G.ic.z * s)}; left: ${px(G.ic.cx - G.ic.z * s / 2)}; top: ${px(G.ic.cy - G.ic.z * s / 2)}; filter: drop-shadow(0 ${px(30 * s)} ${px(40 * s)} rgba(0,0,0,0.55)); }
      .persp { perspective: ${px(1800 * s)}; }

      /* Accroche */
      #hook { display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; padding: 0 ${px(70 * s)}; }
      .stopw { position: relative; font-size: ${px((P ? 300 : 250) * s)}; color: var(--j); }
      .stopw .g { position: absolute; left: 0; top: 0; width: 100%; mix-blend-mode: screen; opacity: 0; }
      #stopR { color: #ff2d55; } #stopC { color: #00e5ff; }
      .hk { font-size: ${px((P ? 64 : 58) * s)}; font-weight: 800; }
      .hk2 { white-space: nowrap; font-size: ${px((P ? 100 : 96) * s)}; color: var(--j); margin-top: ${px(8 * s)}; }

      /* Révélation */
      #reveal { display: flex; flex-direction: column; align-items: center; justify-content: center; }
      #halo { position: absolute; width: ${px(1100 * s)}; height: ${px(1100 * s)}; left: ${px(W / 2 - 550 * s)}; top: ${px(H / 2 - 550 * s)}; border-radius: 50%;
        background: radial-gradient(circle, rgba(255,214,10,0.55) 0%, rgba(255,170,0,0.18) 35%, rgba(255,170,0,0) 65%); }
      .logoW { position: relative; width: ${px((L ? 900 : 820) * s)}; }
      .logoW img { width: 100%; display: block; filter: drop-shadow(0 ${px(20 * s)} ${px(50 * s)} rgba(0,0,0,0.6)); }
      .shine { position: absolute; inset: 0; -webkit-mask: url(assets/img/logo_missax_complet.png) center / 100% 100% no-repeat; mask: url(assets/img/logo_missax_complet.png) center / 100% 100% no-repeat;
        background: linear-gradient(110deg, rgba(255,255,255,0) 40%, rgba(255,255,255,0.95) 50%, rgba(255,255,255,0) 60%); background-size: 300% 100%; background-position: 130% 0; mix-blend-mode: screen; }
      #passe { font-size: ${px(76 * s)}; margin-bottom: ${px(18 * s)}; }

      /* Direct */
      .live { display: inline-flex; align-items: center; gap: ${px(14 * s)}; padding: ${px(10 * s)} ${px(24 * s)}; border-radius: 99px; background: #e11d2e; font-weight: 800; font-size: ${px(34 * s)}; letter-spacing: 0.08em; }
      .dot { width: ${px(16 * s)}; height: ${px(16 * s)}; border-radius: 50%; background: #fff; }
      #cnt { font-size: ${px((P ? 230 : 190) * s)}; color: var(--j); margin-top: ${px(18 * s)}; }

      /* Recherche */
      #wallWrap { position: absolute; left: 50%; top: 50%; width: 0; height: 0; perspective: ${px(2200 * s)}; }
      #wall { position: absolute; width: ${px(2600 * s)}; left: ${px(-1300 * s)}; top: ${px(-900 * s)}; display: grid; grid-template-columns: repeat(4, 1fr); gap: ${px(28 * s)};
        transform: rotateX(52deg) rotateZ(-24deg); transform-style: preserve-3d; }
      #wall img { width: 100%; aspect-ratio: 16/9; object-fit: cover; border-radius: ${px(16 * s)}; box-shadow: 0 ${px(20 * s)} ${px(50 * s)} rgba(0,0,0,0.5); }
      #wallShade { background: radial-gradient(ellipse at 50% 45%, rgba(5,10,28,0.25) 0%, rgba(5,10,28,0.92) 75%); }
      #tout { display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; padding: 0 ${px(70 * s)}; }
      #tout .a { font-size: ${px((P ? 70 : 64) * s)}; font-weight: 800; }
      #tout .b { font-size: ${px((P ? 150 : 128) * s)}; color: var(--j); }
      #srch { position: absolute; left: ${px(W / 2 - (L ? 560 : 480) * s)}; width: ${px((L ? 1120 : 960) * s)}; top: ${px(H * (P ? 0.4 : 0.38))}; }
      #trouve .ttl { font-size: ${px((L ? 120 : 104) * s)}; }
      .bar { display: flex; align-items: center; gap: ${px(22 * s)}; height: ${px(112 * s)}; padding: 0 ${px(36 * s)}; border-radius: 99px;
        background: rgba(255,255,255,0.12); border: ${px(2 * s)} solid rgba(255,255,255,0.28); backdrop-filter: blur(18px); box-shadow: 0 ${px(30 * s)} ${px(80 * s)} rgba(0,0,0,0.45); font-size: ${px(46 * s)}; font-weight: 600; }
      .mag { width: ${px(42 * s)}; height: ${px(42 * s)}; border: ${px(6 * s)} solid var(--j); border-radius: 50%; position: relative; flex: none; }
      .mag::after { content: ""; position: absolute; width: ${px(20 * s)}; height: ${px(6 * s)}; background: var(--j); right: ${px(-18 * s)}; bottom: ${px(-8 * s)}; transform: rotate(45deg); border-radius: 4px; }
      #caret { width: ${px(4 * s)}; height: ${px(52 * s)}; background: var(--j); margin-left: ${px(-14 * s)}; }
      .res { display: grid; grid-template-columns: repeat(3, 1fr); gap: ${px(22 * s)}; margin-top: ${px(34 * s)}; }
      .res .c { border-radius: ${px(18 * s)}; overflow: hidden; background: #0c1430; border: ${px(2 * s)} solid rgba(255,255,255,0.14); }
      .res .c img { width: 100%; aspect-ratio: 16/10; object-fit: cover; display: block; }
      .res .c div { padding: ${px(14 * s)} ${px(16 * s)}; font-size: ${px(28 * s)}; font-weight: 700; }
      .res .c.on { border-color: var(--j); box-shadow: 0 0 0 ${px(3 * s)} var(--j), 0 0 ${px(60 * s)} rgba(255,214,10,0.35); }
      #trouve { position: absolute; left: 0; width: 100%; text-align: center; top: ${px(H * (P ? 0.17 : 0.1))}; padding: 0 ${px(60 * s)}; }

      /* Débit */
      .chip { display: inline-flex; align-items: center; gap: ${px(18 * s)}; padding: ${px(16 * s)} ${px(30 * s)}; border-radius: 99px; background: rgba(8,14,36,0.6); border: ${px(2 * s)} solid rgba(255,255,255,0.22); backdrop-filter: blur(16px); font-size: ${px(36 * s)}; font-weight: 700; margin-top: ${px(26 * s)}; }
      .bars { display: flex; align-items: flex-end; gap: ${px(5 * s)}; height: ${px(34 * s)}; }
      .bars i { width: ${px(8 * s)}; background: rgba(255,255,255,0.3); border-radius: 2px; }
      .bars i.on { background: var(--j); }
      .ok { color: var(--j); }

      /* Offres */
      .glass { border-radius: ${px(40 * s)}; background: linear-gradient(160deg, rgba(255,255,255,0.16), rgba(255,255,255,0.04)); border: ${px(2 * s)} solid rgba(255,255,255,0.25);
        backdrop-filter: blur(24px); box-shadow: 0 ${px(40 * s)} ${px(100 * s)} rgba(0,0,0,0.5); }
      #h24c { position: absolute; left: ${px(W / 2 - (L ? 520 : 440) * s)}; width: ${px((L ? 1040 : 880) * s)}; top: ${px(H / 2 - 300 * s)}; padding: ${px(50 * s)} ${px(40 * s)}; text-align: center; }
      #h24 { font-size: ${px(260 * s)}; color: var(--j); }
      #h24s { font-size: ${px(86 * s)}; margin-top: ${px(8 * s)}; }
      #h24t { font-size: ${px(44 * s)}; font-weight: 700; margin-top: ${px(20 * s)}; color: rgba(255,255,255,0.9); }
      #prix { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: ${px(40 * s)}; }
      #ens { font-size: ${px(64 * s)}; font-weight: 800; }
      .cards { display: flex; flex-direction: ${P ? "column" : "row"}; gap: ${px(40 * s)}; }
      .pc { position: relative; width: ${px((P ? 820 : L ? 720 : 480) * s)}; padding: ${px(44 * s)} ${px(40 * s)}; text-align: center; }
      .pc .n { white-space: nowrap; font-size: ${px((P ? 150 : L ? 128 : 92) * s)}; color: #fff; }
      .pc .u { font-size: ${px(40 * s)}; font-weight: 800; color: rgba(255,255,255,0.85); margin-top: ${px(10 * s)}; letter-spacing: 0.02em; }
      .pc.best { border-color: var(--j); box-shadow: 0 0 0 ${px(3 * s)} var(--j), 0 ${px(40 * s)} ${px(100 * s)} rgba(0,0,0,0.5), 0 0 ${px(90 * s)} rgba(255,214,10,0.3); }
      .pc.best .n { color: var(--j); }
      #stamp { position: absolute; right: ${px(-30 * s)}; top: ${px(-46 * s)}; padding: ${px(14 * s)} ${px(28 * s)}; border-radius: ${px(18 * s)}; background: var(--j); color: #0a0f24; font-size: ${px(42 * s)}; transform: rotate(-7deg); box-shadow: 0 ${px(14 * s)} ${px(40 * s)} rgba(0,0,0,0.45); }

      /* Fin */
      #fin { display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; gap: ${px(30 * s)}; }
      #dl { font-size: ${px(56 * s)}; font-weight: 800; }
      .plats { display: flex; gap: ${px(18 * s)}; flex-wrap: wrap; justify-content: center; }
      .plats span { padding: ${px(12 * s)} ${px(28 * s)}; border-radius: 99px; border: ${px(2 * s)} solid rgba(255,255,255,0.3); font-size: ${px(32 * s)}; font-weight: 700; background: rgba(255,255,255,0.06); }
      #url { font-size: ${px(40 * s)}; font-weight: 800; color: var(--j); letter-spacing: 0.02em; }
      #merite { font-size: ${px((P ? 108 : 96) * s)}; color: var(--j); }
    </style>
  </head>
  <body>
    <div id="root" data-composition-id="main" data-start="0" data-duration="${DUR}" data-width="${W}" data-height="${H}">
      <audio id="mix" class="clip" src="assets/audio/mix.wav" data-start="0" data-track-index="20" data-volume="1"></audio>

      ${vids}
      <div id="cold" class="clip full cold" data-start="0" data-duration="3.44" data-track-index="2"></div>
      <div id="tint" class="clip full ${L ? "tintL" : "tint"}" data-start="5" data-duration="10.28" data-track-index="2"></div>
      <div id="tint2" class="clip full ${L ? "tintL" : "tint"}" data-start="19.84" data-duration="7.2" data-track-index="2"></div>

      <!-- 0 – 3,44 : accroche -->
      <div id="hook" class="clip full" data-start="0" data-duration="3.44" data-track-index="5">
        <div class="stopw d"><span id="stop">STOP.</span><span class="g" id="stopR">STOP.</span><span class="g" id="stopC">STOP.</span></div>
        ${ln("hk1", "Tu paies encore chaque mois", "hk")}
        ${ln("hk2", "pour regarder toujours…", "hk")}
        ${ln("hk3", "la même chose ?", "hk2 d")}
      </div>

      <!-- 3,44 – 5,12 : révélation -->
      <div id="reveal" class="clip full" data-start="3.44" data-duration="1.68" data-track-index="5">
        <div id="halo"></div>
        ${ln("passe", "Passe à", "d")}
        <div class="logoW" id="logoW"><img src="assets/img/logo_missax_complet.png" alt="MISSA X TV" /><div class="shine" id="shine1"></div></div>
      </div>

      <!-- 5,12 – 7,2 : films, séries, mangas -->
      <div id="sFilms" class="clip full persp" data-start="5.0" data-duration="2.2" data-track-index="4">
        ${tv("tvA", ["tv-films", "tv-series", "tv-accueil"])}
        ${icon("icFilms", "films")}
      </div>
      <div id="tFilms" class="clip txt" data-start="5.12" data-duration="2.08" data-track-index="5">
        ${ln("fPre", "Des milliers de", "pre")}
        <div class="stack">${ln("f0", "Films", "ttl d")}${ln("f1", "Séries", "ttl d")}${ln("f2", "Mangas", "ttl d")}</div>
      </div>

      <!-- 7,2 – 9,12 : chaînes en direct -->
      <div id="tLive" class="clip txt" data-start="7.2" data-duration="1.92" data-track-index="5">
        <div id="livePill"><span class="live"><span class="dot" id="ldot"></span>EN DIRECT</span></div>
        <div id="cnt" class="d">+<span id="cntN">0</span></div>
        ${ln("cntS", "chaînes du monde entier", "sub")}
      </div>

      <!-- 9,12 – 12,56 : sport, musique, podcasts, radio -->
      <div id="sUniv" class="clip full persp" data-start="9.0" data-duration="3.56" data-track-index="4">
        ${phone("phA", ["tel-sports", "tel-musiques", "tel-podcasts", "tel-radio"])}
        ${icon("icSport", "sport")}
        ${icon("icMus", "musique")}
      </div>
      <div id="tUniv" class="clip txt" data-start="9.12" data-duration="3.44" data-track-index="5">
        ${ln("uPre", "Et aussi", "pre")}
        <div class="stack">${ln("u0", "Sport", "ttl d")}${ln("u1", "Musique", "ttl d")}${ln("u2", "Podcasts", "ttl d")}${ln("u3", "Radio", "ttl d")}</div>
      </div>

      <!-- 12,56 – 15,28 : jeux, enfants -->
      <div id="sKids" class="clip full persp" data-start="12.45" data-duration="2.83" data-track-index="4">
        ${tv("tvB", ["tv-jeux", "tv-enfants"])}
        ${icon("icJeux", "jeux")}
      </div>
      <div id="tKids" class="clip txt" data-start="12.56" data-duration="2.72" data-track-index="5">
        <div class="stack">${ln("k0", "Jeux vidéo", "ttl d")}${ln("k1", "Enfants", "ttl d")}</div>
        ${ln("kS", "rien que pour eux", "sub")}
      </div>

      <!-- 15,28 – 19,84 : tout en un + recherche -->
      <div id="sTout" class="clip full brand" data-start="15.28" data-duration="4.56" data-track-index="3">
        <div class="blob" id="b1" style="width:${px(900 * s)};height:${px(900 * s)};left:${px(-200 * s)};top:${px(-250 * s)};background:#ffd60a"></div>
        <div class="blob" id="b2" style="width:${px(1000 * s)};height:${px(1000 * s)};right:${px(-300 * s)};bottom:${px(-300 * s)};background:#2747ff"></div>
        <div id="wallWrap"><div id="wall">${WALL.map((f) => `<img src="assets/img/${f}.jpg" alt="" />`).join("")}</div></div>
        <div id="wallShade" class="full"></div>
      </div>
      <div id="tout" class="clip full" data-start="15.28" data-duration="1.76" data-track-index="5">
        ${ln("t1", "Tout ça", "a")}
        ${ln("t2", "dans une seule", "b d")}
        ${ln("t3", "application.", "b d")}
      </div>
      <div id="sSearch" class="clip full" data-start="17.04" data-duration="2.8" data-track-index="5">
        <div id="trouve">${ln("tr1", "Trouve ton programme", "ttl d")}${ln("tr2", "en un instant", "sub")}</div>
        <div id="srch">
          <div class="bar" id="bar"><div class="mag"></div><span id="q"></span><div id="caret"></div></div>
          <div class="res">
            <div class="c on" id="r0"><img src="assets/img/tv-sports.jpg" alt="" /><div>Ligue des champions</div></div>
            <div class="c" id="r1"><img src="assets/img/tv-direct.jpg" alt="" /><div>Chaînes sport</div></div>
            <div class="c" id="r2"><img src="assets/img/tv-films.jpg" alt="" /><div>Foot</div></div>
          </div>
        </div>
      </div>

      <!-- 19,84 – 23,8 : fluidité -->
      <div id="tFlu" class="clip txt" data-start="19.84" data-duration="3.96" data-track-index="5">
        ${ln("fl1", "Fluide.", "ttl d")}
        ${ln("fl2", "même avec un petit débit", "sub")}
        <div id="chip" class="chip"><div class="bars"><i class="on" style="height:30%"></i><i class="on" style="height:55%"></i><i id="bar3" style="height:78%"></i><i id="bar4" style="height:100%"></i></div><span id="chipA">Réseau faible</span><span id="chipB" class="ok" style="display:none">Lecture fluide ✓</span></div>
      </div>

      <!-- 23,8 – 27,04 : essai gratuit -->
      <div id="sEssai" class="clip full" data-start="23.8" data-duration="3.24" data-track-index="5">
        <div id="h24c" class="glass">
          <div id="h24" class="d"><span id="h24n">0</span> h</div>
          <div id="h24s" class="d">d'essai gratuit</div>
          <div id="h24t">pour tout découvrir</div>
        </div>
      </div>

      <!-- 27,04 – 32,72 : prix -->
      <div id="sPrix" class="clip full brand" data-start="27.04" data-duration="5.68" data-track-index="3">
        <div class="blob" id="b3" style="width:${px(1000 * s)};height:${px(1000 * s)};left:${px(W / 2 - 500 * s)};top:${px(H / 2 - 500 * s)};background:#ffd60a;opacity:0.18"></div>
      </div>
      <div id="prix" class="clip full" data-start="27.04" data-duration="5.68" data-track-index="5">
        ${ln("ens", "Ensuite, seulement", "")}
        <div class="cards">
          <div class="pc glass" id="pc1"><div class="n d">1 000 F</div><div class="u">CFA / MOIS</div></div>
          <div class="pc glass best" id="pc2"><div class="n d">10 000 F</div><div class="u">CFA / AN</div><div id="stamp" class="d">2 mois offerts</div></div>
        </div>
      </div>

      <!-- 32,72 – fin -->
      <div id="sFin" class="clip full brand" data-start="32.72" data-duration="${(DUR - 32.72).toFixed(2)}" data-track-index="3">
        <div class="blob" id="b4" style="width:${px(1100 * s)};height:${px(1100 * s)};left:${px(W / 2 - 550 * s)};top:${px(H / 2 - 700 * s)};background:#ffd60a;opacity:0.22"></div>
      </div>
      <div id="fin" class="clip full" data-start="32.72" data-duration="${(DUR - 32.72).toFixed(2)}" data-track-index="5">
        ${ln("dl", "Télécharge-la maintenant", "")}
        <div class="logoW" id="logoF"><img src="assets/img/logo_missax_complet.png" alt="MISSA X TV" /><div class="shine" id="shine2"></div></div>
        <div class="plats" id="plats"><span>Android TV</span><span>Box TV</span><span>Téléphone</span></div>
        <div id="url">missatv.pages.dev</div>
        ${ln("merite", "Ton écran mérite mieux.", "d")}
      </div>

      <!-- Finitions globales -->
      ${CUTS.map((c, i) => `<div id="lk${i}" class="clip full leak" data-start="${(c - 0.25).toFixed(2)}" data-duration="0.6" data-track-index="8"></div>`).join("\n      ")}
      <div class="clip full vig" data-start="0" data-duration="${DUR}" data-track-index="9"></div>
      <div id="grain" class="clip full grain" data-start="0" data-duration="${DUR}" data-track-index="10"></div>
    </div>
    <script>
      const tl = gsap.timeline({ paused: true });
      const W = ${W}, H = ${H}, S = ${s}, LAND = ${L}, PORT = ${P};
      const CUTS = ${JSON.stringify(CUTS)};
      const up = (sel, t, d = 0.45, st = 0.08) => tl.fromTo(sel + " > span", { yPercent: 115 }, { yPercent: 0, duration: d, stagger: st, ease: "expo.out" }, t);
      const out = (sel, t, d = 0.22) => tl.to(sel + " > span", { yPercent: -115, duration: d, ease: "power3.in" }, t);

      // Plans : léger travelling avant + coup de zoom à l'entrée
      ${JSON.stringify(PLANS)}.forEach((p, i) => {
        tl.fromTo("#v" + i, { scale: 1.12 }, { scale: 1.02, duration: p[2], ease: "power1.out" }, p[1]);
      });

      // 0 : STOP en glitch
      tl.fromTo("#stop", { scale: 1.7, opacity: 0 }, { scale: 1, opacity: 1, duration: 0.3, ease: "expo.out" }, 0.02);
      [0.04, 0.1, 0.16, 0.24, 0.34, 0.46].forEach((t, i) => {
        const dx = (i % 2 ? -1 : 1) * (18 - i * 2.5) * S;
        tl.set("#stopR", { opacity: 0.9, x: dx, y: -dx * 0.3 }, t);
        tl.set("#stopC", { opacity: 0.9, x: -dx, y: dx * 0.3 }, t);
        tl.set("#stop", { x: dx * 0.4, skewX: i % 2 ? 6 : -6 }, t);
      });
      tl.set(["#stopR", "#stopC"], { opacity: 0 }, 0.56);
      tl.set("#stop", { x: 0, skewX: 0 }, 0.56);
      tl.to(".stopw", { scale: 0.62, duration: 0.5, ease: "power3.inOut" }, 0.58);
      up("#hk1", 0.64); up("#hk2", 1.84); up("#hk3", 2.62, 0.5);
      tl.to("#hk3 > span", { scale: 1.06, duration: 0.25, yoyo: true, repeat: 1, ease: "sine.inOut" }, 2.95);
      tl.to("#hook", { opacity: 0, filter: "blur(10px)", duration: 0.18 }, 3.3);

      // 3,44 : Passe à Missa X TV
      tl.fromTo("#halo", { scale: 0.3, opacity: 0 }, { scale: 1, opacity: 1, duration: 0.8, ease: "expo.out" }, 3.44);
      tl.to("#halo", { scale: 1.15, opacity: 0.7, duration: 0.6, yoyo: true, repeat: 1, ease: "sine.inOut" }, 4.2);
      up("#passe", 3.46);
      tl.fromTo("#logoW", { scale: 0.55, opacity: 0, filter: "blur(18px)" }, { scale: 1, opacity: 1, filter: "blur(0px)", duration: 0.6, ease: "expo.out" }, 3.82);
      tl.fromTo("#shine1", { backgroundPosition: "130% 0" }, { backgroundPosition: "-30% 0", duration: 0.7, ease: "power2.inOut" }, 4.3);
      tl.to("#reveal", { scale: 1.25, opacity: 0, filter: "blur(12px)", duration: 0.3, ease: "power3.in" }, 4.84);

      // 5,12 : films / séries / mangas — le plan TV passe en arrière-plan flou
      tl.to("#v1", { filter: "saturate(1.1) contrast(1.05) blur(${Math.round(14 * s)}px) brightness(0.5)", duration: 0.4 }, 4.95);
      tl.fromTo("#tvA", { rotationY: LAND ? -32 : 0, rotationX: PORT ? 22 : 10, y: 260 * S, opacity: 0, scale: 0.85 },
        { rotationY: LAND ? -12 : 0, rotationX: PORT ? 6 : 4, y: 0, opacity: 1, scale: 1, duration: 0.7, ease: "expo.out" }, 5.05);
      tl.to("#tvA", { rotationY: LAND ? -6 : 0, rotationX: 0, duration: 1.4, ease: "sine.inOut" }, 5.75);
      tl.fromTo("#tvA .glare", { backgroundPosition: "120% 0" }, { backgroundPosition: "-20% 0", duration: 1.2, ease: "power1.inOut" }, 5.3);
      tl.fromTo("#tvA-1", { clipPath: "inset(0 0 0 100%)" }, { clipPath: "inset(0 0 0 0%)", duration: 0.32, ease: "expo.inOut" }, 6.06);
      tl.fromTo("#tvA-2", { clipPath: "inset(0 0 0 100%)" }, { clipPath: "inset(0 0 0 0%)", duration: 0.32, ease: "expo.inOut" }, 6.54);
      tl.fromTo("#icFilms", { scale: 0, rotation: -25, opacity: 0 }, { scale: 1, rotation: 0, opacity: 1, duration: 0.6, ease: "back.out(2)" }, 5.25);
      tl.to("#icFilms", { y: -24 * S, rotation: 6, duration: 1.2, ease: "sine.inOut" }, 5.85);
      up("#fPre", 5.12); up("#f0", 5.16);
      out("#f0", 6.06); up("#f1", 6.16, 0.35);
      out("#f1", 6.56); up("#f2", 6.64, 0.35);
      tl.to(["#sFilms", "#tFilms"], { opacity: 0, scale: 1.08, duration: 0.18, ease: "power2.in" }, 7.02);

      // 7,2 : chaînes en direct
      tl.fromTo("#livePill", { scale: 0, opacity: 0 }, { scale: 1, opacity: 1, duration: 0.4, ease: "back.out(2.4)" }, 7.25);
      tl.to("#ldot", { opacity: 0.15, duration: 0.25, yoyo: true, repeat: 5, ease: "none" }, 7.5);
      tl.fromTo("#cnt", { opacity: 0, y: 30 * S }, { opacity: 1, y: 0, duration: 0.35, ease: "expo.out" }, 7.3);
      const cn = { v: 0 };
      tl.fromTo(cn, { v: 0 }, { v: 10000, duration: 1.2, ease: "power3.out", onUpdate: () => { document.getElementById("cntN").textContent = Math.round(cn.v).toLocaleString("fr-FR").replace(/\\u202f/g, " "); } }, 7.35);
      up("#cntS", 7.8);
      tl.to("#tLive", { opacity: 0, x: -40 * S, duration: 0.18, ease: "power2.in" }, 8.94);

      // 9,12 : sport / musique / podcasts / radio sur le téléphone
      tl.fromTo("#phA", { y: PORT ? 900 * S : 120 * S, x: LAND ? 500 * S : 0, rotationY: LAND ? -40 : 0, rotationZ: PORT ? 0 : 8, opacity: 0 },
        { y: 0, x: 0, rotationY: LAND ? -14 : 0, rotationZ: 0, opacity: 1, duration: 0.65, ease: "expo.out" }, 9.0);
      tl.to("#phA", { rotationY: LAND ? -4 : 0, y: -14 * S, duration: 2.8, ease: "sine.inOut" }, 9.65);
      tl.fromTo("#phA .glare", { backgroundPosition: "120% 0" }, { backgroundPosition: "-20% 0", duration: 1.4, ease: "power1.inOut" }, 9.4);
      [[1, 9.86], [2, 10.66], [3, 11.62]].forEach(([n, t]) =>
        tl.fromTo("#phA-" + n, { clipPath: "inset(100% 0 0 0)" }, { clipPath: "inset(0% 0 0 0)", duration: 0.32, ease: "expo.inOut" }, t));
      tl.fromTo("#icSport", { scale: 0, rotation: 30, opacity: 0 }, { scale: 1, rotation: 0, opacity: 1, duration: 0.55, ease: "back.out(2)" }, 9.2);
      tl.to("#icSport", { scale: 0, rotation: -40, opacity: 0, duration: 0.25, ease: "back.in(2)" }, 9.82);
      tl.fromTo("#icMus", { scale: 0, rotation: -30, opacity: 0 }, { scale: 1, rotation: 0, opacity: 1, duration: 0.55, ease: "back.out(2)" }, 9.95);
      tl.to("#icMus", { y: -22 * S, rotation: 5, duration: 0.6, ease: "sine.inOut" }, 10.4);
      tl.to("#icMus", { scale: 0, opacity: 0, duration: 0.25, ease: "back.in(2)" }, 10.62);
      up("#uPre", 9.12); up("#u0", 9.14, 0.35);
      out("#u0", 9.84); up("#u1", 9.92, 0.35);
      out("#u1", 10.64); up("#u2", 10.72, 0.35);
      out("#u2", 11.6); up("#u3", 11.68, 0.35);
      tl.to(["#sUniv", "#tUniv"], { opacity: 0, duration: 0.18 }, 12.38);

      // 12,56 : jeux vidéo, enfants
      tl.fromTo("#tvB", { rotationY: LAND ? -30 : 0, rotationX: PORT ? 20 : 8, y: 240 * S, opacity: 0, scale: 0.86 },
        { rotationY: LAND ? -10 : 0, rotationX: PORT ? 5 : 3, y: 0, opacity: 1, scale: 1, duration: 0.65, ease: "expo.out" }, 12.5);
      tl.to("#tvB", { rotationY: LAND ? -4 : 0, rotationX: 0, duration: 2, ease: "sine.inOut" }, 13.15);
      tl.fromTo("#tvB-1", { clipPath: "inset(0 0 0 100%)" }, { clipPath: "inset(0 0 0 0%)", duration: 0.34, ease: "expo.inOut" }, 13.44);
      tl.fromTo("#icJeux", { scale: 0, rotation: -30, opacity: 0 }, { scale: 1, rotation: 0, opacity: 1, duration: 0.55, ease: "back.out(2)" }, 12.65);
      tl.to("#icJeux", { y: -26 * S, rotation: -8, duration: 0.8, ease: "sine.inOut" }, 13.2);
      tl.to("#icJeux", { scale: 0, opacity: 0, duration: 0.22, ease: "back.in(2)" }, 13.4);
      up("#k0", 12.58, 0.35); out("#k0", 13.44); up("#k1", 13.52, 0.35); up("#kS", 13.6);
      tl.to(["#sKids", "#tKids"], { opacity: 0, duration: 0.18 }, 15.1);

      // 15,28 : mur d'écrans + « tout dans une seule application »
      tl.fromTo("#wall", { x: 0, y: 200 * S }, { x: -260 * S, y: -420 * S, duration: 4.56, ease: "none" }, 15.28);
      tl.fromTo("#wallWrap", { scale: 1.25, opacity: 0 }, { scale: 1, opacity: 1, duration: 0.8, ease: "expo.out" }, 15.28);
      tl.fromTo("#b1", { x: 0 }, { x: 200 * S, y: 140 * S, duration: 4.5, ease: "sine.inOut" }, 15.28);
      tl.fromTo("#b2", { x: 0 }, { x: -220 * S, y: -100 * S, duration: 4.5, ease: "sine.inOut" }, 15.28);
      up("#t1", 15.3); up("#t2", 15.6, 0.5); up("#t3", 16.2, 0.5);
      tl.to("#tout", { opacity: 0, scale: 0.94, filter: "blur(8px)", duration: 0.25 }, 16.82);
      tl.to("#wallShade", { opacity: 1.0, duration: 0.3 }, 16.9);
      up("#tr1", 17.04, 0.45); up("#tr2", 17.3);
      tl.fromTo("#bar", { scaleX: 0.2, opacity: 0 }, { scaleX: 1, opacity: 1, duration: 0.45, ease: "expo.out" }, 17.1);
      const Q = "Ligue des champions", tq = { v: 0 };
      tl.fromTo(tq, { v: 0 }, { v: Q.length, duration: 1.05, ease: "none", onUpdate: () => { document.getElementById("q").textContent = Q.slice(0, Math.round(tq.v)); } }, 17.5);
      tl.to("#caret", { opacity: 0, duration: 0.01, yoyo: true, repeat: 9, repeatDelay: 0.24, ease: "none" }, 17.2);
      tl.fromTo([".res #r0", ".res #r1", ".res #r2"], { y: 60 * S, opacity: 0 }, { y: 0, opacity: 1, duration: 0.45, stagger: 0.1, ease: "expo.out" }, 18.6);
      tl.fromTo("#r0", { scale: 1 }, { scale: 1.06, duration: 0.3, ease: "back.out(3)" }, 19.15);
      tl.to("#sSearch", { opacity: 0, duration: 0.18 }, 19.66);

      // 19,84 : fluide même avec un petit débit
      up("#fl1", 20.9, 0.45); up("#fl2", 21.55);
      tl.fromTo("#chip", { opacity: 0, y: 20 * S }, { opacity: 1, y: 0, duration: 0.35, ease: "expo.out" }, 21.75);
      tl.set("#chipA", { display: "none" }, 22.6);
      tl.set("#chipB", { display: "inline" }, 22.6);
      tl.set(["#bar3", "#bar4"], { backgroundColor: "#ffd60a" }, 22.6);
      tl.fromTo("#chip", { scale: 1 }, { scale: 1.08, duration: 0.15, yoyo: true, repeat: 1, ease: "sine.inOut" }, 22.6);
      tl.to("#tFlu", { opacity: 0, duration: 0.18 }, 23.62);

      // 23,8 : 24 h d'essai gratuit
      tl.to("#v5", { filter: "saturate(1.1) blur(${Math.round(6 * s)}px) brightness(0.6)", duration: 0.5 }, 23.85);
      tl.fromTo("#h24c", { y: 120 * S, opacity: 0, scale: 0.9 }, { y: 0, opacity: 1, scale: 1, duration: 0.6, ease: "expo.out" }, 23.85);
      const hn = { v: 0 };
      tl.fromTo(hn, { v: 0 }, { v: 24, duration: 0.9, ease: "power2.out", onUpdate: () => { document.getElementById("h24n").textContent = Math.round(hn.v); } }, 23.9);
      tl.fromTo("#h24s", { opacity: 0, y: 20 * S }, { opacity: 1, y: 0, duration: 0.35, ease: "expo.out" }, 24.55);
      tl.fromTo("#h24t", { opacity: 0 }, { opacity: 1, duration: 0.3 }, 25.6);
      tl.to("#sEssai", { opacity: 0, scale: 1.05, duration: 0.2 }, 26.86);

      // 27,04 : prix
      tl.fromTo("#b3", { scale: 0.6 }, { scale: 1.2, duration: 5.6, ease: "sine.inOut" }, 27.04);
      up("#ens", 27.08);
      tl.fromTo("#pc1", { y: 140 * S, opacity: 0, rotationX: 30 }, { y: 0, opacity: 1, rotationX: 0, duration: 0.6, ease: "expo.out" }, 27.8);
      tl.fromTo("#pc2", { y: 140 * S, opacity: 0, rotationX: 30 }, { y: 0, opacity: 1, rotationX: 0, duration: 0.6, ease: "expo.out" }, 29.62);
      tl.to("#pc1", { opacity: 0.55, scale: 0.95, duration: 0.4 }, 29.8);
      tl.fromTo("#pc2", { scale: 1 }, { scale: 1.05, duration: 0.5, ease: "back.out(2)" }, 30.3);
      tl.fromTo("#stamp", { scale: 3, opacity: 0, rotation: -25 }, { scale: 1, opacity: 1, rotation: -7, duration: 0.35, ease: "back.out(2.5)" }, 31.45);
      tl.to("#prix", { opacity: 0, scale: 1.06, filter: "blur(8px)", duration: 0.22 }, 32.52);

      // 32,72 : fin
      up("#dl", 32.74);
      tl.fromTo("#logoF", { scale: 0.6, opacity: 0, filter: "blur(16px)" }, { scale: 1, opacity: 1, filter: "blur(0px)", duration: 0.7, ease: "expo.out" }, 33.3);
      tl.fromTo("#shine2", { backgroundPosition: "130% 0" }, { backgroundPosition: "-30% 0", duration: 0.9, ease: "power2.inOut" }, 33.9);
      tl.fromTo("#plats span", { opacity: 0, y: 24 * S }, { opacity: 1, y: 0, duration: 0.4, stagger: 0.1, ease: "expo.out" }, 34.0);
      tl.fromTo("#url", { opacity: 0 }, { opacity: 1, duration: 0.4 }, 34.4);
      up("#merite", 35.04, 0.55);
      tl.fromTo("#b4", { scale: 0.7, opacity: 0.1 }, { scale: 1.15, opacity: 0.3, duration: 4.5, ease: "sine.inOut" }, 32.72);
      tl.fromTo("#shine2", { backgroundPosition: "130% 0" }, { backgroundPosition: "-30% 0", duration: 0.9, ease: "power2.inOut" }, 36.0);

      // Traînées de lumière aux coupes
      CUTS.forEach((c, i) => {
        tl.fromTo("#lk" + i, { x: -W * 0.9, opacity: 0 }, { x: W * 0.9, opacity: 1, duration: 0.5, ease: "power2.inOut" }, c - 0.25);
        tl.to("#lk" + i, { opacity: 0, duration: 0.15 }, c + 0.2);
      });
      // Grain animé (positions fixes, rendu déterministe)
      const gr = document.getElementById("grain");
      tl.to({ f: 0 }, { f: 1, duration: ${DUR}, ease: "none", onUpdate: function () {
        const k = Math.floor(this.time() * 12);
        gr.style.transform = "translate(" + -((k * 137) % 512) + "px," + -((k * 211) % 512) + "px)";
      } }, 0);

      window.__timelines["main"] = tl;
    </script>
  </body>
</html>
`;
writeFileSync(new URL("index.html", import.meta.url), html);
console.log("index.html écrit au format", fmt);
