package com.missax.admin

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Erreur lisible par l'administrateur (affichée telle quelle). */
class ApiError(val status: Int, message: String) : Exception(message)

/**
 * Appels à l'API d'administration du site (mêmes données que la page /admin/).
 * Jeton ADMIN_TOKEN envoyé en « Authorization: Bearer ».
 */
object Api {
    const val SITE = "https://missatv.pages.dev"
    const val BASE = "$SITE/api"

    /** Jeton gardé dans le stockage privé de l'appli (sauvegarde Android désactivée). */
    private const val PREFS = "admin"
    var token: String = ""
        private set

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sealed = p.getString("tokenS", null)
        token = if (sealed != null) TokenVault.open(sealed).orEmpty() else {
            // Ancien emplacement en clair : chiffré au passage.
            (p.getString("token", "") ?: "").also { if (it.isNotEmpty()) save(ctx, it) }
        }
    }

    fun save(ctx: Context, value: String) {
        token = value
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("token")
            .putString("tokenS", TokenVault.seal(value))
            .apply()
    }

    fun q(v: String) = URLEncoder.encode(v, "UTF-8")

    private fun call(method: String, path: String, body: JSONObject?, tokenOverride: String? = null): ByteArray {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 12_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Authorization", "Bearer " + (tokenOverride ?: token))
            conn.setRequestProperty("User-Agent", "MISSA-X-Admin/1.0")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            val bytes = (if (code >= 400) conn.errorStream else conn.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (code !in 200..299) {
                val err = runCatching { JSONObject(String(bytes)).optString("error") }.getOrNull().orEmpty()
                throw ApiError(code, describe(code, err))
            }
            return bytes
        } catch (e: ApiError) {
            throw e
        } catch (e: Exception) {
            throw ApiError(0, "Pas de connexion. Vérifiez Internet.")
        } finally {
            conn.disconnect()
        }
    }

    /** Codes d'erreur du serveur, en français. */
    fun describe(status: Int, err: String): String = when (err) {
        "forbidden" -> "Mot de passe refusé."
        "unknown_code" -> "Code d'appareil inconnu."
        "bad_code", "bad_request" -> "Informations incomplètes ou invalides."
        "bad_link" -> "Le lien doit commencer par https://"
        "legacy_device" -> "Appareil de l'ancienne appli (arrêtée) : utilisez le report d'abonnement."
        "target_is_old_app" -> "Le code de destination est un appareil de l'ancienne appli."
        "nothing_left" -> "L'ancien code n'a plus de temps d'abonnement."
        "already_done" -> "Ce report a déjà été fait."
        "old_app_retired" -> "L'ancienne appli est arrêtée : la protection reste active."
        "image_required" -> "Choisissez une image."
        "image_too_big" -> "Image trop lourde (600 Ko au plus)."
        "title_required" -> "Titre obligatoire (ou cochez « texte dans l'image »)."
        "bad_universe" -> "Univers inconnu."
        "bad_action" -> "Indiquez la recherche ou la chaîne."
        "payments_not_configured" -> "Paiement SebPay non configuré sur le serveur."
        "storage_missing" -> "Stockage des images indisponible sur le serveur."
        "confirm_required" -> "Phrase de confirmation incorrecte."
        "not_found" -> "Introuvable (le serveur n'a peut-être pas encore cette fonction)."
        "db_missing" -> "Base de données indisponible."
        else -> if (status == 403) "Mot de passe refusé." else "Erreur du serveur ($status)."
    }

    suspend fun get(path: String): JSONObject = withContext(Dispatchers.IO) { JSONObject(String(call("GET", path, null))) }

    suspend fun post(path: String, body: JSONObject): JSONObject =
        withContext(Dispatchers.IO) { JSONObject(String(call("POST", path, body))) }

    /** Vérifie un mot de passe avant de le garder. */
    suspend fun check(candidate: String) = withContext(Dispatchers.IO) { call("GET", "/admin/stats", null, candidate); Unit }

    /** Fichier CSV enregistré dans « Téléchargements » ; renvoie son nom. */
    suspend fun saveCsv(ctx: Context, path: String, name: String): String = withContext(Dispatchers.IO) {
        val bytes = call("GET", path, null)
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw ApiError(0, "Impossible d'écrire dans Téléchargements.")
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            "Téléchargements/$name"
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
            File(dir, name).writeBytes(bytes)
            File(dir, name).absolutePath
        }
    }
}

// ------------------------------------------------------------------ lecture JSON

fun JSONObject?.str(key: String): String =
    this?.optString(key).takeUnless { it == null || it == "null" }.orEmpty()

fun JSONObject?.num(key: String): Long = this?.optLong(key) ?: 0L

fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

fun JSONObject?.list(key: String): List<JSONObject> = this?.optJSONArray(key).objects()


/**
 * Jeton administrateur chiffré (AES-256-GCM, clé du Keystore Android, non exportable) : un
 * téléphone sauvegardé, rooté ou analysé ne livre pas le jeton en clair.
 */
private object TokenVault {
    private const val ALIAS = "missax_admin_token_v1"

    private fun key(): javax.crypto.SecretKey? = runCatching {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? javax.crypto.SecretKey) ?: run {
            val gen = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            gen.init(
                android.security.keystore.KeyGenParameterSpec.Builder(
                    ALIAS,
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }
    }.getOrNull()

    private fun b64(b: ByteArray) = android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)
    private fun unb64(s: String) = android.util.Base64.decode(s, android.util.Base64.NO_WRAP)

    fun seal(text: String): String {
        val k = key() ?: return "p:$text"
        return runCatching {
            val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            c.init(javax.crypto.Cipher.ENCRYPT_MODE, k)
            "s:" + b64(c.iv) + "." + b64(c.doFinal(text.toByteArray(Charsets.UTF_8)))
        }.getOrElse { "p:$text" }
    }

    /** null : jeton illisible (clé perdue) : il faudra le ressaisir. */
    fun open(sealed: String): String? {
        if (sealed.startsWith("p:")) return sealed.removePrefix("p:")
        val k = key() ?: return null
        return runCatching {
            val (iv, ct) = sealed.removePrefix("s:").split('.', limit = 2)
            val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            c.init(javax.crypto.Cipher.DECRYPT_MODE, k, javax.crypto.spec.GCMParameterSpec(128, unb64(iv)))
            String(c.doFinal(unb64(ct)), Charsets.UTF_8)
        }.getOrNull()
    }
}
