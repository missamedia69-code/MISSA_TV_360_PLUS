package com.missax.core.account

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.lagradost.cloudstream3.app
import com.missax.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Coordonnées de l'utilisateur (section 20.3) : WhatsApp ou e-mail, avec consentement, pour que
 * le propriétaire puisse lui écrire. Un contact par appareil côté serveur (`/api/contact`).
 * Hors connexion : la saisie est gardée et envoyée dès que le réseau revient ([flush]).
 */
object Contact {
    data class Country(val iso: String, val dial: String, val name: String, val digits: IntRange)

    val countries = listOf(
        Country("CM", "237", "Cameroun", 9..9),
        Country("CI", "225", "Côte d'Ivoire", 10..10),
        Country("SN", "221", "Sénégal", 9..9),
        Country("GA", "241", "Gabon", 7..8),
        Country("CG", "242", "Congo", 9..9),
        Country("CD", "243", "RD Congo", 9..9),
        Country("BJ", "229", "Bénin", 8..10),
        Country("TG", "228", "Togo", 8..8),
        Country("BF", "226", "Burkina Faso", 8..8),
        Country("ML", "223", "Mali", 8..8),
        Country("NE", "227", "Niger", 8..8),
        Country("TD", "235", "Tchad", 8..8),
        Country("CF", "236", "Centrafrique", 8..8),
        Country("GN", "224", "Guinée", 9..9),
        Country("GQ", "240", "Guinée équatoriale", 9..9),
        Country("MG", "261", "Madagascar", 9..9),
        Country("BI", "257", "Burundi", 8..8),
        Country("RW", "250", "Rwanda", 9..9),
        Country("MA", "212", "Maroc", 9..9),
        Country("DZ", "213", "Algérie", 9..9),
        Country("TN", "216", "Tunisie", 8..8),
        Country("NG", "234", "Nigeria", 10..10),
        Country("GH", "233", "Ghana", 9..9),
        Country("FR", "33", "France", 9..9),
        Country("BE", "32", "Belgique", 8..9),
        Country("CH", "41", "Suisse", 9..9),
        Country("CA", "1", "Canada", 10..10),
        Country("US", "1", "États-Unis", 10..10),
    )

    /** Pays proposé d'abord : celui de l'appareil (carte SIM, fuseau horaire, langue), sinon la France. */
    fun defaultCountry(context: android.content.Context): Country {
        val sim = runCatching {
            (context.getSystemService(android.content.Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager)?.simCountryIso
        }.getOrNull()
        val zone = if (android.os.Build.VERSION.SDK_INT >= 24) runCatching {
            android.icu.util.TimeZone.getRegion(java.util.TimeZone.getDefault().id)
        }.getOrNull() else null
        return listOf(sim, zone, java.util.Locale.getDefault().country, "FR").firstNotNullOf { iso ->
            countries.firstOrNull { it.iso.equals(iso, true) }
        }
    }

    /** Une lecture a déjà démarré sur cet appareil. */
    private const val WATCHED = "watched_once"
    fun noteWatched() { if (!Prefs.getBoolean(WATCHED)) Prefs.putBoolean(WATCHED, true) }

    private const val DAY = 24 * 60 * 60_000L

    /** Coordonnées enregistrées sur cet appareil (affichage dans Paramètres), sinon null. */
    val saved = mutableStateOf(Prefs.getString("contact_saved"))

    /** WhatsApp : chiffres seulement, longueur du pays (un 0 national en tête est retiré). */
    fun phone(country: Country, number: String): String? {
        val d = number.filter { it.isDigit() }.let { if (it.length == country.digits.last + 1 && it.startsWith("0")) it.drop(1) else it }
        return if (d.length in country.digits) "+" + country.dial + d else null
    }

    private val EMAIL = Regex("^[^\\s@]{1,64}@[^\\s@]{1,190}\\.[A-Za-z]{2,24}$")
    fun email(text: String): String? = text.trim().lowercase().takeIf { EMAIL.matches(it) && it.length <= 254 }

    enum class Result { OK, LATER, INVALID, TOO_MANY }

    /**
     * Envoie (ou garde pour plus tard si le réseau manque). [value] est déjà vérifié.
     * LATER = pas de réseau : la saisie est gardée et partira toute seule.
     */
    suspend fun save(ctx: Context, type: String, value: String, country: String?, lang: String): Result {
        val body = JSONObject().put("deviceId", Licence.deviceId(ctx)).put("type", type).put("value", value)
            .put("country", country ?: "").put("lang", lang).put("consent", true)
        Prefs.putString("contact_pending", body.toString())
        return when (send(body)) {
            200 -> { Prefs.putString("contact_pending", null); done(type, value); Result.OK }
            400 -> { Prefs.putString("contact_pending", null); Result.INVALID }
            429 -> { Prefs.putString("contact_pending", null); Result.TOO_MANY }
            else -> { done(type, value); Result.LATER }
        }
    }

    private suspend fun send(body: JSONObject): Int = withContext(Dispatchers.IO) {
        runCatching {
            @Suppress("UNCHECKED_CAST")
            val map = body.keys().asSequence().associateWith { body.get(it) } as Map<String, Any>
            app.post(Licence.API_BASE + "contact", json = map, timeout = 15L).code
        }.getOrDefault(0)
    }

    /** Envoi en attente (saisi hors connexion) : appelé au démarrage et par la boucle de licence. */
    suspend fun flush() {
        val text = Prefs.getString("contact_pending") ?: return
        val code = send(JSONObject(text))
        if (code in 200..499 && code != 404) Prefs.putString("contact_pending", null)
    }

    /** Écran TV avec QR code : le serveur a-t-il reçu les coordonnées saisies sur le téléphone ? */
    suspend fun receivedFromPhone(ctx: Context): String? = withContext(Dispatchers.IO) {
        runCatching {
            val res = app.get(Licence.API_BASE + "contact?deviceId=" + Licence.deviceId(ctx), timeout = 10L)
            if (!res.isSuccessful) return@runCatching null
            val o = JSONObject(res.text)
            if (o.optBoolean("saved")) o.optString("type", "whatsapp") else null
        }.getOrNull()
    }

    /** Droit de retrait : Paramètres → Compte → Mes coordonnées → Supprimer. */
    suspend fun delete(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val ok = runCatching {
            app.post(Licence.API_BASE + "contact/delete", json = mapOf("deviceId" to Licence.deviceId(ctx)), timeout = 15L).isSuccessful
        }.getOrDefault(false)
        if (ok) {
            Prefs.putString("contact_saved", null); Prefs.putString("contact_pending", null); saved.value = null
        }
        ok
    }

    fun done(type: String, value: String) {
        val label = (if (type == "email") "E-mail · " else "WhatsApp · ") + value
        Prefs.putString("contact_saved", label)
        saved.value = label
        Prefs.putBoolean("contact_done", true)
    }

    /** « Plus tard » : redemandé au plus 2 fois (3 jours puis 7 jours après), puis plus jamais. */
    fun later() {
        val n = Prefs.getString("contact_later")?.toIntOrNull() ?: 0
        Prefs.putString("contact_later", (n + 1).toString())
        Prefs.putString("contact_next", (System.currentTimeMillis() + if (n == 0) 3 * DAY else 7 * DAY).toString())
        if (n + 1 > 2) Prefs.putBoolean("contact_done", true)
    }

    /** Faut-il montrer l'écran « Restons en contact » à cette ouverture ? */
    fun shouldAsk(): Boolean {
        // Jamais avant une première lecture : au premier lancement, l'accueil d'abord.
        if (!Prefs.getBoolean(WATCHED)) return false
        if (Prefs.getBoolean("contact_done") || saved.value != null) return false
        val next = Prefs.getString("contact_next")?.toLongOrNull() ?: 0L
        return System.currentTimeMillis() >= next
    }
}
