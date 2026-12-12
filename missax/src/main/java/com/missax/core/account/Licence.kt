package com.missax.core.account

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import com.lagradost.cloudstream3.app
import com.missax.BuildConfig
import com.missax.core.security.DeviceKey
import com.missax.core.security.LicenceVerifier
import com.missax.core.security.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/**
 * Essai de 12 h (durée fixée par le serveur : trialEndsAt) et abonnement SebPay : même serveur et même logique que MISSA TV 360 PLUS
 * (ui/activation/MissaLicence.kt). Le serveur décide ; l'appli garde sa dernière réponse pour
 * fonctionner 3 jours hors connexion. Tant que le serveur n'a jamais répondu « enforced »,
 * rien n'est bloqué.
 *
 * MISSA X TV est signée avec la même clé que MISSA TV 360 PLUS : sur Android 8+, l'ANDROID_ID
 * (qui dépend de la clé) est le même, donc l'appareil garde son code MISSA et son abonnement. Si le serveur répond `retired`
 * (appareil apparu avant l'arrêt de MISSA TV 360 PLUS), écran de blocage avec son message.
 */
object Licence {
    private const val TAG = "MissaXLicence"
    const val API_BASE = "https://missatv.pages.dev/api/"
    const val SITE_ACTIVATE = "missatv.pages.dev/activer"

    private const val PREFS = "missax_licence"
    private const val HOUR = 60L * 60 * 1000
    private const val OFFLINE_MS = 3 * 24 * HOUR
    private const val REFRESH_MS = 15L * 60 * 1000

    /**
     * Version annoncée au serveur : « X-0.1.0 ». Le préfixe distingue MISSA X TV dans
     * l'administration, et évite que le serveur la prenne pour une très vieille MISSA TV 360
     * PLUS (version < 4.9.3 : bloquée quand la protection des contenus est active).
     */
    val version: String get() = "X-" + BuildConfig.VERSION_NAME

    enum class Verdict(val blocked: Boolean) { OPEN(false), GRACE(false), BLOCKED_PAY(true), BLOCKED_OFFLINE(true), BANNED(true), RETIRED(true) }

    data class Snapshot(
        val enforced: Boolean,
        val state: String,
        val code: String,
        val trialEndsAt: Long,
        val expiresAt: Long,
        val graceEndsAt: Long,
        val payUrl: String,
        val serverOffset: Long,
        val lastOk: Long,
        /** Appareil de l'ancienne appli (arrêt définitif) : bloqué avec [message]. */
        val retired: Boolean = false,
        val message: String = "",
    )

    /** État lu par l'interface (écran de blocage, Mon abonnement). */
    val verdict = mutableStateOf(Verdict.OPEN)
    val snapshot = mutableStateOf<Snapshot?>(null)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        snapshot.value = readSnapshot(ctx)
        verdict.value = computeVerdict(ctx)
    }

    /** Empreinte de l'appareil (ANDROID_ID haché ; l'ID brut ne quitte jamais l'appareil). */
    @SuppressLint("HardwareIds")
    fun deviceId(ctx: Context): String {
        val androidId = runCatching { Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) }
            .getOrNull()?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
        val base = androidId ?: prefs(ctx).getString("fallback_id", null)
            ?: UUID.randomUUID().toString().also { prefs(ctx).edit().putString("fallback_id", it).apply() }
        val digest = MessageDigest.getInstance("SHA-256").digest("missatv:$base".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun model() = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80)

    private fun readSnapshot(ctx: Context): Snapshot? {
        if (LicenceVerifier.enabled) return readSigned(ctx)
        val p = prefs(ctx)
        if (!p.contains("lastOk")) return null
        return Snapshot(
            enforced = p.getBoolean("enforced", false),
            state = p.getString("state", "") ?: "",
            code = p.getString("code", "") ?: "",
            trialEndsAt = p.getLong("trialEndsAt", 0),
            expiresAt = p.getLong("expiresAt", 0),
            graceEndsAt = p.getLong("graceEndsAt", 0),
            payUrl = p.getString("payUrl", "") ?: "",
            serverOffset = p.getLong("serverOffset", 0),
            lastOk = p.getLong("lastOk", 0),
            retired = p.getBoolean("retired", false),
            message = p.getString("message", "") ?: "",
        )
    }

    /**
     * Licence signée par le serveur, rangée dans le coffre chiffré : chaque lecture revérifie la
     * signature et l'appareil. Fichier retouché, copié d'un autre appareil ou fabriqué : ignoré.
     */
    private fun readSigned(ctx: Context): Snapshot? {
        val box = SecureStore.open(prefs(ctx).getString("signed", null))?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val j = LicenceVerifier.verify(box.optString("licence"), box.optString("sig"), deviceId(ctx)) ?: return null
        return Snapshot(
            enforced = j.optBoolean("enforced", false),
            state = j.optString("state"),
            code = j.optString("code"),
            trialEndsAt = j.optLong("trialEndsAt"),
            expiresAt = j.optLong("expiresAt"),
            graceEndsAt = j.optLong("graceEndsAt"),
            payUrl = box.optString("payUrl"),
            serverOffset = box.optLong("serverOffset"),
            lastOk = box.optLong("lastOk"),
            retired = j.optBoolean("retired", false),
            message = box.optString("message"),
        )
    }

    fun computeVerdict(ctx: Context, now: Long = System.currentTimeMillis()): Verdict {
        val s = readSnapshot(ctx) ?: return Verdict.OPEN
        if (s.retired) return Verdict.RETIRED
        if (s.state == "banned") return Verdict.BANNED
        if (!s.enforced) return Verdict.OPEN
        // Trop longtemps sans vérification, ou horloge reculée : il faut se reconnecter.
        if (now - s.lastOk > OFFLINE_MS || now < s.lastOk - HOUR) return Verdict.BLOCKED_OFFLINE
        val serverNow = now + s.serverOffset
        return when {
            s.expiresAt > serverNow -> Verdict.OPEN
            s.graceEndsAt > serverNow -> Verdict.GRACE
            s.expiresAt == 0L && s.trialEndsAt > serverNow -> Verdict.OPEN
            else -> Verdict.BLOCKED_PAY
        }
    }

    /** Recalcule l'état (sans réseau) et le publie pour l'interface. */
    fun update(ctx: Context): Verdict {
        snapshot.value = readSnapshot(ctx)
        return computeVerdict(ctx).also { verdict.value = it }
    }

    /** Jeton d'accès aux contenus du site encore valable au moins 5 min, ou null. */
    fun contentToken(ctx: Context, now: Long = System.currentTimeMillis()): String? {
        val p = prefs(ctx)
        val token = (SecureStore.open(p.getString("contentTokenS", null)) ?: p.getString("contentToken", null))
            ?.takeIf { it.isNotBlank() } ?: return null
        return token.takeIf { p.getLong("contentTokenExpiresAt", 0) - now > 5 * 60_000 }
    }

    fun shouldRefresh(ctx: Context, now: Long = System.currentTimeMillis()): Boolean {
        val lastTry = prefs(ctx).getLong("lastTry", 0)
        if (now - lastTry > REFRESH_MS || now < lastTry) return true
        // Jeton de contenu (12 h) renouvelé 30 min avant son expiration : jamais de 401.
        val p = prefs(ctx)
        if ((p.contains("contentTokenS") || p.contains("contentToken")) && p.getLong("contentTokenExpiresAt", 0) - now < 30 * 60_000 && now - lastTry > 60_000) return true
        val s = readSnapshot(ctx) ?: return true
        val serverNow = now + s.serverOffset
        val next = listOf(s.trialEndsAt, s.expiresAt, s.graceEndsAt).filter { it > serverNow }.minOrNull()
        return next != null && next - serverNow < REFRESH_MS && now - lastTry > 60_000
    }

    /** Demande l'état au serveur et le garde. Faux si le serveur n'a pas répondu. */
    suspend fun refresh(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val p = prefs(ctx)
        p.edit().putLong("lastTry", System.currentTimeMillis()).apply()
        try {
            val id = deviceId(ctx)
            val nonce = DeviceKey.nonce()
            val sent = System.currentTimeMillis()
            val res = app.post(
                API_BASE + "licence",
                json = mapOf<String, Any>(
                    "deviceId" to id,
                    "model" to model(),
                    "version" to version,
                    "android" to (Build.VERSION.RELEASE ?: ""),
                ) + DeviceKey.proof(ctx, id, nonce),
                timeout = 15L,
            )
            if (!res.isSuccessful) {
                Log.w(TAG, "Licence refusée : ${res.code} ${res.text.take(80)}")
                return@withContext false
            }
            val j = JSONObject(res.text)
            val received = System.currentTimeMillis()
            val serverTime = j.optLong("serverTime", received)
            if (LicenceVerifier.enabled) {
                // Seul le contenu signé décide ; réponse non signée ou retouchée : ignorée
                // (comme une absence de réseau, la dernière licence valable reste en vigueur).
                val signed = LicenceVerifier.verify(j.optString("licence"), j.optString("licenceSig"), id, nonce)
                if (signed == null) {
                    Log.w(TAG, "Licence non signée ou invalide : ignorée")
                    return@withContext false
                }
                val box = JSONObject()
                    .put("licence", j.optString("licence"))
                    .put("sig", j.optString("licenceSig"))
                    .put("payUrl", j.optString("payUrl"))
                    .put("message", j.optString("message").take(500))
                    .put("serverOffset", signed.optLong("serverTime", serverTime) - (sent + received) / 2)
                    .put("lastOk", received)
                p.edit().putString("signed", SecureStore.seal(box.toString())).apply()
            }
            p.edit().apply {
                putBoolean("enforced", j.optBoolean("enforced", false))
                putString("state", j.optString("state"))
                putString("code", j.optString("code"))
                putLong("trialEndsAt", j.optLong("trialEndsAt"))
                putLong("expiresAt", j.optLong("expiresAt"))
                putLong("graceEndsAt", j.optLong("graceEndsAt"))
                putString("payUrl", j.optString("payUrl"))
                j.optJSONArray("plans")?.let { putString("plans", it.toString()) }
                putLong("serverOffset", serverTime - (sent + received) / 2)
                putLong("lastOk", received)
                putBoolean("retired", j.optBoolean("retired", false))
                putString("message", j.optString("message").take(500))
                val token = j.optString("contentToken")
                remove("contentToken") // ancien emplacement, en clair
                if (token.isNotBlank()) {
                    putString("contentTokenS", SecureStore.seal(token))
                    putLong("contentTokenExpiresAt", j.optLong("contentTokenExpiresAt"))
                } else {
                    remove("contentTokenS")
                    remove("contentTokenExpiresAt")
                }
            }.apply()
            withContext(Dispatchers.Main) { update(ctx) }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Licence : ${e.javaClass.simpleName}")
            false
        }
    }

    data class Plan(val id: String, val amount: Int, val currency: String, val days: Int)

    /** Formules du dernier contact (prix fixés par le serveur), sinon les formules habituelles. */
    fun plans(ctx: Context): List<Plan> {
        val parsed = prefs(ctx).getString("plans", null)?.let { text ->
            runCatching {
                val arr = JSONArray(text)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id")
                    if (!Regex("^(m[1-9]|year)$").matches(id)) return@mapNotNull null
                    Plan(id, o.optInt("amount"), o.optString("currency", "XAF"), o.optInt("days"))
                }
            }.getOrNull()
        }
        return parsed?.takeIf { it.isNotEmpty() } ?: listOf(
            Plan("m1", 1000, "XAF", 30), Plan("m3", 3000, "XAF", 90),
            Plan("m6", 6000, "XAF", 180), Plan("year", 10000, "XAF", 365),
        )
    }

    /** Page Activer qui lance le paiement de [planId] pour CET appareil (QR code). */
    fun payUrlFor(ctx: Context, planId: String): String? {
        val base = readSnapshot(ctx)?.payUrl?.takeIf { it.startsWith("https://") } ?: return null
        return base + (if (base.contains('?')) "&" else "?") + "plan=" + planId
    }

    /** Crée le paiement chez le prestataire (téléphone : page ouverte directement). */
    suspend fun createPayment(ctx: Context, planId: String): String? = withContext(Dispatchers.IO) {
        val code = readSnapshot(ctx)?.code?.takeIf { it.isNotBlank() } ?: return@withContext null
        runCatching {
            val res = app.post(API_BASE + "pay", json = mapOf("code" to code, "plan" to planId), timeout = 20L)
            JSONObject(res.text).optString("gatewayUrl").takeIf { it.startsWith("https://") }
        }.getOrNull()
    }

    enum class LinkResult { OK, BAD_CODE, NO_SUBSCRIPTION, TOO_MANY, LOCKED, RETIRED, NETWORK, KEY_BAD, KEY_USED, KEY_EXPIRED, KEY_LATER }

    /**
     * Saisie qui ressemble à une clé de licence Chariow (XXXX-XXXX-XXXX-XXXX) plutôt qu'au code
     * MISSA d'un autre appareil (MISSA-XXXXXX).
     */
    fun isLicenceKey(input: String): Boolean {
        val s = input.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
        if (s.startsWith("MISSA") || s.length == 6) return false
        return s.length in 8..40
    }

    /**
     * Active cet appareil avec une clé de licence achetée sur la boutique Chariow (carte bancaire,
     * hors d'Afrique). Même mécanisme que la licence : identifiant d'appareil + preuve de la clé
     * d'appareil ; le serveur relit la clé chez Chariow, puis la licence signée est redemandée.
     */
    suspend fun redeem(ctx: Context, key: String): LinkResult = withContext(Dispatchers.IO) {
        try {
            val id = deviceId(ctx)
            val res = app.post(
                API_BASE + "redeem",
                json = mapOf<String, Any>("deviceId" to id, "key" to key.trim()) + DeviceKey.proof(ctx, id),
                timeout = 20L,
            )
            val j = runCatching { JSONObject(res.text) }.getOrNull() ?: return@withContext LinkResult.NETWORK
            if (j.optBoolean("ok")) {
                refresh(ctx)
                return@withContext LinkResult.OK
            }
            when (j.optString("error")) {
                "unknown_key", "bad_request" -> LinkResult.KEY_BAD
                "key_used" -> LinkResult.KEY_USED
                "key_expired", "key_revoked" -> LinkResult.KEY_EXPIRED
                "too_many_attempts" -> LinkResult.LOCKED
                "app_retired" -> LinkResult.RETIRED
                "unknown_code" -> LinkResult.BAD_CODE
                else -> LinkResult.KEY_LATER
            }
        } catch (e: Exception) {
            LinkResult.NETWORK
        }
    }

    /** Rattache cet appareil à l'abonnement de l'appareil qui a payé (2 appareils par abonnement). */
    suspend fun link(ctx: Context, ownerCode: String): LinkResult = withContext(Dispatchers.IO) {
        val code = readSnapshot(ctx)?.code?.takeIf { it.isNotBlank() } ?: return@withContext LinkResult.NETWORK
        try {
            val res = app.post(API_BASE + "link", json = mapOf("code" to code, "ownerCode" to ownerCode.trim()), timeout = 15L)
            val j = runCatching { JSONObject(res.text) }.getOrNull() ?: return@withContext LinkResult.NETWORK
            if (j.optBoolean("ok")) {
                refresh(ctx)
                return@withContext LinkResult.OK
            }
            when (j.optString("error")) {
                "too_many_devices" -> LinkResult.TOO_MANY
                "too_many_attempts" -> LinkResult.LOCKED
                "no_subscription" -> LinkResult.NO_SUBSCRIPTION
                "app_retired" -> LinkResult.RETIRED
                "unknown_code", "bad_request" -> LinkResult.BAD_CODE
                else -> LinkResult.NETWORK
            }
        } catch (e: Exception) {
            LinkResult.NETWORK
        }
    }

    data class Device(val code: String, val model: String?, val lastSeen: Long, val current: Boolean, val inactive: Boolean)
    data class Devices(val subscribed: Boolean, val devices: List<Device>, val maxDevices: Int, val detachesLeft: Int)

    /** Appareils de l'abonnement (null : pas de réponse du serveur). */
    suspend fun devices(ctx: Context): Devices? = withContext(Dispatchers.IO) {
        runCatching {
            val res = app.post(API_BASE + "devices", json = deviceId(ctx).let { id -> mapOf<String, Any>("deviceId" to id) + DeviceKey.proof(ctx, id) }, timeout = 15L)
            val j = JSONObject(res.text)
            if (j.has("error")) return@runCatching null
            val arr = j.optJSONArray("devices")
            Devices(
                subscribed = j.optBoolean("subscribed"),
                devices = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                    val o = arr?.optJSONObject(i) ?: return@mapNotNull null
                    Device(
                        o.optString("code"), o.optString("model").takeIf { it.isNotBlank() && it != "null" },
                        o.optLong("lastSeen"), o.optBoolean("current"), o.optBoolean("inactive"),
                    )
                },
                maxDevices = j.optInt("maxDevices", 2),
                detachesLeft = j.optInt("detachesLeft", 0),
            )
        }.getOrNull()
    }

    enum class DetachResult { OK, LIMIT, REFUSED, NETWORK }

    suspend fun detach(ctx: Context, code: String): DetachResult = withContext(Dispatchers.IO) {
        try {
            val res = app.post(API_BASE + "devices/detach", json = deviceId(ctx).let { id -> mapOf<String, Any>("deviceId" to id, "code" to code) + DeviceKey.proof(ctx, id) }, timeout = 15L)
            val j = runCatching { JSONObject(res.text) }.getOrNull() ?: return@withContext DetachResult.NETWORK
            when {
                j.optBoolean("ok") -> DetachResult.OK
                j.optString("error") == "too_many_detaches" -> DetachResult.LIMIT
                j.has("error") -> DetachResult.REFUSED
                else -> DetachResult.NETWORK
            }
        } catch (e: Exception) {
            DetachResult.NETWORK
        }
    }

    /**
     * Rappel avant la fin de l'essai (moins de 3 h) ou de l'abonnement (moins de 3 jours) :
     * moment de fin (heure du serveur), au plus une fois toutes les 10 h ; null sinon.
     */
    fun takeExpiryReminder(ctx: Context, now: Long = System.currentTimeMillis()): Pair<Long, Boolean>? {
        val s = readSnapshot(ctx) ?: return null
        if (!s.enforced) return null
        val serverNow = now + s.serverOffset
        val (endsAt, trial) = when {
            s.expiresAt > serverNow -> (s.expiresAt.takeIf { it - serverNow < 3 * 24 * HOUR } ?: return null) to false
            s.expiresAt == 0L && s.trialEndsAt > serverNow -> (s.trialEndsAt.takeIf { it - serverNow < 3 * HOUR } ?: return null) to true
            else -> return null
        }
        val p = prefs(ctx)
        if (now - p.getLong("expiryShown", 0) < 10 * HOUR) return null
        p.edit().putLong("expiryShown", now).apply()
        return endsAt to trial
    }

    fun takeGraceReminder(ctx: Context, now: Long = System.currentTimeMillis()): Boolean {
        val p = prefs(ctx)
        if (now - p.getLong("graceShown", 0) < 20 * HOUR) return false
        p.edit().putLong("graceShown", now).apply()
        return true
    }
}
