# MISSA X TV : le code de l'application (com.missax.*) est élagué et optimisé par R8.
# Les règles du contrat avec les extensions viennent de :xcompat (consumer-rules.pro).

# Classes chargées par nom depuis le manifeste
-keep class com.missax.XApp
-keep class com.missax.XActivity

# Classes lues par Jackson (repo.json, plugins.json) : noms et constructeurs intacts
-keep class com.missax.core.plugins.RepoManifest { *; }
-keep class com.missax.core.plugins.SitePlugin { *; }

# FFmpeg (nextlib) : méthodes appelées depuis le code natif
-keep class io.github.anilbeesetti.nextlib.** { *; }
-keepclasseswithmembernames class * { native <methods>; }

# NewPipeExtractor (dans :library) et ses dépendances optionnelles
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.annotation.**
-dontwarn org.slf4j.**

# Univers Jeux (Neo Geo) : LibretroDroid est appelé depuis sa bibliothèque native
# (JNI : noms de classes, de méthodes et de champs fixes) et utilise @OnLifecycleEvent.
-keep class com.swordfish.libretrodroid.** { *; }
-keepclassmembers class * {
    @androidx.lifecycle.OnLifecycleEvent *;
}

# Durcissement (lot sécurité 1.0.6)
# Tout le code de l'appli dans un seul paquet aux noms courts : sa structure (licence,
# sécurité, paiement) ne se lit plus dans l'APK. Les classes nommées dans le manifeste et
# celles gardées plus haut conservent leur nom.
-repackageclasses 'x'
-allowaccessmodification
# Journaux de mise au point retirés de la version publiée (Log.w / Log.e restent : rapports
# de plantage et diagnostic sur les box).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
