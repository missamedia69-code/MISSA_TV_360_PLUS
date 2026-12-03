import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * MISSA X TV — contrat avec les extensions.
 *
 * Les extensions (.cs3) sont compilées contre l'application CloudStream : en plus du module
 * :library, elles appellent une quinzaine de classes qui vivaient dans l'application
 * (CloudStreamApp, CommonActivity, plugins.Plugin, DataStore, CloudflareKiller...).
 * Ce module les recrée avec les mêmes paquets, noms et signatures, sans aucune interface
 * graphique. Tout le reste de MISSA X TV vit dans com.missax.* et peut être optimisé par R8.
 */
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

val javaTarget = JvmTarget.fromTarget(libs.versions.jvmTarget.get())

android {
    namespace = "com.missax.xcompat"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(javaTarget.target)
        targetCompatibility = JavaVersion.toVersion(javaTarget.target)
    }
}

dependencies {
    api(project(":library"))
    api(libs.nicehttp)
    api(libs.core.ktx)
    implementation(libs.annotation)
    implementation(libs.jackson.module.kotlin)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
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
