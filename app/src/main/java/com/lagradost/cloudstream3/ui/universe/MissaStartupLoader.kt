package com.lagradost.cloudstream3.ui.universe

import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Écran de chargement du premier lancement.
 *
 * À la toute première ouverture, l'application télécharge la configuration puis installe et
 * charge des dizaines d'extensions. Pendant ce temps, toucher l'écran ou la télécommande
 * pouvait saturer la mémoire des petits appareils (box et téléviseurs) et faire planter
 * l'application. Cet écran couvre tout, bloque le tactile et la télécommande (sauf Retour,
 * qui ferme l'application) et affiche un vrai pourcentage, jusqu'à 100 %.
 *
 * Étapes et part du pourcentage :
 *  - configuration téléchargée : 0 à 10 % ;
 *  - extensions installées une par une : 10 à 85 % ;
 *  - extensions chargées en mémoire : 85 à 100 %.
 *
 * Il n'apparaît qu'une fois : quand tout est terminé, [DONE_KEY] est enregistré. Sans réseau
 * ou si le chargement dure plus de [STUCK_AFTER_MS], un bouton « Continuer » apparaît pour ne
 * jamais bloquer l'utilisateur ; l'écran reviendra alors au lancement suivant.
 */
object MissaStartupLoader {
    private const val DONE_KEY = "missa_first_setup_done_v1"
    private const val STUCK_AFTER_MS = 4L * 60L * 1000L

    enum class Phase { CONFIG, INSTALL, LOADING, PREPARE, DONE, OFFLINE }

    data class State(val phase: Phase, val percent: Int, val done: Int = 0, val total: Int = 0)

    private val state = MutableStateFlow(State(Phase.CONFIG, 0))
    val progress: StateFlow<State> get() = state

    @Volatile
    private var active = false

    /** Vrai si l'écran doit s'afficher : premier lancement, synchronisation des extensions active. */
    fun shouldShow(): Boolean =
        getKey<Boolean>(DONE_KEY) != true &&
            !com.lagradost.cloudstream3.ui.settings.extensions.MissaExtensionsConfig.isSyncDisabled()

    fun onConfigReady() {
        if (active) state.value = State(Phase.CONFIG, 10)
    }

    /** Configuration introuvable (pas de réseau au premier lancement). */
    fun onOffline() {
        if (active) state.value = State(Phase.OFFLINE, state.value.percent)
    }

    fun onInstallProgress(done: Int, total: Int) {
        if (!active || total <= 0) return
        val pct = 10 + (75 * done.coerceIn(0, total) / total)
        state.value = State(Phase.INSTALL, pct, done, total)
    }

    /** L'écran est affiché (premier lancement en cours). */
    fun isActive(): Boolean = active

    /** 4.9.8 : préparation des contenus (copies des pages d'accueil), de 88 à 99 %. */
    fun onPrepareProgress(done: Int, total: Int) {
        if (!active || total <= 0 || state.value.phase == Phase.OFFLINE) return
        val pct = 88 + (11 * done.coerceIn(0, total) / total)
        state.value = State(Phase.PREPARE, pct, done, total)
    }

    fun onLoading() {
        if (active && state.value.phase != Phase.OFFLINE) state.value = State(Phase.LOADING, 88)
    }

    /** Tout est chargé : 100 %, puis l'écran disparaît. */
    fun onFinished(success: Boolean) {
        if (!active) return
        // Sans réseau : rien n'a été installé. L'écran reste avec son bouton « Continuer » et
        // reviendra au prochain lancement.
        if (state.value.phase == Phase.OFFLINE) return
        if (success) setKey(DONE_KEY, true)
        state.value = State(Phase.DONE, 100)
    }

    /** Ajoute l'écran par-dessus l'activité si c'est le premier lancement. */
    fun attachIfNeeded(activity: AppCompatActivity) {
        if (!shouldShow()) return
        active = true
        state.value = State(Phase.CONFIG, 2)
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val dp = { v: Int ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics).toInt()
        }
        val green = Color.parseColor("#2FD37A")
        val muted = Color.parseColor("#9AA8B6")

        val overlay = FrameLayout(activity).apply {
            setBackgroundColor(Color.parseColor("#0B0F14"))
            isClickable = true // aucun toucher ne passe à l'application en dessous
            isFocusable = true
            isFocusableInTouchMode = true
            elevation = dp(24).toFloat()
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), dp(24), dp(32), dp(24))
        }
        val title = TextView(activity).apply {
            text = activity.getString(R.string.missa_startup_title)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val step = TextView(activity).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(12))
        }
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(green)
        }
        val percent = TextView(activity).apply {
            setTextColor(green)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        val hint = TextView(activity).apply {
            text = activity.getString(R.string.missa_startup_hint)
            setTextColor(muted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
        }
        val skip = Button(activity).apply {
            text = activity.getString(R.string.missa_startup_continue)
            visibility = View.GONE
        }
        column.addView(title)
        column.addView(step)
        column.addView(bar, LinearLayout.LayoutParams(dp(320), ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(percent)
        column.addView(hint)
        column.addView(skip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(20)
        })
        overlay.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ))

        // Télécommande : rien ne passe à l'application en dessous. Retour reste libre (quitter).
        val blockKeys = View.OnKeyListener { _, keyCode, _ ->
            keyCode != KeyEvent.KEYCODE_BACK
        }
        overlay.setOnKeyListener(blockKeys)
        val siblings = (0 until content.childCount).map { content.getChildAt(it) }
        val previousFocusability = siblings.map { (it as? ViewGroup)?.descendantFocusability }
        siblings.forEach { (it as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS }

        content.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay.requestFocus()

        fun close() {
            active = false
            siblings.forEachIndexed { i, v ->
                previousFocusability[i]?.let { (v as? ViewGroup)?.descendantFocusability = it }
            }
            overlay.animate().alpha(0f).setDuration(250).withEndAction {
                (overlay.parent as? ViewGroup)?.removeView(overlay)
                siblings.firstOrNull()?.requestFocus()
            }.start()
        }
        skip.setOnClickListener { close() }

        activity.lifecycleScope.launch {
            state.collect { s ->
                bar.progress = s.percent
                percent.text = activity.getString(R.string.missa_startup_percent, s.percent)
                step.text = when (s.phase) {
                    Phase.CONFIG -> activity.getString(R.string.missa_startup_step_config)
                    Phase.INSTALL -> activity.getString(R.string.missa_startup_step_install, s.done, s.total)
                    Phase.LOADING -> activity.getString(R.string.missa_startup_step_loading)
                    Phase.PREPARE -> activity.getString(R.string.missa_startup_step_prepare, s.done, s.total)
                    Phase.DONE -> activity.getString(R.string.missa_startup_step_done)
                    Phase.OFFLINE -> activity.getString(R.string.missa_startup_step_offline)
                }
                if (s.phase == Phase.OFFLINE && skip.visibility != View.VISIBLE) {
                    skip.visibility = View.VISIBLE
                    skip.requestFocus()
                }
                if (s.phase == Phase.DONE && overlay.parent != null) {
                    delay(400)
                    close()
                }
            }
        }
        // Jamais bloqué indéfiniment : après quelques minutes, on peut continuer.
        activity.lifecycleScope.launch {
            delay(STUCK_AFTER_MS)
            if (overlay.parent != null && skip.visibility != View.VISIBLE) {
                skip.visibility = View.VISIBLE
                skip.requestFocus()
            }
        }
    }
}
