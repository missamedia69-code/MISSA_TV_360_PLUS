package com.lagradost.cloudstream3.ui.settings

import com.lagradost.cloudstream4.viewmodels.isNewerVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissaAppUpdateCheckTest {
    @Test
    fun newerVersionIsOffered() {
        assertTrue(isNewerVersion("v4.9.1", "4.9.0"))
        assertTrue(isNewerVersion("4.10.0", "4.9.9"))
        assertTrue(isNewerVersion("v5.0", "4.9.1"))
        assertTrue(isNewerVersion("v4.9.0.1", "4.9.0"))
    }

    @Test
    fun sameOrOlderVersionIsNeverOffered() {
        assertFalse(isNewerVersion("v4.9.0", "4.9.0"))
        assertFalse(isNewerVersion("v4.9.0", "4.9.1"))
        assertFalse(isNewerVersion("v4.9", "4.9.0"))
        assertFalse(isNewerVersion("MISSA-TV-360-PLUS", "4.9.0"))
        assertFalse(isNewerVersion("", "4.9.0"))
    }

    @Test
    fun checkIsThrottled() {
        val hour = 60L * 60 * 1000
        val now = 100L * 24 * hour
        assertTrue(MissaAppUpdateCheck.isDue(now, 0L, metered = false))
        assertFalse(MissaAppUpdateCheck.isDue(now, now - 5 * hour, metered = false))
        assertTrue(MissaAppUpdateCheck.isDue(now, now - 6 * hour, metered = false))
        assertFalse(MissaAppUpdateCheck.isDue(now, now - 20 * hour, metered = true))
        assertTrue(MissaAppUpdateCheck.isDue(now, now - 24 * hour, metered = true))
        // Horloge reculée : on vérifie plutôt que de rester muet.
        assertTrue(MissaAppUpdateCheck.isDue(now, now + hour, metered = true))
    }

    @Test
    fun siteVersionIsRead() {
        val sha = "a".repeat(64)
        val ok = """{"version":"4.9.1","tag":"v4.9.1","versionCode":83,
            "url":"https://missatv.pages.dev/jeux/app/MISSA-TV-360-PLUS-4.9.1.apk",
            "sha256":"$sha","notes":"## Nouveautés\n- Mise à jour automatique"}"""
        val file = GithubReleases.parseSiteVersion(ok)!!
        assertEquals("4.9.1", file.displayName)
        assertEquals("sha256:$sha", file.digest)
        assertTrue(file.changeLog.contains("Mise à jour automatique"))
        assertTrue(isNewerVersion(file.displayName, "4.9.0"))
        // Adresse hors du site, empreinte absente ou numéro illisible : refusé.
        assertNull(GithubReleases.parseSiteVersion(ok.replace("https://missatv.pages.dev/", "https://example.com/")))
        assertNull(GithubReleases.parseSiteVersion(ok.replace(sha, "")))
        assertNull(GithubReleases.parseSiteVersion(ok.replace("\"4.9.1\",\"tag\"", "\"x\",\"tag\"")))
        assertNull(GithubReleases.parseSiteVersion("pas du json"))
    }

    @Test
    fun updatePicksTheApkOfTheDeviceProcessor() {
        val full = "a".repeat(64)
        val arm64 = "b".repeat(64)
        val v7 = "c".repeat(64)
        val json = """{"version":"4.9.4","tag":"v4.9.4","versionCode":86,
            "url":"https://missatv.pages.dev/jeux/app/MISSA-TV-360-PLUS-4.9.4.apk","sha256":"$full",
            "abis":{
              "arm64-v8a":{"url":"https://missatv.pages.dev/jeux/app/MISSA-TV-360-PLUS-4.9.4-arm64-v8a.apk","sha256":"$arm64"},
              "armeabi-v7a":{"url":"https://missatv.pages.dev/jeux/app/MISSA-TV-360-PLUS-4.9.4-armeabi-v7a.apk","sha256":"$v7"},
              "x86":{"url":"https://example.com/x86.apk","sha256":"$full"}
            }}"""
        // Téléphone 64 bits : l'APK arm64.
        val phone = GithubReleases.parseSiteVersion(json, listOf("arm64-v8a", "armeabi-v7a", "armeabi"))!!
        assertTrue(phone.downloadUrl.endsWith("-arm64-v8a.apk"))
        assertEquals("sha256:$arm64", phone.digest)
        // Box TV en 32 bits : l'APK armeabi-v7a.
        val box = GithubReleases.parseSiteVersion(json, listOf("armeabi-v7a", "armeabi"))!!
        assertTrue(box.downloadUrl.endsWith("-armeabi-v7a.apk"))
        assertEquals("sha256:$v7", box.digest)
        // Processeur Intel : APK x86 refusé (hors du site), donc l'APK complet.
        val intel = GithubReleases.parseSiteVersion(json, listOf("x86"))!!
        assertTrue(intel.downloadUrl.endsWith("-4.9.4.apk"))
        assertEquals("sha256:$full", intel.digest)
        // Processeur inconnu ou fiche sans « abis » : l'APK complet.
        assertTrue(GithubReleases.parseSiteVersion(json, emptyList())!!.downloadUrl.endsWith("-4.9.4.apk"))
    }
}
