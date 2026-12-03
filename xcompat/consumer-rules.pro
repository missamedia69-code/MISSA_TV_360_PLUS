# MISSA X TV : tout ce que les extensions voient garde son nom.
# Les extensions sont chargées à l'exécution (PathClassLoader) : R8 ne voit pas leurs appels.

# --- API des extensions (:library) et contrat (:xcompat) ---
-keep class com.lagradost.** { *; }
-keep interface com.lagradost.** { *; }

# --- Bibliothèques appelées directement par les extensions ---
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.json.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class com.google.gson.** { *; }
# Écrans de réglages de certaines extensions (15 / 38)
-keep class androidx.appcompat.** { *; }
-keep class androidx.fragment.** { *; }
-keep class androidx.recyclerview.** { *; }
-keep class com.google.android.material.** { *; }
-keep class androidx.core.** { *; }
-keep class androidx.lifecycle.** { *; }

-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, Exceptions, SourceFile, LineNumberTable

-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.mozilla.javascript.**
-dontwarn com.fasterxml.jackson.databind.ext.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# parseJson<T>() (inline) crée une sous-classe anonyme de TypeReference dans le code appelant :
# R8 doit garder sa signature générique, sinon Jackson ne connaît plus le type à lire.
-keepattributes Signature
-keep,allowobfuscation,allowshrinking class * extends com.fasterxml.jackson.core.type.TypeReference
-keep,allowobfuscation,allowshrinking class com.fasterxml.jackson.core.type.TypeReference
