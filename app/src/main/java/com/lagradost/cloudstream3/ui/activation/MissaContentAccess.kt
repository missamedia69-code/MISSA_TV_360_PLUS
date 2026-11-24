package com.lagradost.cloudstream3.ui.activation

import android.content.Context
import android.os.Looper
import com.lagradost.cloudstream3.CloudStreamApp
import kotlinx.coroutines.runBlocking
import java.net.HttpURLConnection
import java.net.URL

/**
 * Ajoute le jeton d'accès aux demandes de contenus protégés du site MISSA TV : liste des
 * chaînes, configuration des extensions, catalogue et fichiers des jeux (voir
 * cloudflare/lib/gate.js côté serveur).
 *
 * Le jeton est remis par le serveur avec l'état de l'essai / de l'abonnement ([MissaLicence]),
 * seulement si l'appli est utilisable. Il est valable 12 h ; s'il manque ou expire, il est
 * redemandé ici (au plus une fois par minute), jamais depuis le fil de l'interface.
 */
object MissaContentAccess {
    private const val HEADER = "X-Missa-Token"
    private const val SITE_HOST = "missatv.pages.dev"

    @Volatile
    private var lastRefresh = 0L

    /** Vrai pour les adresses du site MISSA TV (les autres ne reçoivent jamais le jeton). */
    fun isMissaUrl(url: String): Boolean =
        runCatching { URL(url).host.equals(SITE_HOST, ignoreCase = true) }.getOrDefault(false)

    /** Ajoute l'en-tête du jeton à [conn] si elle vise le site MISSA TV. */
    fun authorize(conn: HttpURLConnection, context: Context? = CloudStreamApp.context) {
        if (!isMissaUrl(conn.url.toString())) return
        val ctx = context?.applicationContext ?: return
        token(ctx)?.let { conn.setRequestProperty(HEADER, it) }
    }

    private fun token(ctx: Context): String? {
        MissaLicence.contentToken(ctx)?.let { return it }
        // Pas de réseau sur le fil de l'interface : on envoie la demande sans jeton.
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val now = System.currentTimeMillis()
        if (now - lastRefresh < 60_000) return null
        lastRefresh = now
        runCatching { runBlocking { MissaLicence.refresh(ctx) } }
        return MissaLicence.contentToken(ctx)
    }
}
