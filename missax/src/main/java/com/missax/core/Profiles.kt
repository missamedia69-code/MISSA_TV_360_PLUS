package com.missax.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.missax.core.db.Library
import com.missax.core.live.Channels
import org.json.JSONArray
import org.json.JSONObject

/** Un profil (cahier des charges, section 11). */
data class Profile(
    val id: Int,
    val name: String,
    val avatar: String,
    val color: Long,
    /** PIN facultatif pour ouvrir ce profil. */
    val pin: String? = null,
    /** Profil Enfant : ne voit que l'univers Enfants, n'en sort qu'avec le PIN parental. */
    val kids: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("n", name).put("a", avatar).put("c", color)
        .put("p", pin ?: JSONObject.NULL).put("k", kids)

    companion object {
        fun fromJson(o: JSONObject) = Profile(
            o.getInt("id"), o.getString("n"), o.optString("a", "🙂"), o.optLong("c", 0xFF2D6CDF),
            o.optString("p").takeIf { it.length == 4 && it != "null" }, o.optBoolean("k"),
        )
    }
}

/** Profils, profil en cours et contrôle parental. */
object Profiles {
    const val MAX = 6
    val avatars = listOf("🙂", "😎", "🦁", "🐼", "🦊", "🐯", "🐸", "🦄", "🚀", "⚽", "🎮", "🎧", "👑", "🌟")
    val colors = listOf(0xFF2D6CDF, 0xFFE53935, 0xFF2FD37A, 0xFFF5BB00, 0xFF8E44AD, 0xFFFF7A00, 0xFF00ACC1, 0xFF6D4C41)

    var list by mutableStateOf<List<Profile>>(emptyList())
        private set
    var current by mutableStateOf(Profile(0, "Moi", "🙂", 0xFF2D6CDF))
        private set
    /** Écran « Qui regarde ? » affiché. */
    var choosing by mutableStateOf(false)

    val kidsMode: Boolean get() = current.kids

    /** PIN parental (4 chiffres) : sortir du profil Enfant, ouvrir les Paramètres en profil Enfant. */
    var parentalPin: String?
        get() = Prefs.getString("parental_pin")?.takeIf { it.length == 4 }
        set(v) = Prefs.putString("parental_pin", v)

    /** « Ne pas demander le profil au démarrage ». */
    var noAsk: Boolean
        get() = Prefs.getBoolean("profile_no_ask")
        set(v) = Prefs.putBoolean("profile_no_ask", v)

    fun init() {
        val saved = runCatching {
            val arr = JSONArray(Prefs.getString("profiles") ?: "[]")
            (0 until arr.length()).map { Profile.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        list = saved.ifEmpty { listOf(current) }
        val id = Prefs.getString("profile_current")?.toIntOrNull() ?: 0
        current = list.firstOrNull { it.id == id } ?: list.first()
        // Un profil Enfant reste ouvert au redémarrage : on ne lui propose pas d'en changer.
        choosing = list.size > 1 && !noAsk && !current.kids
    }

    private fun save() = Prefs.putString("profiles", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())

    /** Clé de réglage propre au profil en cours (favoris TV, chaînes récentes...). */
    fun key(name: String) = if (current.id == 0) name else "p${current.id}_$name"

    fun select(p: Profile) {
        current = p
        Prefs.putString("profile_current", p.id.toString())
        Library.open(p.id)
        Channels.reload()
        choosing = false
    }

    fun upsert(p: Profile): Profile {
        val profile = if (p.id < 0) p.copy(id = (list.maxOfOrNull { it.id } ?: 0) + 1) else p
        list = if (list.any { it.id == profile.id }) list.map { if (it.id == profile.id) profile else it } else list + profile
        save()
        if (profile.id == current.id) current = profile
        return profile
    }

    fun delete(p: Profile) {
        if (list.size <= 1) return
        list = list.filter { it.id != p.id }
        save()
        Library.delete(p.id)
        if (current.id == p.id) select(list.first())
    }
}
