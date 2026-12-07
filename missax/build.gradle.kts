import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * MISSA X TV — nouvelle application, réécrite de zéro (com.missax.tv).
 *
 * - Lit les mêmes extensions que MISSA TV 360 PLUS, sans changement (contrat dans :xcompat).
 * - Tout son code vit dans com.missax.* : R8 l'élague et l'optimise entièrement.
 * - 100 % Compose, une seule activité.
 * - S'installe à côté de MISSA TV 360 PLUS (identifiant différent).
 */
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
}

val javaTarget = JvmTarget.fromTarget(libs.versions.jvmTarget.get())

/**
 * Contenus MISSA rangés dans l'APK (utilisables dès le 1er lancement, même sans licence) :
 * liste des chaînes TV et configuration des extensions.
 */
abstract class CopyLiveTvPlaylistTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val playlist: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val extensionsConfig: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val target = File(out, "tv/chaines.m3u")
        target.parentFile.mkdirs()
        playlist.get().asFile.copyTo(target, overwrite = true)
        val config = File(out, "extensions/config.json")
        config.parentFile.mkdirs()
        extensionsConfig.get().asFile.copyTo(config, overwrite = true)
    }
}

val copyLiveTvPlaylist = tasks.register<CopyLiveTvPlaylistTask>("copyLiveTvPlaylist") {
    playlist.set(layout.projectDirectory.file("../tv/chaines.m3u"))
    extensionsConfig.set(layout.projectDirectory.file("../extensions/config.json"))
    outputDir.set(layout.buildDirectory.dir("generated/missax-tv"))
}

android {
    namespace = "com.missax"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.missax.tv"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 100
        versionName = "1.0.0"
    }

    androidComponents {
        onVariants { variant ->
            variant.sources.assets?.addGeneratedSourceDirectory(
                copyLiveTvPlaylist,
                CopyLiveTvPlaylistTask::outputDir
            )
        }
    }

    // Clé propre à MISSA X TV, toujours la même (les mises à jour s'installent par-dessus).
    // Ses informations sont dans un fichier hors du dépôt, indiqué par « missax.signing » dans
    // local.properties ou par la variable d'environnement MISSAX_SIGNING.
    val signingFile = (localProperty("missax.signing") ?: System.getenv("MISSAX_SIGNING"))
        ?.let { file(it) }?.takeIf { it.isFile }
    if (signingFile != null) {
        val props = Properties().apply { signingFile.inputStream().use { load(it) } }
        signingConfigs.create("missax") {
            storeFile = file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            // APK d'essai (-PmissaxTest=true) : s'installe à côté de la version du propriétaire
            // (autre identifiant, « -test » dans le numéro de version).
            if (providers.gradleProperty("missaxTest").orNull == "true") {
                applicationIdSuffix = ".test"
                versionNameSuffix = "-test"
            }
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (signingFile != null) {
                signingConfigs.getByName("missax")
            } else {
                logger.warn("MISSA X : clé de signature introuvable, APK signé avec la clé debug")
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.toVersion(javaTarget.target)
        targetCompatibility = JavaVersion.toVersion(javaTarget.target)
    }

    buildFeatures {
        buildConfig = true
    }

    // 2 langues seulement : français (par défaut) et anglais.
    androidResources {
        localeFilters += listOf("fr", "en")
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    lint {
        checkReleaseBuilds = false
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    // Contrat avec les extensions (+ :library)
    implementation(project(":xcompat"))

    // Bibliothèques que les extensions appellent directement (mesuré sur les 38 .cs3)
    implementation(libs.jackson.module.kotlin)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.jsoup)
    implementation(libs.rhino)
    implementation("com.google.code.gson:gson:2.11.0")
    implementation(libs.appcompat) // + Fragment, RecyclerView : écrans de réglages des extensions
    implementation(libs.fragment.ktx)
    implementation(libs.material)
    implementation(libs.conscrypt.android) // TLS récent sur les vieux Android (TV, box)
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio) // NewPipeExtractor (dans :library)

    // Interface
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.bundles.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.svg) // logos de chaînes en SVG
    implementation(libs.room.runtime) // favoris, historique, reprise
    implementation(libs.qrcode.kotlin) // QR codes : paiement SebPay, e-mail d'assistance
    implementation(libs.work.runtime.ktx) // signe de vie quotidien, notification de mise à jour
    ksp(libs.room.compiler)
    implementation(libs.newpipeextractor) // YouTube : Docs & Live, Enfants, bandes-annonces

    // Lecteur unique
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.nextlib.media3ext) // Décodeurs FFmpeg (AC3, E-AC3, DTS...)
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile> {
    compilerOptions {
        jvmTarget.set(javaTarget)
        optIn.addAll(
            "com.lagradost.cloudstream3.InternalAPI",
            "com.lagradost.cloudstream3.Prerelease",
        )
    }
}

/** Valeur de local.properties (absent sur la CI). */
fun localProperty(key: String): String? {
    val f = rootProject.file("local.properties")
    if (!f.isFile) return null
    return Properties().apply { f.inputStream().use { load(it) } }.getProperty(key)
}
