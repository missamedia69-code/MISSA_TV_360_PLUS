package com.missax.core.plugins

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.app
import android.util.Log
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.missax.core.Content
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

@JsonIgnoreProperties(ignoreUnknown = true)
data class RepoManifest(
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("description") val description: String? = null,
    @JsonProperty("iconUrl") val iconUrl: String? = null,
    @JsonProperty("pluginLists") val pluginLists: List<String> = emptyList(),
)

/** Une extension publiée dans un dépôt (plugins.json). */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SitePlugin(
    @JsonProperty("url") val url: String = "",
    @JsonProperty("status") val status: Int = 1,
    @JsonProperty("version") val version: Int = 0,
    @JsonProperty("name") val name: String = "",
    @JsonProperty("internalName") val internalName: String = "",
    @JsonProperty("fileHash") val fileHash: String? = null,
    @JsonProperty("description") val description: String? = null,
    @JsonProperty("language") val language: String? = null,
    @JsonProperty("tvTypes") val tvTypes: List<String>? = null,
    @JsonProperty("fileSize") val fileSize: Long? = null,
    @JsonProperty("iconUrl") val iconUrl: String? = null,
    @JsonProperty("authors") val authors: List<String>? = null,
)

/** Lecture des dépôts d'extensions (repo.json → plugins.json). */
object Repositories {
    private const val TAG = "MissaXExt"

    private inline fun <reified T : Any> parse(text: String, url: String): T? =
        runCatching { parseJson<T>(text) }.onFailure { Log.w(TAG, "JSON illisible $url : $it") }.getOrNull()

    /** Adresse raw.githubusercontent.com pour les liens github.com/.../blob/... (convertRawGitUrl). */
    fun raw(url: String): String {
        val m = Regex("^https?://github\\.com/([^/]+)/([^/]+)/blob/(.+)$").find(url) ?: return url
        val (user, repo, rest) = m.destructured
        return "https://raw.githubusercontent.com/$user/$repo/$rest"
    }

    /** Copie de secours des fichiers MISSA (site Cloudflare ↔ GitHub). */
    private fun candidates(url: String): List<String> {
        val urls = Content.urls("")
        val site = urls[0]
        val github = urls[1]
        return when {
            url.startsWith(site) -> listOf(url, github + url.removePrefix(site))
            url.startsWith(github) -> listOf(url, site + url.removePrefix(github))
            else -> listOf(raw(url))
        }
    }

    private suspend fun getText(url: String): String? {
        for (candidate in candidates(url)) {
            val text = runCatching {
                val res = app.get(candidate, timeout = 20L)
                if (!res.isSuccessful) Log.w(TAG, "HTTP ${res.code} : $candidate")
                res.takeIf { it.isSuccessful }?.text
            }.onFailure { Log.w(TAG, "$candidate : $it") }.getOrNull()
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    /** En-tête du dépôt (nom, description, listes d'extensions) ; null s'il est illisible. */
    suspend fun manifest(repoUrl: String): RepoManifest? =
        getText(repoUrl)?.let { parse<RepoManifest>(it, repoUrl) }?.takeIf { it.pluginLists.isNotEmpty() }

    /**
     * Adresse saisie → adresse du repo.json (parseRepoUrl) : lien https, lien GitHub (converti
     * en lien brut), cloudstreamrepo://…, ou code court (cutt.ly, « !code » pour py.md).
     */
    suspend fun parseRepoUrl(input: String): String? {
        val text = input.trim()
        val scheme = Regex("^(cloudstreamrepo://)|(https://cs[.]repo/[?]?)")
        return when {
            text.isEmpty() -> null
            text.contains(Regex("^https?://")) -> raw(text)
            text.contains(scheme) -> text.replace(scheme, "").let { if (it.contains(Regex("^https?://"))) raw(it) else "https://$it" }
            text.matches(Regex("^[a-zA-Z0-9!_-]+$")) -> runCatching {
                val (host, code) = if (text.startsWith("!")) "https://py.md/" to text.removePrefix("!") else "https://cutt.ly/" to text
                val res = app.get(host + code, allowRedirects = false, timeout = 20L)
                res.headers["Location"]?.takeIf { !it.startsWith(host + "404") && it.removeSuffix("/") != host.removeSuffix("/") }
            }.getOrNull()
            else -> null
        }
    }

    /** Toutes les extensions publiées par le dépôt [repoUrl]. */
    suspend fun plugins(repoUrl: String): List<SitePlugin> = coroutineScope {
        val manifest = manifest(repoUrl) ?: return@coroutineScope emptyList()
        manifest.pluginLists.map { list ->
            async {
                getText(list)?.let { parse<Array<SitePlugin>>(it, list) }?.toList().orEmpty()
            }
        }.awaitAll().flatten().filter { it.url.isNotBlank() && it.internalName.isNotBlank() }
    }
}
