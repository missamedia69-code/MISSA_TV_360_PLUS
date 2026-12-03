package com.missax.core.account

import java.security.MessageDigest

/**
 * Code administrateur des réglages d'extensions : le même que MISSA TV 360 PLUS
 * (MissaAdminLock.kt), comparé par son empreinte SHA-256. Code juste : déverrouillé
 * jusqu'à la fermeture de l'application.
 */
object AdminLock {
    const val CONTACT_EMAIL = "missamedia69@gmail.com"
    private const val SALT = "missa-admin:"
    private const val CODE_SHA256 = "ba89c88cc562951442d28e1f429bfcd9cc7784a9c4622274552a57690b801007"

    @Volatile
    var unlocked = false
        private set

    fun check(code: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").digest((SALT + code.trim()).toByteArray(Charsets.UTF_8))
        val ok = digest.joinToString("") { "%02x".format(it) } == CODE_SHA256
        if (ok) unlocked = true
        return ok
    }
}
