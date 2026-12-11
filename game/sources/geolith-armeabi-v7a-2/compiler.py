"""Recompile libgeolith.so (armeabi-v7a), la version rapide pour téléviseurs et box 32 bits.

    unzip ../geolith-libretro-0.5.0-source.zip -d geolith && cd geolith
    git apply ../vitesse-android.patch
    python ../compiler.py <ndk>/toolchains/llvm/prebuilt/<pc>/bin/clang . libgeolith.so

NDK r27c. « partie.profdata » = profil d'une vraie partie (Metal Slug, 3 200 images) jouée sur
une TV Cortex-A53 : il guide l'optimisation. « -ffp-contract=off » garde un son identique au bit
près à la version d'origine.
"""
import os, re, subprocess, sys

clang, src, out = sys.argv[1:4]
out = os.path.abspath(out)
profile = sys.argv[4:] or ["-fprofile-use=" + os.path.join(os.path.dirname(os.path.abspath(__file__)), "partie.profdata")]
os.chdir(src)  # chemins relatifs : ils font partie des noms dans le profil
mk = open("libretro/Makefile.common").read()
files = [x[1:] for x in re.findall(r"\$\(CORE_DIR\)(/\S+\.c)", mk)]
inc = ["-I" + x[1:] for x in re.findall(r"-I\$\(CORE_DIR\)(\S+)", mk)]
defs = re.findall(r"-D\S+", mk) + ["-DANDROID", "-D__LIBRETRO__", "-DZ7_ST", "-DNDEBUG"]
subprocess.check_call([
    clang, "--target=armv7a-linux-androideabi21", "-marm", "-march=armv7-a", "-mfpu=neon", "-mtune=cortex-a53",
    "-O3", "-flto", "-fPIC", "-fvisibility=hidden", "-fomit-frame-pointer", "-fno-stack-protector",
    "-ffunction-sections", "-w", "-ffp-contract=off", *profile,
    *inc, *defs, *files, "-shared", "-Wl,--version-script=libretro/link.T", "-Wl,-O2",
    "-Wl,--gc-sections", "-Wl,-z,max-page-size=16384", "-Wl,-soname,libretro.so", "-s", "-lz", "-lm", "-o", out,
])
