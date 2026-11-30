plugins {
    id("com.android.application") version "9.1.1"
}

android {
    namespace = "com.missatv.admin"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.missatv.admin"
        minSdk = 23
        targetSdk = 36
        versionCode = 6
        versionName = "2.4"
    }

    // Même clé que l'application MISSA TV (secrets du dépôt) : les mises à jour de MISSA Admin
    // s'installent par-dessus sans désinstaller. Sans clé (essai local), clé de débogage.
    signingConfigs {
        if (System.getenv("SIGNING_KEY_ALIAS") != null) {
            create("missa") {
                val dir = File(System.getProperty("user.home") + "/work/_temp/keystore/")
                storeFile = dir.listFiles()?.firstOrNull()
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = if (signingConfigs.names.contains("missa")) {
                signingConfigs.getByName("missa")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
}
