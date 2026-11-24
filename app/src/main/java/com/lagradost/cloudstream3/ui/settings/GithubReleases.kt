package com.lagradost.cloudstream3.ui.settings

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream4.viewmodels.GithubFile
import com.lagradost.cloudstream4.viewmodels.GithubRepository
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.FileNotFoundException

object GithubReleases : GithubRepository {
    @Serializable
    private data class GithubAsset(
        @JsonProperty("name") @SerialName("name") val name: String,
        @JsonProperty("size") @SerialName("size") val size: Int, // Size in bytes
        @JsonProperty("browser_download_url") @SerialName("browser_download_url") val browserDownloadUrl: String,
        @JsonProperty("content_type") @SerialName("content_type") val contentType: String, // application/vnd.android.package-archive
        @JsonProperty("digest") @SerialName("digest") val digest: String? = null, // sha256:..., may be null
    )

    @Serializable
    private data class GithubRelease(
        @JsonProperty("tag_name") @SerialName("tag_name") val tagName: String, // Version code
        @JsonProperty("body") @SerialName("body") val body: String, // Description
        @JsonProperty("assets") @SerialName("assets") val assets: List<GithubAsset>,
        @JsonProperty("target_commitish") @SerialName("target_commitish") val targetCommitish: String, // Branch
        @JsonProperty("prerelease") @SerialName("prerelease") val prerelease: Boolean,
        @JsonProperty("node_id") @SerialName("node_id") val nodeId: String,
        @JsonProperty("created_at") @SerialName("created_at") val createdAt: String, // YYYY-MM-DDTHH:MM:SSZ
    )

    @Serializable
    private data class GithubObject(
        @JsonProperty("sha") @SerialName("sha") val sha: String, // SHA-256 hash
        //@JsonProperty("type") @SerialName("type") val type: String,
        ///@JsonProperty("url") @SerialName("url") val url: String,
    )

    @Serializable
    private data class GithubTag(
        //@JsonProperty("node_id") @SerialName("node_id") val nodeId: String,
        @JsonProperty("object") @SerialName("object") val githubObject: GithubObject,
    )

    const val APK_USERNAME = "missamedia69-code"
    const val APK_REPOSITORY = "MISSA_TV_360_PLUS"
    const val APK_PRERELEASE = "pre-release"
    const val APK_CONTENT_TYPE = "application/vnd.android.package-archive"

    private val defaultHeaders = mapOf("Accept" to "application/vnd.github.v3+json")

    @Throws
    override suspend fun getSha(
        userName: String,
        repository: String,
        tag: String,
    ): String {
        return app.get(
            url = "https://api.github.com/repos/$userName/$repository/git/ref/tags/$tag",
            headers = defaultHeaders
        ).parsed<GithubTag>().githubObject.sha
    }

    /** Dernière version publiée, servie par le site (fiche écrite par release.yml). */
    const val SITE_VERSION_URL = "https://missatv.pages.dev/api/version"

    /**
     * Fiche /api/version du site → [GithubFile]. Null si elle est incomplète : l'adresse doit
     * être en HTTPS sur le site, l'empreinte SHA-256 présente (vérifiée après téléchargement).
     */
    internal fun parseSiteVersion(
        text: String,
        supportedAbis: List<String> = emptyList(),
    ): GithubFile? {
        val o = runCatching { org.json.JSONObject(text) }.getOrNull() ?: return null
        val version = o.optString("version").trim()
        var url = o.optString("url").trim()
        var sha = o.optString("sha256").trim().lowercase()
        if (!Regex("""\d+(\.\d+)*""").matches(version)) return null
        if (!url.startsWith("https://missatv.pages.dev/")) return null
        if (!Regex("[0-9a-f]{64}").matches(sha)) return null
        // APK propre au processeur de l'appareil (plus léger), s'il est publié : le premier
        // de la liste d'Android qui existe. Sinon l'APK complet, qui marche partout.
        pickAbiApk(o.optJSONObject("abis"), supportedAbis)?.let { (abiUrl, abiSha) ->
            url = abiUrl
            sha = abiSha
        }
        val tag = o.optString("tag").ifBlank { "v$version" }
        return GithubFile(
            digest = "sha256:$sha",
            downloadUrl = url,
            displayName = version,
            changeLog = o.optString("notes"),
            tagName = tag,
            // Sert à « Ignorer cette version » : propre à chaque version.
            nodeId = "site-$tag-${o.optLong("versionCode")}",
        )
    }

    private fun pickAbiApk(abis: org.json.JSONObject?, supportedAbis: List<String>): Pair<String, String>? {
        if (abis == null) return null
        for (abi in supportedAbis) {
            val a = abis.optJSONObject(abi) ?: continue
            val u = a.optString("url").trim()
            val h = a.optString("sha256").trim().lowercase()
            if (u.startsWith("https://missatv.pages.dev/") && u.endsWith(".apk") &&
                Regex("[0-9a-f]{64}").matches(h)
            ) return u to h
        }
        return null
    }

    /** Processeurs de l'appareil, du préféré au moins bon (ex. arm64-v8a, armeabi-v7a). */
    private fun deviceAbis(): List<String> =
        runCatching { android.os.Build.SUPPORTED_ABIS?.toList() }.getOrNull().orEmpty()

    @Throws
    override suspend fun getRelease(
        userName: String,
        repository: String,
        prerelease: Boolean,
        prereleaseTag: String,
        contentType: String,
    ): GithubFile {
        // Version publiée : le site d'abord (le dépôt GitHub peut être privé), GitHub en secours.
        if (!prerelease) {
            runCatching { parseSiteVersion(app.get(SITE_VERSION_URL, timeout = 15L).text, deviceAbis()) }
                .getOrNull()?.let { return it }
        }
        val latestReleaseUrl = if (prerelease) {
            // Find the release object
            // https://docs.github.com/en/rest/releases/releases?apiVersion=2026-03-10#get-a-release-by-tag-name
            "https://api.github.com/repos/$userName/$repository/releases/tags/$prereleaseTag"
        } else {
            // Just get the latest release
            // https://docs.github.com/en/rest/releases/releases?apiVersion=2026-03-10#get-the-latest-release
            // The latest release is the most recent non-prerelease, non-draft release, sorted by the created_at attribute
            "https://api.github.com/repos/$userName/$repository/releases/latest"
        }

        val latestRelease = app.get(
            url = latestReleaseUrl,
            headers = defaultHeaders
        ).parsed<GithubRelease>()

        // Find the first correct asset, given that we might have other binaries we release in the same version
        val foundAsset = latestRelease.assets.firstOrNull { asset ->
            asset.contentType == contentType
        }

        if (foundAsset == null) {
            throw FileNotFoundException()
        }

        return GithubFile(
            digest = foundAsset.digest,
            downloadUrl = foundAsset.browserDownloadUrl,
            // Le fichier s'appelle toujours MISSA-TV-360-PLUS.apk (lien fixe du site) : le
            // numéro de version vient de l'étiquette (v4.9.1 → 4.9.1).
            displayName = if (prerelease) {
                foundAsset.name.substringBeforeLast(".")
            } else {
                latestRelease.tagName.removePrefix("v")
            },
            // Dans l'application, seules les nouveautés : pas les consignes d'installation.
            changeLog = latestRelease.body.substringBefore("## Installer").trim()
                .ifBlank { latestRelease.body },
            tagName = latestRelease.tagName,
            nodeId = latestRelease.nodeId
        )
    }
}