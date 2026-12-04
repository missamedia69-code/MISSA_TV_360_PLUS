package com.missax.core

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.app
import java.io.File

/**
 * Contenus MISSA (configuration des extensions, liste des chaînes) : même serveur que
 * MISSA TV 360 PLUS. Ordre : site Cloudflare, puis GitHub (branche main), puis la copie
 * rangée dans l'APK, puis la dernière version téléchargée.
 */
object Content {
    private const val TAG = "MissaXContent"
    const val SITE = "https://missatv.pages.dev/"
    private const val GITHUB = "https://raw.githubusercontent.com/missamedia69-code/MISSA_TV_360_PLUS/main/"

    fun urls(path: String) = listOf(SITE + path, GITHUB + path)

    private fun cacheFile(context: Context, path: String) =
        File(context.filesDir, "contenus/" + path.replace('/', '_'))

    /** Dernière version connue (téléchargée, sinon celle de l'APK), sans réseau. */
    fun cached(context: Context, path: String): String? {
        val file = cacheFile(context, path)
        if (file.isFile) runCatching { return file.readText() }
        return runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()
    }

    /** Version à jour depuis le serveur, ou null si aucun ne répond. [valid] rejette un contenu cassé. */
    suspend fun download(context: Context, path: String, valid: (String) -> Boolean): String? {
        for (url in urls(path)) {
            val text = runCatching {
                // Jeton d'accès (licence) : seulement pour le site MISSA, jamais pour GitHub.
                val token = if (url.startsWith(SITE)) com.missax.core.account.Licence.contentToken(context)
                    ?: run { com.missax.core.account.Licence.refresh(context); com.missax.core.account.Licence.contentToken(context) }
                else null
                // 90 s : la liste des chaînes fait 3 Mo, trop pour 20 s sur une box ou une connexion lente.
                val res = app.get(url, headers = token?.let { mapOf("X-Missa-Token" to it) } ?: emptyMap(), timeout = 90L)
                // 401 : le site protège ses contenus par le jeton de licence (étape 3).
                if (res.isSuccessful) res.text else null.also { Log.w(TAG, "$url : HTTP ${res.code}") }
            }.onFailure { Log.w(TAG, "$url : $it") }.getOrNull() ?: continue
            if (!valid(text)) continue
            runCatching {
                val file = cacheFile(context, path)
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, file.name + ".part")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
            }
            return text
        }
        return null
    }
}
