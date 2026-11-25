// Petite application « MISSA Admin » : ouvre la page d'administration du site en plein écran.
// Projet Gradle indépendant de l'application principale (construit par admin-app.yml).
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "missa-admin"
