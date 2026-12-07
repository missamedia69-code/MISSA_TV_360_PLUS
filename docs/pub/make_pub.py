"""Vidéo publicitaire MISSA X TV (1920x1080, 30 i/s) à partir des vraies captures Android TV."""
import math, subprocess, wave
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter

W, H, FPS = 1920, 1080, 30
CAP = "/home/user/MISSA_TV_360_PLUS/docs/captures-tv/"
LOGO = "/home/user/MISSA_TV_360_PLUS/missax/src/main/res/drawable-nodpi/logo_missax_complet.webp"
OUT = "/home/user/MISSA_TV_360_PLUS/docs/pub/"
F = "/usr/share/fonts/opentype/inter/Inter-"
font = lambda w, s: ImageFont.truetype(F + w + ".otf", s)

BG = (11, 15, 23); YEL = (250, 204, 21); GREEN = (34, 197, 94); TXT = (243, 244, 246); MUT = (156, 163, 175)

def ease(t): t = max(0.0, min(1.0, t)); return 1 - (1 - t) ** 3
def ease_io(t): t = max(0.0, min(1.0, t)); return t * t * (3 - 2 * t)

logo = Image.open(LOGO).convert("RGBA")

def light_bg():
    """Fond clair (le logo n'est jamais posé sur du noir)."""
    y = np.linspace(0, 1, H)[:, None]; x = np.linspace(0, 1, W)[None, :]
    a = np.clip(0.55 * x + 0.45 * y, 0, 1)[..., None]
    c1 = np.array([255, 255, 255]); c2 = np.array([254, 240, 160])
    return Image.fromarray((c1 * (1 - a) + c2 * a).astype(np.uint8), "RGB")

def dark_bg():
    y = np.linspace(0, 1, H)[:, None]; x = np.linspace(0, 1, W)[None, :]
    g = np.exp(-(((x - 0.8) ** 2) / 0.08 + ((y - 0.2) ** 2) / 0.1))[..., None]
    base = np.array(BG, float) * np.ones((H, W, 1))
    return Image.fromarray(np.clip(base + g * np.array([60, 48, 0]), 0, 255).astype(np.uint8), "RGB")

LIGHT, DARK = light_bg(), dark_bg()

def tv_frame(sw, sh):
    """Cadre de téléviseur (bord fin, pied) en RGBA, avec la zone d'écran transparente."""
    b = 18; fw, fh = sw + 2 * b, sh + 2 * b + 60
    im = Image.new("RGBA", (fw, fh), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.rounded_rectangle((0, 0, fw - 1, sh + 2 * b), 22, fill=(28, 32, 40, 255), outline=(70, 76, 88, 255), width=3)
    d.rectangle((b, b, b + sw - 1, b + sh - 1), fill=(0, 0, 0, 0))
    d.polygon([(fw // 2 - 120, sh + 2 * b), (fw // 2 + 120, sh + 2 * b), (fw // 2 + 170, fh - 8), (fw // 2 - 170, fh - 8)], fill=(40, 44, 54, 255))
    return im, b

SW, SH = 1088, 612
FRAME, BORDER = tv_frame(SW, SH)
shadow = Image.new("RGBA", (FRAME.width + 120, FRAME.height + 120), (0, 0, 0, 0))
ImageDraw.Draw(shadow).rounded_rectangle((60, 70, FRAME.width + 60, FRAME.height + 40), 30, fill=(0, 0, 0, 170))
shadow = shadow.filter(ImageFilter.GaussianBlur(28))

def text_block(d, x, y, lines, fnt, fill, gap=12):
    for ln in lines:
        d.text((x, y), ln, font=fnt, fill=fill); y += fnt.size + gap
    return y

# (capture, surtitre, titre en lignes, sous-titre)
SCENES = [
    ("01-accueil", "TOUT EN UN", ["Une seule appli", "pour tout regarder"], "Films, séries, direct, sport, musique, jeux"),
    ("02-films", "À LA DEMANDE", ["Films et séries", "quand vous voulez"], "Des milliers de titres, triés pour vous"),
    ("06-tv-direct", "TV EN DIRECT", ["Plus de 11 000", "chaînes du monde"], "Afrique, Europe, Amériques : zappez à la télécommande"),
    ("07-sports", "SPORTS", ["Les matchs en direct", "et les scores"], "Football, NBA et bien plus, en temps réel"),
    ("05-enfants", "ENFANTS", ["Dessins animés", "pour les petits"], "Un univers à part, simple et coloré"),
    ("10-radio", "MUSIQUE ET RADIO", ["Radios, musiques", "et podcasts"], "RFI, Africa Radio, BBC Afrique, France Inter…"),
    ("11-jeux", "JEUX", ["Jeux d'arcade", "à la télécommande"], "Téléchargés une fois, jouables hors connexion"),
]
SCENE_LEN = 3.4
INTRO, OUTRO, MONTAGE = 3.6, 5.0, 3.0
caps = {s[0]: Image.open(CAP + s[0] + ".jpg").convert("RGB") for s in SCENES}

def scene_frame(i, t):
    cap, kicker, title, sub = SCENES[i]
    im = DARK.copy(); d = ImageDraw.Draw(im)
    p = ease(t / 0.6)
    # Texte à gauche, qui glisse depuis la gauche.
    x = int(90 - 60 * (1 - p))
    d.rounded_rectangle((x, 300, x + 8, 560), 4, fill=YEL)
    k = font("Bold", 30); tf = font("ExtraBold", 54); sf = font("Medium", 30)
    d.text((x + 36, 300), kicker, font=k, fill=YEL)
    while max(d.textlength(l, font=tf) for l in title) > 580: tf = font("ExtraBold", tf.size - 2)
    y = text_block(d, x + 36, 352, title, tf, TXT, 6)
    # Sous-titre sur 2 lignes au plus, sans couper un mot.
    words, lines, cur = sub.split(), [], ""
    for w_ in words:
        test = (cur + " " + w_).strip()
        if d.textlength(test, font=sf) > 540 and cur: lines.append(cur); cur = w_
        else: cur = test
    lines.append(cur)
    text_block(d, x + 36, y + 18, lines, sf, MUT, 8)
    # Téléviseur à droite, qui monte, avec un léger zoom sur la capture.
    z = 1.0 + 0.06 * (t / SCENE_LEN)
    src = caps[cap]; cw, ch = int(src.width / z), int(src.height / z)
    ox, oy = (src.width - cw) // 2, int((src.height - ch) * 0.35)
    screen = src.crop((ox, oy, ox + cw, oy + ch)).resize((SW, SH), Image.BILINEAR)
    fx = 760; fy = int(170 + 80 * (1 - p))
    im.paste(shadow, (fx - 60, fy - 60), shadow)
    im.paste(screen, (fx + BORDER, fy + BORDER))
    im.paste(FRAME, (fx, fy), FRAME)
    return im

def intro_frame(t):
    im = LIGHT.copy(); d = ImageDraw.Draw(im)
    s = 0.6 + 0.4 * ease(t / 0.9)
    lw = int(980 * s); lh = int(logo.height * lw / logo.width)
    lg = logo.resize((lw, lh), Image.LANCZOS)
    im.paste(lg, ((W - lw) // 2, 330 - lh // 2 + 60), lg)
    a = ease((t - 0.9) / 0.7)
    if a > 0:
        f1 = font("ExtraBold", 62); f2 = font("Medium", 36)
        l1 = "Votre télé n'a jamais été aussi complète"
        l2 = "Films · Séries · TV en direct · Sports · Musique · Jeux"
        col = lambda c: tuple(int(255 * (1 - a) + v * a) for v in c)
        d.text(((W - d.textlength(l1, font=f1)) / 2, 700 + 20 * (1 - a)), l1, font=f1, fill=col((17, 24, 39)))
        d.text(((W - d.textlength(l2, font=f2)) / 2, 800 + 20 * (1 - a)), l2, font=f2, fill=col((75, 85, 99)))
    return im

ALL = [Image.open(CAP + n + ".jpg").convert("RGB").resize((480, 270), Image.BILINEAR) for n in
       ["01-accueil", "02-films", "04-docs-live", "05-enfants", "06-tv-direct", "07-sports", "08-musiques", "09-podcasts", "10-radio", "11-jeux", "01-accueil", "07-sports"]]

def montage_frame(t):
    im = DARK.copy(); d = ImageDraw.Draw(im)
    for i, th in enumerate(ALL):
        r, c = divmod(i, 4)
        delay = (r * 4 + c) * 0.06; p = ease((t - delay) / 0.5)
        if p <= 0: continue
        x = 120 + c * 430 + int((1 - p) * 80); y = 200 + r * 250
        th2 = th.resize((400, 225), Image.BILINEAR)
        m = Image.new("L", th2.size, 0); ImageDraw.Draw(m).rounded_rectangle((0, 0, 399, 224), 14, fill=int(255 * p))
        im.paste(th2, (x, y), m)
    a = ease((t - 0.8) / 0.6)
    f = font("ExtraBold", 58); l = "Android TV · Box TV · Tablette · Téléphone"
    d.text(((W - d.textlength(l, font=f)) / 2, 60 + 20 * (1 - a)), l, font=f,
           fill=tuple(int(v * a + b * (1 - a)) for v, b in zip(TXT, BG)))
    return im

def outro_frame(t):
    im = LIGHT.copy(); d = ImageDraw.Draw(im)
    s = 0.85 + 0.15 * ease(t / 0.7)
    lw = int(760 * s); lh = int(logo.height * lw / logo.width)
    lg = logo.resize((lw, lh), Image.LANCZOS)
    im.paste(lg, ((W - lw) // 2, 120), lg)
    a = ease((t - 0.5) / 0.6)
    if a > 0:
        f1 = font("Black", 76); f2 = font("Bold", 52); f3 = font("Medium", 34)
        l1 = "Essai gratuit"; y = 560 + int(20 * (1 - a))
        tw = d.textlength(l1, font=f1)
        d.rounded_rectangle(((W - tw) / 2 - 50, y - 10, (W + tw) / 2 + 50, y + 100), 55, fill=YEL)
        d.text(((W - tw) / 2, y), l1, font=f1, fill=(17, 24, 39))
        l2 = "Téléchargez sur missatv.pages.dev"
        d.text(((W - d.textlength(l2, font=f2)) / 2, y + 160), l2, font=f2, fill=(17, 24, 39))
        b = ease((t - 1.2) / 0.6)
        if b > 0:
            l3 = "Pensée pour la télécommande. Simple, rapide, en français."
            d.text(((W - d.textlength(l3, font=f3)) / 2, y + 250), l3, font=f3,
                   fill=tuple(int(255 * (1 - b) + v * b) for v in (75, 85, 99)))
    return im

# Programme : (durée, fonction(t))
PROG = [(INTRO, intro_frame)] + [(SCENE_LEN, (lambda i: lambda t: scene_frame(i, t))(i)) for i in range(len(SCENES))] \
       + [(MONTAGE, montage_frame), (OUTRO, outro_frame)]
TOTAL = sum(p[0] for p in PROG)
XF = 0.35  # fondu enchaîné entre deux plans

def frame_at(T):
    acc = 0
    for k, (dur, fn) in enumerate(PROG):
        if T < acc + dur or k == len(PROG) - 1:
            t = T - acc; im = fn(t)
            if k + 1 < len(PROG) and t > dur - XF:
                im = Image.blend(im, PROG[k + 1][1](0.0), (t - (dur - XF)) / XF)
            if T > TOTAL - 0.6:
                im = Image.blend(im, Image.new("RGB", (W, H), (255, 255, 255)), (T - (TOTAL - 0.6)) / 0.6 * 0.0)
            return im
        acc += dur

# --------------------------------------------------------------- musique (synthèse)
def music(seconds, sr=44100, bpm=112):
    n = int(seconds * sr); t = np.arange(n) / sr; out = np.zeros(n)
    beat = 60 / bpm
    def env(start, dur, a=0.005, r=0.2):
        e = np.zeros(n); i0 = int(start * sr); i1 = min(n, int((start + dur + r) * sr))
        if i0 >= n: return e
        tt = np.arange(i1 - i0) / sr
        e[i0:i1] = np.minimum(1, tt / a) * np.where(tt < dur, 1, np.exp(-(tt - dur) / max(r, 1e-3) * 3))
        return e
    # Grosse caisse sur chaque temps, à partir de la 2e mesure.
    kick = np.zeros(n)
    for b in np.arange(beat * 4, seconds, beat):
        i0 = int(b * sr); L = min(n - i0, int(0.35 * sr))
        if L <= 0: continue
        tt = np.arange(L) / sr; f = 50 + 90 * np.exp(-tt * 30)
        kick[i0:i0 + L] += np.sin(2 * np.pi * np.cumsum(f) / sr) * np.exp(-tt * 9)
    # Charleston sur les contretemps.
    rng = np.random.default_rng(1); noise = rng.standard_normal(n)
    hat = np.zeros(n)
    for b in np.arange(beat * 4 + beat / 2, seconds, beat):
        i0 = int(b * sr); L = min(n - i0, int(0.06 * sr))
        if L > 0: hat[i0:i0 + L] += noise[i0:i0 + L] * np.exp(-np.arange(L) / sr * 60)
    hat = np.diff(hat, prepend=0)
    # Accords (la mineur, fa, do, sol) en nappe + basse.
    chords = [(57, 60, 64), (53, 57, 60), (48, 52, 55), (55, 59, 62)]
    hz = lambda m: 440 * 2 ** ((m - 69) / 12)
    pad = np.zeros(n); bass = np.zeros(n); bar = beat * 4
    for k, s in enumerate(np.arange(0, seconds, bar)):
        ch = chords[k % 4]; e = env(s, bar - 0.05, a=0.08, r=0.3)
        for m in ch:
            for det in (-0.12, 0.12):
                pad += e * np.sin(2 * np.pi * hz(m + 12) * (1 + det / 100) * t) * 0.06
        for j in range(8):
            e2 = env(s + j * beat / 2, beat / 2 - 0.04, a=0.003, r=0.05)
            ph = 2 * np.pi * hz(ch[0] - 12) * t
            bass += e2 * (np.sin(ph) + 0.3 * np.sin(2 * ph)) * 0.22
    # Petite mélodie en arpège sur la fin de chaque mesure.
    arp = np.zeros(n)
    for k, s in enumerate(np.arange(bar * 2, seconds, bar)):
        ch = chords[k % 4]
        for j, m in enumerate([ch[0], ch[1], ch[2], ch[1] + 12]):
            e = env(s + 2 * beat + j * beat / 2, beat / 2 - 0.05, a=0.004, r=0.15)
            arp += e * np.sin(2 * np.pi * hz(m + 12) * t) * np.exp(0) * 0.08
    mix = 0.55 * kick + 0.10 * hat + pad + bass + arp
    fade = np.minimum(1, t / 0.8) * np.minimum(1, (seconds - t) / 1.5)
    mix *= fade; mix /= np.max(np.abs(mix)) * 1.12
    return (mix * 32767).astype(np.int16), sr

if __name__ == "__main__":
    import os, sys
    os.makedirs(OUT, exist_ok=True)
    pcm, sr = music(TOTAL)
    with wave.open("/tmp/claude-0/s/579277670781/scratchpad/pub/music.wav", "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(sr); w.writeframes(pcm.tobytes())
    if len(sys.argv) > 1:  # aperçus
        for T in map(float, sys.argv[1:]): frame_at(T).save(f"/tmp/claude-0/s/579277670781/scratchpad/pub/f{T:05.1f}.jpg")
        sys.exit()
    ff = subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
                           "-i", "/tmp/claude-0/s/579277670781/scratchpad/pub/music.wav",
                           "-c:v", "libx264", "-preset", "medium", "-crf", "20", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k",
                           "-shortest", "-movflags", "+faststart", OUT + "MISSA-X-TV-publicite.mp4"], stdin=subprocess.PIPE)
    for i in range(int(TOTAL * FPS)):
        ff.stdin.write(frame_at(i / FPS).tobytes())
    ff.stdin.close(); ff.wait(); print("ok", TOTAL)
