// Maven Central rate-limits GitHub Actions (429). Gradle only falls through to the next repository on 404,
// never when rate-limited, so CI tries the GCS mirror of Maven Central first; locally we still try Maven Central
// first and the mirror only as a fallback (some networks cannot reach GCS). pluginManagement is evaluated on
// its own before any other block in settings, so each side checks the CI flag separately.
pluginManagement {
    val gcs = "https://maven-central.storage-download.googleapis.com/maven2/"
    val ci = System.getenv("CI") == "true"
    repositories {
        google()
        if (ci) maven(gcs)
        mavenCentral()
        if (!ci) maven(gcs)
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    val gcs = "https://maven-central.storage-download.googleapis.com/maven2/"
    val ci = System.getenv("CI") == "true"
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        if (ci) maven(gcs)
        mavenCentral()
        if (!ci) maven(gcs)
    }
}
rootProject.name = "Vexia Zovex"
include(":core", ":app")
