package com.missax.core

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Réglages de MISSA X TV (lisibles par Compose : un changement redessine l'interface).
 * Mode appareil léger (MissaDeviceProfile) : moins de 1,3 Go de RAM → pas d'animation,
 * moins de requêtes en parallèle, lecteur limité à 720p.
 */
object Prefs {
    private lateinit var sp: SharedPreferences

    private var _dataSaver by mutableStateOf(false)
    private var _amoled by mutableStateOf(false)

    /** Économie de données : pas de défilement automatique, pas d'aperçus. */
    var dataSaver: Boolean
        get() = _dataSaver
        set(on) { _dataSaver = on; sp.edit().putBoolean("data_saver", on).apply() }

    /** Noir pur (écrans AMOLED). */
    var amoled: Boolean
        get() = _amoled
        set(on) { _amoled = on; sp.edit().putBoolean("amoled", on).apply() }

    private var _margin by mutableStateOf(5)

    /**
     * Marges de sécurité de la TV, en pourcentage de la taille réelle de l'écran (0 à 10 ; 5 % =
     * recommandation Android TV). Beaucoup de télés coupent les bords de l'image : l'écran
     * « Ajuster l'écran » (premier lancement sur TV, puis Paramètres) règle cette valeur.
     */
    var screenMarginPct: Int
        get() = _margin
        set(v) { _margin = v.coerceIn(0, 10); sp.edit().putInt("screen_margin_pct", _margin).apply() }

    /** Appareil léger détecté automatiquement (ou forcé dans les réglages). */
    var lightDevice = false
        private set

    /** 1 Go ou moins (TV de 512 Mo) : encore moins de choses à la fois. */
    var tinyDevice = false
        private set

    /** Réglage « Appareil léger » : auto, on, off (appliqué au prochain démarrage). */
    var lightMode: String
        get() = sp.getString("light_device", "auto") ?: "auto"
        set(v) { sp.edit().putString("light_device", v).apply() }

    fun init(context: Context) {
        sp = context.getSharedPreferences("missax_prefs", Context.MODE_PRIVATE)
        _dataSaver = sp.getBoolean("data_saver", false)
        _amoled = sp.getBoolean("amoled", false)
        _margin = if (sp.contains("screen_margin_pct")) sp.getInt("screen_margin_pct", 5)
        else when (sp.getString("screen_margin", null)) { "none" -> 0; "small" -> 2; "large" -> 8; else -> 5 }
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val auto = am?.isLowRamDevice == true || (mem.totalMem in 1..2_300L * 1024 * 1024) // box 1 et 2 Go (tuées par le lowmemorykiller)
        tinyDevice = mem.totalMem in 1..1_100L * 1024 * 1024
        lightDevice = sp.getString("light_device", "auto").let { if (it == "auto") auto else it == "on" }
    }


    /** Valeurs simples pour les autres modules (premier lancement, dernière chaîne...). */
    fun getString(key: String): String? = sp.getString(key, null)
    fun putString(key: String, value: String?) = sp.edit().putString(key, value).apply()
    fun getBoolean(key: String, def: Boolean = false) = sp.getBoolean(key, def)
    fun putBoolean(key: String, value: Boolean) = sp.edit().putBoolean(key, value).apply()
}
