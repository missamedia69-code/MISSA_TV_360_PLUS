package com.missax.core.account

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.lagradost.cloudstream3.app
import org.json.JSONObject

/**
 * Message personnel de l'administrateur à CET appareil (MISSA Admin / page /admin/ du site,
 * d'après le code MISSA-XXXXXX). Demandé à l'ouverture puis toutes les 10 min, affiché une
 * seule fois (jamais pendant une vidéo), puis marqué lu sur le serveur.
 */
object Messages {
    private const val CHECK_EVERY_MS = 10L * 60 * 1000
    private var lastCheck = 0L

    data class Message(val id: Long, val title: String, val body: String, val link: String?, val at: Long)

    val pending = mutableStateOf<Message?>(null)

    /** Appelé chaque minute par la boucle de licence (fil d'arrière-plan). */
    suspend fun check(ctx: Context) {
        val now = System.currentTimeMillis()
        if (pending.value != null || now - lastCheck in 0 until CHECK_EVERY_MS) return
        lastCheck = now
        val id = Licence.deviceId(ctx)
        pending.value = runCatching {
            val arr = JSONObject(app.get(Licence.API_BASE + "messages?deviceId=$id", timeout = 10L).text).optJSONArray("messages")
                ?: return@runCatching null
            (0 until arr.length()).asSequence().map { arr.getJSONObject(it) }.map { o ->
                Message(
                    o.optLong("id"), o.optString("title"), o.optString("body"),
                    o.optString("link").takeIf { it.startsWith("https://") }, o.optLong("at"),
                )
            }.firstOrNull { it.id > 0 && it.title.isNotBlank() }
        }.getOrNull()
    }

    /** Lu : retiré de l'écran tout de suite, puis signalé au serveur. */
    suspend fun read(ctx: Context, m: Message) {
        pending.value = null
        lastCheck = 0L // le message suivant éventuel arrive au tour d'après
        runCatching {
            app.post(Licence.API_BASE + "messages/read", json = mapOf("deviceId" to Licence.deviceId(ctx), "id" to m.id), timeout = 10L)
        }
    }
}
