package com.missax.core.account

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.lagradost.cloudstream3.app
import org.json.JSONObject

/**
 * Annonce du responsable (page /admin/ du site) : maintenance, nouveautés, promotion.
 * Demandée au plus toutes les 3 h, affichée une seule fois (numéro de la dernière annonce vue),
 * jamais pendant une vidéo.
 */
object Announcements {
    private const val PREFS = "missax_announcements"
    private const val CHECK_EVERY_MS = 3L * 60 * 60 * 1000

    data class Announcement(val id: Long, val title: String, val message: String, val link: String?)

    /** Annonce à afficher (l'interface la montre puis appelle [seen]). */
    val pending = mutableStateOf<Announcement?>(null)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Appelé chaque minute par la boucle de licence (fil d'arrière-plan). */
    suspend fun check(ctx: Context) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (now - p.getLong("lastCheck", 0L) in 0 until CHECK_EVERY_MS) return
        p.edit().putLong("lastCheck", now).apply()
        val a = runCatching {
            val o = JSONObject(app.get(Licence.API_BASE + "announcement", timeout = 10L).text).optJSONObject("announcement")
                ?: return@runCatching null
            Announcement(
                o.optLong("id"), o.optString("title"), o.optString("message"),
                o.optString("link").takeIf { it.startsWith("https://") },
            ).takeIf { it.id > 0 && it.title.isNotBlank() }
        }.getOrNull() ?: return
        if (a.id <= p.getLong("seenId", 0L)) return
        pending.value = a
    }

    fun seen(ctx: Context, a: Announcement) {
        prefs(ctx).edit().putLong("seenId", a.id).apply()
        pending.value = null
    }
}
