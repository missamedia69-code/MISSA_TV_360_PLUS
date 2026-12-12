# Mixage son de la pub : voix off + musique (décalée, bouclée, baissée sous la voix) + bruitages.
# python mix.py  ->  assets/audio/mix.wav (48 kHz stéréo, ~-14 LUFS pour Meta)
import subprocess, pathlib

A = pathlib.Path(__file__).parent / "assets"
DROP_SRC = 8.15          # instant du « drop » dans la musique source
DROP_AT = 3.44           # « Passe à Missa X TV »
OFF = DROP_SRC - DROP_AT # 4.71 s retirées au début
JUMP_AT = 27.04          # « Ensuite » : on reboucle 8 mesures plus tôt (117,5 BPM)
BAR8 = 8 * 4 * 60 / 117.5
END = 38.0

# [fichier, instant, volume]
SFX = [
    ("glitch", 0.00, 0.55), ("riser", 0.60, 0.45), ("boom", 3.40, 0.9),
    ("whoosh", 5.00, 0.35), ("pop", 6.16, 0.4), ("pop", 6.64, 0.4),
    ("whoosh", 7.10, 0.45), ("pop", 9.12, 0.45), ("pop", 9.92, 0.45), ("pop", 10.72, 0.45),
    ("pop", 11.68, 0.45), ("whoosh", 12.45, 0.45), ("pop", 13.52, 0.45),
    ("whoosh", 15.15, 0.5), ("pop", 17.10, 0.35), ("whoosh", 19.72, 0.45),
    ("whoosh", 23.70, 0.45), ("boom", 27.00, 0.6), ("pop", 27.84, 0.5),
    ("pop", 29.68, 0.5), ("boom", 31.60, 0.55), ("riser", 29.90, 0.3),
    ("boom", 32.70, 0.9), ("pop", 35.04, 0.4),
]

inputs = ["-i", str(A / "audio/pub.wav"), "-i", str(A / "audio/music.mp3"), "-i", str(A / "audio/music.mp3")]
for name, _, _ in SFX:
    inputs += ["-i", str(A / f"sfx/{name}.mp3")]

j1 = DROP_SRC - DROP_AT + JUMP_AT  # source à l'instant du saut
f = []
f.append("[0:a]aresample=48000,pan=stereo|c0=c0|c1=c0,acompressor=threshold=-20dB:ratio=3:attack=5:release=120,volume=1.6,apad=whole_dur=%s[vo]" % END)
f.append("[vo]asplit=2[vo1][vosc]")
f.append(f"[1:a]aresample=48000,atrim={OFF}:{j1 + 0.06},asetpts=PTS-STARTPTS,afade=t=out:st={JUMP_AT - 0.02}:d=0.08[mA]")
f.append(f"[2:a]aresample=48000,atrim={j1 - BAR8}:{j1 - BAR8 + (END - JUMP_AT)},asetpts=PTS-STARTPTS,afade=t=in:d=0.04,"
         f"afade=t=out:st={36.2 - JUMP_AT}:d={END - 36.2},adelay={int(JUMP_AT * 1000)}|{int(JUMP_AT * 1000)}[mB]")
f.append(f"[mA][mB]amix=inputs=2:normalize=0,volume=0.55,apad=whole_dur={END}[mus]")
f.append("[mus][vosc]sidechaincompress=threshold=0.03:ratio=6:attack=15:release=350:makeup=1[duck]")
labels = []
for i, (name, t, v) in enumerate(SFX):
    ms = int(t * 1000)
    f.append(f"[{i + 3}:a]aresample=48000,volume={v},adelay={ms}|{ms}[s{i}]")
    labels.append(f"[s{i}]")
f.append("".join(labels) + f"amix=inputs={len(SFX)}:normalize=0[sfx]")
f.append(f"[vo1][duck][sfx]amix=inputs=3:normalize=0,atrim=0:{END},loudnorm=I=-14:TP=-1.5:LRA=11,aresample=48000[out]")

cmd = ["ffmpeg", "-y", "-v", "error", *inputs, "-filter_complex", ";".join(f), "-map", "[out]",
       "-ac", "2", "-ar", "48000", str(A / "audio/mix.wav")]
subprocess.run(cmd, check=True)
print("mix.wav écrit")
