package com.missax.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val TAG = "MissaXSecurity"
private const val KEYSTORE = "AndroidKeyStore"

internal object B64 {
    private const val FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    fun enc(b: ByteArray): String = Base64.encodeToString(b, FLAGS)
    fun dec(s: String): ByteArray = Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP)
    fun decAny(s: String): ByteArray = Base64.decode(s.replace('-', '+').replace('_', '/'), Base64.DEFAULT)
}

/** Signatures ECDSA : forme DER (Java) ↔ forme brute r||s (WebCrypto, côté serveur). */
internal object EcSig {
    fun derToRaw(der: ByteArray, size: Int): ByteArray {
        var i = 2
        if (der[1].toInt() and 0x80 != 0) i += der[1].toInt() and 0x7f
        fun int(): ByteArray {
            require(der[i].toInt() == 0x02)
            val len = der[i + 1].toInt() and 0xff
            val v = der.copyOfRange(i + 2, i + 2 + len)
            i += 2 + len
            return BigInteger(1, v).toByteArray().let { b ->
                val t = if (b.size > size) b.copyOfRange(b.size - size, b.size) else b
                ByteArray(size - t.size) + t
            }
        }
        return int() + int()
    }

    fun rawToDer(raw: ByteArray): ByteArray {
        val half = raw.size / 2
        fun int(b: ByteArray): ByteArray {
            val v = BigInteger(1, b).toByteArray() // un 0 en tête si le bit de signe est levé
            return byteArrayOf(0x02, v.size.toByte()) + v
        }
        val body = int(raw.copyOfRange(0, half)) + int(raw.copyOfRange(half, raw.size))
        val out = ByteArrayOutputStream()
        out.write(0x30)
        if (body.size >= 0x80) { out.write(0x81); out.write(body.size) } else out.write(body.size)
        out.write(body)
        return out.toByteArray()
    }
}

/**
 * Clé d'appareil : EC P-256 créée dans le Keystore Android, jamais exportable (puce de
 * sécurité quand la box en a une). Chaque demande sensible au serveur est signée avec : une
 * autre appli qui recopierait l'identifiant de cet appareil n'a pas la clé.
 */
object DeviceKey {
    private const val ALIAS = "missax_device_v1"
    private const val PREFS = "missax_security"

    @Volatile private var cached: KeyStore.PrivateKeyEntry? = null

    @Synchronized
    private fun entry(): KeyStore.PrivateKeyEntry? {
        cached?.let { return it }
        return runCatching {
            val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            (ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry) ?: run {
                val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE)
                gen.initialize(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build()
                )
                gen.generateKeyPair()
                ks.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
            }
        }.onFailure { Log.w(TAG, "Clé d'appareil indisponible : ${it.javaClass.simpleName}") }
            .getOrNull()?.also { cached = it }
    }

    /** Horodatage toujours croissant (le serveur refuse le rejeu d'une demande captée). */
    @Synchronized
    private fun nextTs(ctx: Context): Long {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ts = maxOf(System.currentTimeMillis(), p.getLong("lastTs", 0) + 1)
        p.edit().putLong("lastTs", ts).apply()
        return ts
    }

    fun nonce(): String = B64.enc(ByteArray(18).also { SecureRandom().nextBytes(it) })

    /**
     * Champs à ajouter au corps d'une demande : devicePub, ts, nonce, deviceSig. Vide si le
     * Keystore ne marche pas sur cet appareil (le serveur accepte alors l'ancien format tant
     * qu'aucune clé n'a été enregistrée pour lui).
     */
    fun proof(ctx: Context, deviceId: String, nonce: String = nonce()): Map<String, Any> {
        val e = entry() ?: return mapOf("nonce" to nonce)
        return runCatching {
            val ts = nextTs(ctx)
            val sig = Signature.getInstance("SHA256withECDSA").run {
                initSign(e.privateKey)
                update("$deviceId|$ts|$nonce".toByteArray(Charsets.UTF_8))
                sign()
            }
            mapOf(
                "devicePub" to B64.enc(e.certificate.publicKey.encoded),
                "ts" to ts,
                "nonce" to nonce,
                "deviceSig" to B64.enc(EcSig.derToRaw(sig, 32)),
            )
        }.onFailure { Log.w(TAG, "Signature d'appareil : ${it.javaClass.simpleName}") }
            .getOrElse { mapOf("nonce" to nonce) }
    }
}

/**
 * Coffre local : AES-256-GCM avec une clé du Keystore (non exportable). Les données de
 * licence et le jeton de contenu y sont rangés : lisibles seulement par cette appli, sur cet
 * appareil, et toute retouche du fichier est détectée (GCM authentifie).
 */
object SecureStore {
    private const val ALIAS = "missax_store_v1"
    private const val PLAIN = "p:"
    private const val SEALED = "s:"

    @Volatile private var cached: SecretKey? = null

    @Synchronized
    private fun key(): SecretKey? {
        cached?.let { return it }
        return runCatching {
            val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            (ks.getKey(ALIAS, null) as? SecretKey) ?: run {
                val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
                gen.init(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
                gen.generateKey()
            }
        }.onFailure { Log.w(TAG, "Coffre indisponible : ${it.javaClass.simpleName}") }
            .getOrNull()?.also { cached = it }
    }

    fun seal(text: String): String {
        val k = key() ?: return PLAIN + text
        return runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, k)
            SEALED + B64.enc(c.iv) + "." + B64.enc(c.doFinal(text.toByteArray(Charsets.UTF_8)))
        }.getOrElse { PLAIN + text }
    }

    /** null : absent, retouché, ou clé perdue (réinstallation, réinitialisation du Keystore). */
    fun open(sealed: String?): String? {
        if (sealed.isNullOrEmpty()) return null
        if (sealed.startsWith(PLAIN)) return sealed.removePrefix(PLAIN)
        if (!sealed.startsWith(SEALED)) return null
        val k = key() ?: return null
        return runCatching {
            val (iv, ct) = sealed.removePrefix(SEALED).split('.', limit = 2)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, B64.dec(iv)))
            String(c.doFinal(B64.dec(ct)), Charsets.UTF_8)
        }.onFailure { Log.w(TAG, "Coffre illisible : ${it.javaClass.simpleName}") }.getOrNull()
    }
}

/** Vérification des licences signées par le serveur (voir [LicenceKey]). */
object LicenceVerifier {
    val enabled: Boolean get() = LicenceKey.PUBLIC_KEY.isNotBlank()

    private val publicKey by lazy {
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(B64.decAny(LicenceKey.PUBLIC_KEY)))
    }

    /**
     * Contenu signé si la signature est bonne et qu'il concerne bien [deviceId] (et [nonce]
     * quand il est donné : réponse à CETTE demande, pas une ancienne réponse rejouée).
     */
    fun verify(licence: String?, sig: String?, deviceId: String, nonce: String? = null): JSONObject? {
        if (licence.isNullOrBlank() || sig.isNullOrBlank() || !enabled) return null
        return runCatching {
            val bytes = B64.dec(licence)
            val ok = Signature.getInstance("SHA384withECDSA").run {
                initVerify(publicKey)
                update(bytes)
                verify(EcSig.rawToDer(B64.dec(sig)))
            }
            if (!ok) return null
            val j = JSONObject(String(bytes, Charsets.UTF_8))
            if (j.optString("deviceId") != deviceId) return null
            if (nonce != null && j.optString("nonce") != nonce) return null
            j
        }.onFailure { Log.w(TAG, "Licence illisible : ${it.javaClass.simpleName}") }.getOrNull()
    }
}
