package com.missax.core.account

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.lagradost.cloudstream3.app
import org.json.JSONObject

/**
 * Messages personnels de l'administrateur à CET appareil (MISSA Admin / page /admin/ du site,
 * d'après le code MISSA-XXXXXX). Boîte de réception relue à l'ouverture puis toutes les 10 min ;
 * l'enveloppe de l'en-tête porte le nombre de messages non lus. Un message ouvert est marqué lu
 * sur le serveur.
 */
object Messages {
    private const val CHECK_EVERY_MS = 10L * 60 * 1000
    private var lastCheck = 0L

    data class Message(val id: Long, val title: String, val body: String, val link: String?, val at: Long, val read: Boolean)

    /** Les 30 derniers messages, du plus récent au plus ancien. */
    val inbox = mutableStateOf<List<Message>>(emptyList())

    val unread: Int get() = inbox.value.count { !it.read }

    /** Appelé chaque minute par la boucle de licence (fil d'arrière-plan). */
    suspend fun check(ctx: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck in 0 until CHECK_EVERY_MS) return
        lastCheck = now
        val id = Licence.deviceId(ctx)
        runCatching {
            val arr = JSONObject(app.get(Licence.API_BASE + "messages?all=1&deviceId=$id", timeout = 10L).text).optJSONArray("messages")
                ?: return
            inbox.value = (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
                Message(
                    o.optLong("id"), o.optString("title"), o.optString("body"),
                    o.optString("link").takeIf { it.startsWith("https://") }, o.optLong("at"), o.optBoolean("read"),
                )
            }.filter { it.id > 0 && it.title.isNotBlank() }
        }
    }

    /** Ouvert : marqué lu tout de suite à l'écran, puis signalé au serveur. */
    suspend fun read(ctx: Context, m: Message) {
        if (m.read) return
        inbox.value = inbox.value.map { if (it.id == m.id) it.copy(read = true) else it }
        runCatching {
            app.post(Licence.API_BASE + "messages/read", json = mapOf("deviceId" to Licence.deviceId(ctx), "id" to m.id), timeout = 10L)
        }
    }
}
