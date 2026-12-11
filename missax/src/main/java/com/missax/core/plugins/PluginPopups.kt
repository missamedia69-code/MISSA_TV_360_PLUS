package com.missax.core.plugins

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.TextView
import androidx.compose.ui.platform.AbstractComposeView
import java.util.Collections
import java.util.WeakHashMap

/**
 * Cache les fenêtres que les extensions ouvrent d'elles-mêmes : dons, Telegram, annonces,
 * « J'accepte », vérifications « Vous êtes humain »… (demande du propriétaire).
 *
 * Android n'autorise pas à intercepter l'ouverture d'un Dialog (son WindowManager doit être
 * l'implémentation d'origine). On suit donc la liste des fenêtres de l'appli ([install]) : la
 * fenêtre est rendue invisible et sourde aux touches avant de s'afficher, puis réduite à rien.
 * Vu sur TV le 11/12 : cachée seulement après coup, une pub recevait l'appui sur OK et ouvrait
 * sa page de dons dans le navigateur ; l'appli, sans mémoire, était fermée.
 * Les fenêtres de l'appli sont toutes en Compose : une fenêtre qui ne l'est pas vient d'une extension.
 *
 * Restent affichées :
 * - les pages web de vérification ouvertes pendant que l'utilisateur ouvre ou lance un titre
 *   ([userAction]) : sans elles, ce titre ne se lirait pas ;
 * - tout ce qui suit l'ouverture des réglages d'une extension ([pauseForSettings]).
 */
object PluginPopups {
    private const val TAG = "PluginPopups"

    /** Une fenêtre ne se voit pas plus longtemps que ça ; lire la liste des fenêtres ne coûte presque rien. */
    private const val TICK_MS = 100L

    private val PROMO = Regex(
        "donat|faire un don|telegram|discord|patreon|ko-?fi|buy ?me ?a ?coffee|paypal|" +
            "maybe later|plus tard|support (us|the|our)|soutenez|soutenir|join (us|our)|rejoign|" +
            "support goal|community-funded|premium streaming|whatsapp channel",
        RegexOption.IGNORE_CASE
    )

    /** Fenêtres déjà examinées (pour ne pas les relire à chaque perte de focus). */
    private val seen = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))

    /** L'utilisateur a ouvert les réglages d'une extension : filtre suspendu jusqu'au prochain lancement. */
    @Volatile
    var paused = false
        private set

    fun pauseForSettings() {
        paused = true
    }

    /**
     * À appeler quand l'activité perd le focus (un Dialog vient de s'ouvrir). Le contenu n'est pas
     * toujours rempli à l'ouverture : on relit aussi un peu plus tard.
     */
    fun check(activity: Activity) {
        if (paused) return
        val decor = activity.window?.decorView ?: return
        scan(activity, decor)
        decor.postDelayed({ scan(activity, decor) }, 300)
        decor.postDelayed({ scan(activity, decor) }, 1200)
    }

    private var watcher: Runnable? = null

    /**
     * Vérification régulière tant que l'activité est au premier plan : un popup peut s'ouvrir alors
     * que l'activité a déjà perdu le focus (plusieurs extensions à la suite), sans autre signal.
     * Coût faible : seules les nouvelles fenêtres sont lues.
     */
    fun watch(activity: Activity) {
        val decor = activity.window?.decorView ?: return
        unwatch(activity)
        val tick = object : Runnable {
            override fun run() {
                if (!paused) scan(activity, decor)
                decor.postDelayed(this, TICK_MS)
            }
        }
        watcher = tick
        decor.postDelayed(tick, TICK_MS)
    }

    fun unwatch(activity: Activity) {
        watcher?.let { activity.window?.decorView?.removeCallbacks(it) }
        watcher = null
    }

    /** Messages courts des extensions (CommonActivity.showToast) : muets en arrière-plan. */
    fun allowsToast() = paused || userActions.get() > 0

    @Volatile private var installed = false

    /** Suit l'ouverture des fenêtres. Refusé par l'appareil : la vérification régulière suffit. */
    @Suppress("UNCHECKED_CAST")
    fun install() {
        if (installed) return
        runCatching {
            val cls = Class.forName("android.view.WindowManagerGlobal")
            val global = cls.getMethod("getInstance").invoke(null)
            val lock = cls.getDeclaredField("mLock").apply { isAccessible = true }.get(global)!!
            val field = cls.getDeclaredField("mViews").apply { isAccessible = true }
            synchronized(lock) {
                field.set(global, object : ArrayList<View>(field.get(global) as List<View>) {
                    override fun add(element: View): Boolean {
                        runCatching { opening(element) }.onFailure { Log.w(TAG, "Ouverture : $it") }
                        return super.add(element)
                    }
                })
            }
            installed = true
        }.onFailure { Log.w(TAG, "Suivi des fenêtres indisponible : $it") }
    }

    /** [root] va s'afficher : ses réglages sont encore modifiables, rien n'est visible. */
    private fun opening(root: View) {
        if (paused || watcher == null || containsCompose(root)) return
        val lp = root.layoutParams as? WindowManager.LayoutParams ?: return
        if (lp.type != WindowManager.LayoutParams.TYPE_APPLICATION) return
        if (userActions.get() > 0) {
            duringAction.add(root)
            if (containsWebView(root) && !isPromo(textOf(root))) return
        }
        if (root !in hidden) layouts[root] = saveLayout(root)
        hidden.add(root)
        mute(lp)
        Log.i(TAG, "Fenêtre d'extension bloquée : « ${textOf(root).take(160)} »")
    }

    /**
     * Vrai si une extension demande à ouvrir une autre application (navigateur, Telegram…) : sa
     * classe n'est pas dans l'appli. Permis seulement depuis ses réglages.
     */
    fun blocksStart(intent: android.content.Intent?): Boolean {
        if (paused) return false
        val own = PluginPopups::class.java.classLoader
        val fromExtension = Throwable().stackTrace.any { f ->
            runCatching { Class.forName(f.className, false, own) }.exceptionOrNull() is ClassNotFoundException
        }
        if (fromExtension) Log.i(TAG, "Ouverture refusée à une extension : ${intent?.action} ${intent?.data?.host}")
        return fromExtension
    }

    private val userActions = java.util.concurrent.atomic.AtomicInteger(0)

    /** Titre ouvert ou lancé par l'utilisateur : une vérification web peut s'afficher pendant [block]. */
    suspend fun <T> userAction(block: suspend () -> T): T {
        userActions.incrementAndGet()
        try { return block() } finally { userActions.decrementAndGet() }
    }

    private fun scan(activity: Activity, decor: View) {
        // Activité en pause (jeu Neo Geo ouvert…) : les fenêtres ne sont pas celles d'une extension.
        if (watcher == null || activity.isFinishing || activity.isDestroyed) return
        scanOverlays(decor)
        for (root in rootViews()) {
            if (root === decor || !root.isAttachedToWindow || root in seen) continue
            // Fenêtre déjà cachée que l'extension réaffiche (nouveau show() : même vue, réglages remis à zéro).
            if (root in hidden) {
                val lp = root.layoutParams as? WindowManager.LayoutParams
                if (containsCompose(root)) { // finalement une fenêtre de l'appli
                    hidden.remove(root); seen.add(root)
                    restore(activity, root, layouts.remove(root))
                } else if (root in duringAction && containsWebView(root) && !isPromo(textOf(root))) {
                    // La page de vérification est arrivée après l'ouverture de la fenêtre.
                    hidden.remove(root); seen.add(root)
                    restore(activity, root, layouts.remove(root))
                    Log.i(TAG, "Vérification affichée (titre ouvert par l'utilisateur)")
                } else if (root.visibility != View.GONE || (lp != null && lp.alpha != 0f)) hide(activity, root)
                else if (root !in closing && !containsWebView(root)) { closing.add(root); close(root) }
                continue
            }
            if (containsCompose(root)) { seen.add(root); continue } // fenêtre de l'appli
            val text = textOf(root)
            val promo = isPromo(text)
            val type = (root.layoutParams as? WindowManager.LayoutParams)?.type ?: continue
            if (type != WindowManager.LayoutParams.TYPE_APPLICATION && !promo) {
                // Pas un Dialog : menu de sélection de texte, message court… du système.
                if (text.isNotBlank()) seen.add(root)
                continue
            }
            if (userActions.get() > 0) {
                duringAction.add(root)
                if (!promo && containsWebView(root)) { seen.add(root); continue }
            }
            Log.i(TAG, "Fenêtre d'extension cachée : « ${text.take(160)} »")
            layouts[root] = saveLayout(root)
            hidden.add(root)
            hide(activity, root)
        }
    }

    /** Panneaux posés par une extension directement sur l'écran de l'appli, sans fenêtre. */
    private fun scanOverlays(decor: View) {
        val content = decor.findViewById<ViewGroup>(android.R.id.content) ?: return
        for (i in 0 until content.childCount) {
            val v = content.getChildAt(i)
            if (v in seen || (v.visibility != View.VISIBLE && v in hidden) || containsCompose(v)) continue
            if (userActions.get() > 0 && v !in hidden && containsWebView(v) && !isPromo(textOf(v))) { seen.add(v); continue }
            if (v !in hidden) Log.i(TAG, "Panneau d'extension caché (${v.javaClass.name}) : « ${textOf(v).take(160)} »")
            hidden.add(v)
            v.visibility = View.INVISIBLE
        }
    }

    private fun isPromo(text: String) = PROMO.findAll(text).map { it.value.lowercase() }.distinct().count() >= 2

    /** Fenêtres ouvertes pendant une action de l'utilisateur : leur page de vérification peut arriver après. */
    private val duringAction = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))

    /** Mise en page d'origine des fenêtres cachées. */
    private val layouts = Collections.synchronizedMap(WeakHashMap<View, WindowManager.LayoutParams?>())

    private fun saveLayout(root: View): WindowManager.LayoutParams? =
        (root.layoutParams as? WindowManager.LayoutParams)?.let { WindowManager.LayoutParams().apply { copyFrom(it) } }

    /** Vérification utile : réaffichée telle qu'elle était. */
    private fun restore(activity: Activity, root: View, saved: WindowManager.LayoutParams?) {
        root.visibility = View.VISIBLE
        if (saved != null) runCatching { activity.windowManager.updateViewLayout(root, saved) }
            .onFailure { Log.w(TAG, "Réaffichage incomplet : $it") }
    }

    /** Fenêtres et panneaux déjà cachés : surveillés au cas où l'extension les réaffiche. */
    private val hidden = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))

    /** Fenêtres dont la fermeture a déjà été demandée (certaines la refusent : elles restent cachées). */
    private val closing = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))

    /**
     * Ferme le Dialog comme la touche Retour : laissé ouvert, il gardait son extension en mémoire
     * (10 fenêtres cachées après une récolte). Le Dialog se ferme lui-même, donc sans plantage.
     */
    private fun close(root: View) {
        runCatching {
            val t = android.os.SystemClock.uptimeMillis()
            for (a in intArrayOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
                root.dispatchKeyEvent(android.view.KeyEvent(t, t, a, android.view.KeyEvent.KEYCODE_BACK, 0))
            }
        }.onFailure { Log.w(TAG, "Fermeture : $it") }
    }

    private fun mute(lp: WindowManager.LayoutParams) {
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
        lp.alpha = 0f
        lp.windowAnimations = 0
    }

    /** Masquée plutôt que retirée : si l'extension la ferme plus tard (dismiss), pas de plantage. */
    private fun hide(activity: Activity, root: View) {
        root.visibility = View.GONE
        runCatching {
            val lp = root.layoutParams as WindowManager.LayoutParams
            mute(lp)
            lp.width = 0
            lp.height = 0
            activity.windowManager.updateViewLayout(root, lp)
        }.onFailure { Log.w(TAG, "Masquage incomplet : $it") }
    }

    /** Racines de toutes les fenêtres de l'appli. API publique depuis Android 10, réflexion avant. */
    @Suppress("UNCHECKED_CAST")
    private fun rootViews(): List<View> = runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            android.view.inspector.WindowInspector.getGlobalWindowViews()
        } else {
            val cls = Class.forName("android.view.WindowManagerGlobal")
            val global = cls.getMethod("getInstance").invoke(null)
            val field = cls.getDeclaredField("mViews").apply { isAccessible = true }
            ArrayList(field.get(global) as List<View>)
        }
    }.getOrElse {
        Log.w(TAG, "Liste des fenêtres indisponible : $it")
        emptyList()
    }

    private fun containsCompose(view: View): Boolean = anyView(view) { it is AbstractComposeView }
    private fun containsWebView(view: View): Boolean = anyView(view) { it is WebView }

    private fun anyView(view: View, test: (View) -> Boolean): Boolean {
        if (test(view)) return true
        if (view is ViewGroup) for (i in 0 until view.childCount) if (anyView(view.getChildAt(i), test)) return true
        return false
    }

    /** Textes visibles de la fenêtre (titres, boutons, descriptions). */
    private fun textOf(view: View): String {
        val out = StringBuilder()
        fun walk(v: View) {
            if (v is TextView) v.text?.let { out.append(it).append(' ') }
            v.contentDescription?.let { out.append(it).append(' ') }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        runCatching { walk(view) }
        return out.toString().replace(Regex("\\s+"), " ").trim()
    }
}
