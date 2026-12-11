package com.missax.core.account

import com.lagradost.cloudstream3.app
import com.missax.core.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bannières publicitaires du carrousel (section 23.2), créées dans l'administration web.
 * Cache 5 min ; échec réseau = aucune bannière. Statistiques envoyées en tâche de fond, sans
 * réessai : « view » une fois par bannière et par jour, « click » à chaque clic.
 */
object Promos {
    data class Promo(
        val id: Int,
        val title: String,
        val subtitle: String,
        val cta: String,
        val textInImage: Boolean,
        val action: String,
        val actionValue: String,
        val universes: List<String>,
        val position: Int,
        val image: String,
        val imageMobile: String?,
    )

    private const val CACHE_MS = 5 * 60_000L
    private val _state = MutableStateFlow<List<Promo>>(emptyList())
    val state: StateFlow<List<Promo>> = _state
    private var loadedAt = 0L
    private var loadedKey = ""
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** État de licence pour le ciblage : trial, active, grace ou blocked. */
    private fun licenceState(): String {
        val s = Licence.snapshot.value
        return when (Licence.verdict.value) {
            Licence.Verdict.GRACE -> "grace"
            Licence.Verdict.OPEN -> if (s != null && s.expiresAt > 0L) "active" else "trial"
            else -> "blocked"
        }
    }

    /** Recharge si le cache a plus de 5 min (ou si la langue / l'état ont changé). */
    suspend fun refresh(lang: String) = withContext(Dispatchers.IO) {
        val state = licenceState()
        val key = "$lang|$state"
        val now = System.currentTimeMillis()
        if (key == loadedKey && now - loadedAt < CACHE_MS) return@withContext
        val list = runCatching {
            val res = app.get(Licence.API_BASE + "promos?lang=$lang&state=$state", timeout = 10L)
            if (!res.isSuccessful) return@runCatching emptyList()
            val arr = JSONObject(res.text).optJSONArray("promos") ?: return@runCatching emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val image = o.optString("image").takeIf { it.startsWith("https://") } ?: return@mapNotNull null
                val unis = o.optJSONArray("universes")
                Promo(
                    id = o.optInt("id"),
                    title = o.optString("title"),
                    subtitle = o.optString("subtitle"),
                    cta = o.optString("cta"),
                    textInImage = o.optBoolean("textInImage"),
                    action = o.optString("action", "none"),
                    actionValue = o.optString("actionValue"),
                    universes = if (unis == null) emptyList() else (0 until unis.length()).map { unis.optString(it) },
                    position = o.optInt("position", 1).coerceIn(1, 8),
                    image = image,
                    imageMobile = o.optString("imageMobile").takeIf { it.startsWith("https://") },
                ).takeIf { it.id > 0 }
            }
        }.getOrDefault(emptyList())
        loadedAt = now
        loadedKey = key
        _state.value = list
    }

    /**
     * Au plus 2 bannières, celles cochées « Accueil » d'abord. Les pubs ne passent que sur la
     * bannière de l'Accueil (demande du propriétaire), quels que soient les univers cochés dans
     * l'administration. Sans pub, la bannière montre les contenus mis en avant, comme d'habitude.
     */
    fun forHome(list: List<Promo>): List<Promo> =
        list.sortedByDescending { "home" in it.universes }.take(2)

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** Affichage réel d'au moins 1 s : compté une fois par jour et par bannière. */
    fun viewed(p: Promo) {
        val key = "promo_view_${p.id}"
        val day = today()
        if (Prefs.getString(key) == day) return
        Prefs.putString(key, day)
        send(p.id, "view")
    }

    fun clicked(p: Promo) = send(p.id, "click")

    private fun send(id: Int, kind: String) {
        if (id <= 0) return
        scope.launch {
            runCatching { app.post(Licence.API_BASE + "promo-event", json = mapOf("id" to id, "kind" to kind), timeout = 10L) }
        }
    }
}
