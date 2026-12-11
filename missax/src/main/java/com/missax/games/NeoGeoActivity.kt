package com.missax.games

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.hardware.input.InputManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.missax.R
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.LibretroDroid
import com.swordfish.libretrodroid.ShaderConfig
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.Date
import java.text.DateFormat
import android.widget.Toast

/**
 * Écran de jeu Neo Geo : moteur natif Geolith (via LibretroDroid), plein écran, hors ligne.
 *
 * Le moteur, le BIOS et le jeu ont été téléchargés et vérifiés par [Games]. Rien ne
 * passe par une WebView : c'est ce qui permet de tenir 60 images/s sur les petites TV.
 *
 * Commandes :
 *  - **manette** (Bluetooth ou à fil) : croix, stick gauche ou croix « HAT » = directions ;
 *    boutons bas / droite / gauche / haut = A / B / C / D ; L1-L2 ou Select = pièce,
 *    R1-R2 ou Start = START ; deux manettes = deux joueurs ;
 *  - **télécommande** : flèches = croix, OK = A, touches 1 2 3 4 = A B C D (ou retour
 *    rapide = B, avance rapide / chaîne + = C, chaîne - = D), 5 = pièce,
 *    0 / Lecture / Menu = START, Retour = menu pause ;
 *  - **téléphone / tablette** : manette tactile ([NeoGeoTouchPad]), Retour = menu pause.
 * Les sauvegardes du jeu (SRAM) sont gardées à la sortie et rechargées au lancement suivant.
 * Menu pause : « Sauvegarder ici » garde l'état exact de la partie (niveau, vies, position),
 * « Reprendre ma sauvegarde » y revient, même après avoir quitté le jeu.
 */
class NeoGeoActivity : AppCompatActivity() {

    companion object {
        /** Délai maximal avant la première image du jeu (au-delà : message d'erreur). */
        private const val LAUNCH_TIMEOUT_MS = 45_000L
        private const val PREFS = "missa_neogeo"
        private const val KEY_IMAGE = "image_mode"
        private const val RATE_FRAMES = 30
        private const val IMAGE_AUTO = "auto"
        private const val IMAGE_SMOOTH = "smooth"
        private const val IMAGE_SHARP = "sharp"
        private const val EXTRA_ID = "missa_neogeo_game_id"
        private const val EXTRA_TITLE = "missa_neogeo_game_title"

        fun intent(context: Context, game: Games.Game): Intent =
            Intent(context, NeoGeoActivity::class.java)
                .putExtra(EXTRA_ID, game.id)
                .putExtra(EXTRA_TITLE, game.title)

        /** Touche de télécommande -> touche de manette envoyée au jeu (null : non utilisée). */
        internal fun remoteToPad(keyCode: Int): Int? = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> keyCode
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> KeyEvent.KEYCODE_BUTTON_B // A
            // Télécommandes sans chiffres : touches de lecture et de chaîne pour B, C et D.
            KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2,
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> KeyEvent.KEYCODE_BUTTON_A // B
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PROG_YELLOW -> KeyEvent.KEYCODE_BUTTON_Y // C
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4,
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PROG_BLUE -> KeyEvent.KEYCODE_BUTTON_X // D
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5,
            KeyEvent.KEYCODE_PROG_RED -> KeyEvent.KEYCODE_BUTTON_SELECT // pièce
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_PROG_GREEN -> KeyEvent.KEYCODE_BUTTON_START
            else -> null
        }

        /**
         * Manette Bluetooth ou à fil : boutons physiques -> boutons Neo Geo, à la même place que
         * sur une manette d'arcade. Android nomme A le bouton du bas, B celui de droite, X celui
         * de gauche et Y celui du haut ; le cœur attend la disposition « RetroPad » (A et B, X et
         * Y inversés). Avant, la touche était transmise telle quelle : le bouton du bas donnait B.
         * Gâchettes : L1/L2 = pièce (beaucoup de manettes n'ont pas de Select), R1/R2 = START.
         */
        internal fun gamepadToPad(code: Int): Int? = when (code) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B // bas    -> A
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A // droite -> B
            KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y // gauche -> C
            KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X // haut   -> D
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_SELECT -> KeyEvent.KEYCODE_BUTTON_SELECT
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_START -> KeyEvent.KEYCODE_BUTTON_START
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> code
            else -> null
        }
    }

    private var retroView: GLRetroView? = null
    private var touchPad: NeoGeoTouchPad? = null
    private lateinit var status: TextView
    private var game: Games.Game? = null
    private var sramFile: File? = null
    /** Sauvegarde rapide (état complet de la partie), une par jeu. */
    private var stateFile: File? = null
    private var started = false

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = showPauseMenu()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Langue de l'application : appliquée par AppCompat (setApplicationLocales).
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onBackPressedDispatcher.addCallback(this, backCallback)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            text = getString(R.string.neogeo_starting, intent.getStringExtra(EXTRA_TITLE).orEmpty())
        }
        setContentView(root)
        enterImmersiveMode()
        // Radio, musique ou podcast en cours : la priorité audio prise par le jeu les met en
        // pause (le son du jeu passe par le moteur, hors du lecteur de l'application).
        requestGameAudioFocus()

        val catalogue = Games.cachedCatalogue(this)
        val g = catalogue?.games?.firstOrNull { it.id == intent.getStringExtra(EXTRA_ID) }
        val engine = catalogue?.engineForDevice()
        val bios = catalogue?.requiredBios
        if (catalogue == null || g == null || engine == null || bios == null ||
            !Games.isGameInstalled(this, catalogue, g)
        ) {
            fail(getString(R.string.neogeo_not_installed))
            root.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            return
        }
        game = g

        // Le moteur a été téléchargé et vérifié (SHA-256) par Games, puis mis en lecture seule.
        try {
            LibretroDroid.loadNative(Games.frontendFile(this, engine).absolutePath)
        } catch (e: Throwable) {
            root.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            fail(getString(R.string.neogeo_engine_error))
            return
        }

        // 4.9.3 demandait ici à l'écran de passer en 60 Hz avant de lancer le jeu (retiré en
        // 4.9.5 : un téléviseur met plusieurs secondes à changer de mode, écran noir pendant ce
        // temps). Le blocage sur « Lancement… » venait, lui, de l'accolade corrigée plus bas.
        root.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        fun startGame(screenHz: Float?) {
            if (isFinishing || isDestroyed) return
            (status.parent as? ViewGroup)?.removeView(status)
            val smooth = isSmoothMode()
            val saves = Games.savesDir(this)
            sramFile = File(saves, g.id + ".srm")
            stateFile = File(saves, g.id + ".state")
            val data = GLRetroViewData(this).apply {
                coreFilePath = Games.coreFile(this@NeoGeoActivity, engine).absolutePath
                gameFilePath = Games.gameFile(this@NeoGeoActivity, g).absolutePath
                systemDirectory = Games.biosDir(this@NeoGeoActivity).absolutePath
                savesDirectory = saves.absolutePath
                variables = arrayOf(
                    Variable("geolith_system_type", catalogue.mode),
                    // Mode arcade : parties gratuites, pas besoin d'insérer des pièces.
                    Variable("geolith_freeplay", "on"),
                    Variable("geolith_memcard", "on")
                )
                saveRAMState = sramFile?.takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }
                // Mode fluide (box TV, téléviseurs, petits appareils) : pas de filtre d'image calculé
                // par la puce graphique, images identiques non redessinées, son sans latence minimale.
                shader = if (smooth) ShaderConfig.Default else ShaderConfig.Sharp
                skipDuplicateFrames = smooth
                preferLowLatencyAudio = !smooth
                rumbleEventsEnabled = false
                screenRefreshRate = screenHz
            }
            val view = GLRetroView(this, data)
            retroView = view
            if (smooth) lightenRendering(view)
            lifecycle.addObserver(view)
            root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            view.isFocusable = true
            view.isFocusableInTouchMode = true
            view.requestFocus()

            val touchscreen = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
            if (touchscreen && !isTvDevice()) {
                val pad = NeoGeoTouchPad(this) { key, pressed ->
                    retroView?.sendKeyEvent(if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, key, 0)
                }
                touchPad = pad
                root.addView(pad, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                // Manette déjà branchée : pas de manette tactile par-dessus le jeu.
                if (hasGamepad()) pad.isVisible = false
            }
            root.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

            lifecycleScope.launch {
                view.getGLRetroEvents().first { it is GLRetroView.GLRetroEvents.FrameRendered }
                started = true
                status.isVisible = false
            }
            // Garde-fou : aucune image au bout de 45 s = le jeu ne démarrera pas. Message au lieu
            // d'un écran « Lancement… » figé pour toujours.
            lifecycleScope.launch {
                kotlinx.coroutines.delay(LAUNCH_TIMEOUT_MS)
                if (!started && !isFinishing && !isDestroyed) {
                    fail(getString(R.string.neogeo_launch_timeout))
                }
            }
            lifecycleScope.launch {
                val code = view.getGLRetroErrors().first()
                fail(
                    when (code) {
                        GLRetroView.ERROR_LOAD_GAME -> getString(R.string.neogeo_load_error, bios.fileName)
                        GLRetroView.ERROR_LOAD_LIBRARY -> getString(R.string.neogeo_engine_error)
                        GLRetroView.ERROR_GL_NOT_COMPATIBLE -> getString(R.string.neogeo_gl_error)
                        else -> getString(R.string.neogeo_generic_error, code)
                    }
                )
            }
        }
        // 4.9.3 et 4.9.4 : une accolade mal placée mettait cet appel À L'INTÉRIEUR de
        // startGame(), qui n'était donc jamais exécutée : écran « Lancement… » figé, moteur
        // jamais chargé. L'appel est maintenant bien dans onCreate.
        measureScreenRate { startGame(it) }
    }

    /**
     * Vraie fréquence de l'écran, mesurée sur une demi-seconde. Des téléviseurs annoncent 60 Hz et
     * affichent en 50 Hz : le moteur, calé sur l'écran, jouait alors 15 % trop lentement. null =
     * mesure conforme à l'annonce (ou douteuse) : on garde la valeur du système.
     */
    private fun measureScreenRate(done: (Float?) -> Unit) {
        val stamps = ArrayList<Long>(RATE_FRAMES + 1)
        android.view.Choreographer.getInstance().postFrameCallback(object : android.view.Choreographer.FrameCallback {
            override fun doFrame(t: Long) {
                stamps += t
                if (stamps.size <= RATE_FRAMES) {
                    android.view.Choreographer.getInstance().postFrameCallback(this)
                    return
                }
                // Médiane : une image manquée pendant le lancement ne fausse pas la mesure.
                val gap = stamps.zipWithNext { a, b -> b - a }.sorted()[RATE_FRAMES / 2]
                val hz = 1e9f / gap
                @Suppress("DEPRECATION")
                val announced = windowManager.defaultDisplay.refreshRate
                android.util.Log.i("MissaXGame", "Écran : $announced Hz annoncés, $hz Hz mesurés")
                done(hz.takeIf { it in 45f..55f && announced - it > 5f })
            }
        })
    }

    private fun fail(message: String) {
        // Le message est dans la fenêtre : pas de doublon derrière elle.
        status.isVisible = false
        status.text = message
        AlertDialog.Builder(this)
            .setTitle(R.string.universe_games_title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
            .show()
    }

    private fun enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode() else touchPad?.releaseAll()
    }

    private fun isFromGamepad(event: KeyEvent): Boolean {
        val src = event.source
        return (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val view = retroView ?: return super.dispatchKeyEvent(event)
        val code = event.keyCode
        // Bouton Home / Mode de la manette : menu pause, comme Retour.
        if (code == KeyEvent.KEYCODE_BUTTON_MODE || code == KeyEvent.KEYCODE_BACK) {
            return super.dispatchKeyEvent(event)
        }
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) {
            return super.dispatchKeyEvent(event)
        }
        // Manette : on transmet la touche telle quelle (A/B/X/Y, croix, Start, Select...).
        if (isFromGamepad(event) && (KeyEvent.isGamepadButton(code) || code in DPAD_KEYS)) {
            // Vraie manette utilisée : la manette tactile ne sert plus et cache le jeu.
            hideTouchPad()
            val mapped = gamepadToPad(code)
            if (mapped != null && event.repeatCount == 0) {
                view.sendKeyEvent(event.action, mapped, playerPort(event.device))
            }
            return true
        }
        // Télécommande ou clavier.
        val mapped = remoteToPad(code) ?: return super.dispatchKeyEvent(event)
        if (event.repeatCount == 0) view.sendKeyEvent(event.action, mapped, 0)
        return true
    }

    /** Deux manettes = deux joueurs (Neo Geo : jeux de combat à deux). Tactile et télécommande : joueur 1. */
    private fun playerPort(device: InputDevice?): Int {
        val n = device?.controllerNumber ?: 0
        return if (n >= 2) 1 else 0
    }

    /** Directions envoyées par le stick ou la croix « HAT » de chaque manette (par joueur). */
    private val motionDirections = HashMap<Int, Set<Int>>()

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val view = retroView ?: return super.dispatchGenericMotionEvent(event)
        val src = event.source
        val isJoystick = (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        if (!isJoystick || event.actionMasked != MotionEvent.ACTION_MOVE) {
            return super.dispatchGenericMotionEvent(event)
        }
        // Croix « HAT » (beaucoup de manettes Bluetooth) ou stick gauche, au-delà de la moitié
        // de sa course : le Neo Geo n'a qu'une croix, le stick la remplace.
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val stickX = event.getAxisValue(MotionEvent.AXIS_X)
        val stickY = event.getAxisValue(MotionEvent.AXIS_Y)
        val x = if (kotlin.math.abs(hatX) > 0.5f) hatX else stickX
        val y = if (kotlin.math.abs(hatY) > 0.5f) hatY else stickY
        val wanted = buildSet {
            if (x < -0.5f) add(KeyEvent.KEYCODE_DPAD_LEFT)
            if (x > 0.5f) add(KeyEvent.KEYCODE_DPAD_RIGHT)
            if (y < -0.5f) add(KeyEvent.KEYCODE_DPAD_UP)
            if (y > 0.5f) add(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        val port = playerPort(event.device)
        val before = motionDirections[port].orEmpty()
        (before - wanted).forEach { view.sendKeyEvent(KeyEvent.ACTION_UP, it, port) }
        (wanted - before).forEach { view.sendKeyEvent(KeyEvent.ACTION_DOWN, it, port) }
        motionDirections[port] = wanted
        if (wanted.isNotEmpty()) hideTouchPad()
        return true
    }

    private fun hideTouchPad() {
        touchPad?.let { if (it.isVisible) { it.releaseAll(); it.isVisible = false } }
    }

    private fun hasGamepad(): Boolean = InputDevice.getDeviceIds().any { id ->
        val d = InputDevice.getDevice(id) ?: return@any false
        val s = d.sources
        !d.isVirtual && ((s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)
    }

    /** Manette débranchée ou éteinte : la manette tactile revient. */
    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {}
        override fun onInputDeviceChanged(deviceId: Int) {}
        override fun onInputDeviceRemoved(deviceId: Int) {
            if (!hasGamepad()) touchPad?.isVisible = true
        }
    }

    override fun onStart() {
        super.onStart()
        // Récolte du catalogue en pause pendant la partie : elle prend processeur et mémoire (jeu saccadé).
        com.missax.core.catalog.Catalog.pauseForPlayback(true)
        com.missax.core.universe.Universes.hold(true)
        (getSystemService(INPUT_SERVICE) as? InputManager)?.registerInputDeviceListener(inputListener, null)
    }

    override fun onStop() {
        (getSystemService(INPUT_SERVICE) as? InputManager)?.unregisterInputDeviceListener(inputListener)
        com.missax.core.catalog.Catalog.pauseForPlayback(false)
        com.missax.core.universe.Universes.hold(false)
        super.onStop()
    }

    private val DPAD_KEYS = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT
    )

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_MODE) {
            showPauseMenu()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun showPauseMenu() {
        val view = retroView
        if (view == null || !started) {
            finish()
            return
        }
        touchPad?.releaseAll()
        // Pause : le jeu avance image par image dans le rendu GL ; arrêter le rendu l'arrête.
        view.audioEnabled = false
        view.onPause()
        val saved = stateFile?.takeIf { it.isFile && it.length() > 0 }
        val options = buildList<Pair<String, () -> Unit>> {
            add(getString(R.string.neogeo_resume) to { })
            // Rendu arrêté (onPause ci-dessus) : l'état se lit et s'écrit directement, sans
            // attendre le fil du jeu (même principe que la SRAM dans saveSram).
            add(getString(R.string.neogeo_save_state) to { saveState() })
            if (saved != null) {
                val whenText = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(saved.lastModified()))
                add(getString(R.string.neogeo_load_state, whenText) to { loadState(saved) })
            }
            // La réinitialisation passe par le fil du jeu : il doit tourner à nouveau.
            add(getString(R.string.neogeo_restart) to {
                view.onResume()
                view.audioEnabled = true
                view.reset()
            })
            add(getString(R.string.neogeo_controls) to { showControls() })
            add(getString(R.string.neogeo_image_mode) to { showImageMode() })
            add(getString(R.string.neogeo_quit) to { quitGame() })
        }
        AlertDialog.Builder(this)
            .setTitle(game?.title)
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .setOnDismissListener {
                if (!isFinishing) {
                    view.onResume()
                    view.audioEnabled = true
                    view.requestFocus()
                }
            }
            .show()
    }

    private fun saveState() {
        val view = retroView ?: return
        val file = stateFile ?: return
        val ok = runCatching {
            val bytes = view.serializeState(useEmulationThread = false)
            if (bytes.isEmpty()) return@runCatching false
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(file)
        }.getOrDefault(false)
        Toast.makeText(this, if (ok) R.string.neogeo_state_saved else R.string.neogeo_state_error, Toast.LENGTH_SHORT).show()
    }

    private fun loadState(file: File) {
        val view = retroView ?: return
        val ok = runCatching {
            view.unserializeState(file.readBytes(), useEmulationThread = false)
        }.getOrDefault(false)
        Toast.makeText(this, if (ok) R.string.neogeo_state_loaded else R.string.neogeo_state_error, Toast.LENGTH_SHORT).show()
    }

    /**
     * Allège le rendu sur box TV, téléviseurs et petits appareils :
     * - image calculée en 720p au plus (540p sous 1,3 Go) puis agrandie par l'écran, sans coût :
     *   la Neo Geo affiche 320 x 224, inutile de faire dessiner 1080p ou 4K à une petite puce
     *   graphique qui partage souvent sa mémoire avec le système ;
     * - fil du jeu en priorité d'affichage ;
     * - mode « performances soutenues » d'Android quand l'appareil le propose (pas de baisse de
     *   fréquence brutale du processeur après quelques minutes).
     */
    private fun lightenRendering(view: GLRetroView) {
        runCatching {
            val metrics = resources.displayMetrics
            val w = maxOf(metrics.widthPixels, metrics.heightPixels)
            val h = minOf(metrics.widthPixels, metrics.heightPixels)
            val maxH = if (com.missax.core.Prefs.lightDevice) 540 else 720
            if (h > maxH && w > 0) {
                view.holder.setFixedSize(w * maxH / h, maxH)
            }
        }
        runCatching {
            view.queueEvent { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) }
        }
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                if (pm?.isSustainedPerformanceModeSupported == true) window.setSustainedPerformanceMode(true)
            }
        }
    }

    /**
     * Mode d'image : « fluide » (aucun filtre, recommandé sur box TV et téléviseurs) ou « net »
     * (filtre de netteté, pour téléphones et appareils puissants). Choix gardé par appareil ;
     * sans choix, l'application décide (voir [isSmoothMode]).
     */
    private fun showImageMode() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val labels = arrayOf(
            getString(R.string.neogeo_image_auto),
            getString(R.string.neogeo_image_smooth),
            getString(R.string.neogeo_image_sharp)
        )
        val values = arrayOf(IMAGE_AUTO, IMAGE_SMOOTH, IMAGE_SHARP)
        val current = values.indexOf(prefs.getString(KEY_IMAGE, IMAGE_AUTO)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.neogeo_image_mode)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                prefs.edit().putString(KEY_IMAGE, values[which]).apply()
                // Le filtre change tout de suite ; le reste au prochain lancement du jeu.
                retroView?.shader = if (isSmoothMode()) ShaderConfig.Default else ShaderConfig.Sharp
                dialog.dismiss()
            }
            .show()
    }

    /**
     * Vrai si le jeu doit tourner en mode fluide. Choix de l'utilisateur d'abord ; sinon fluide
     * sur téléviseur et box TV (puce graphique souvent faible, image agrandie en 1080p ou 4K),
     * sur appareil léger (moins de 1,3 Go) et sur système 32 bits.
     */
    private fun isSmoothMode(): Boolean {
        when (getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_IMAGE, IMAGE_AUTO)) {
            IMAGE_SMOOTH -> return true
            IMAGE_SHARP -> return false
        }
        return isTvDevice() || com.missax.core.Prefs.lightDevice || android.os.Build.SUPPORTED_64_BIT_ABIS.isEmpty()
    }

    /** Téléviseur, box TV ou appareil sans écran tactile. */
    private fun isTvDevice(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            // Box S96 & co : déclarent un écran tactile, mais sont en mode télévision.
            packageManager.hasSystemFeature("android.hardware.type.television") ||
            (getSystemService(UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

    private fun showControls() {
        AlertDialog.Builder(this)
            .setTitle(R.string.neogeo_controls)
            .setMessage(R.string.neogeo_controls_text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /**
     * Garde la sauvegarde du jeu. Le rendu GL est d'abord arrêté (GLSurfaceView.onPause attend
     * que le fil du jeu soit à l'arrêt) : la lecture de la SRAM se fait alors directement, sans
     * attendre un fil suspendu (ce qui bloquerait l'écran).
     */
    private fun saveSram() {
        val view = retroView ?: return
        val file = sramFile ?: return
        if (!started) return
        view.onPause()
        runCatching {
            val bytes = view.serializeSRAM(useEmulationThread = false)
            if (bytes.isNotEmpty()) {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(file)
            }
        }
    }

    private fun quitGame() {
        saveSram()
        finish()
    }

    override fun onPause() {
        saveSram()
        super.onPause()
    }

    private var audioFocusRequest: android.media.AudioFocusRequest? = null

    /**
     * Le moteur du jeu joue le son lui-même, sans prévenir Android : les autres applications
     * (et le lecteur audio de MISSA) continuaient de jouer. On prend la priorité audio pour la
     * durée du jeu ; elle est rendue en quittant.
     */
    private fun requestGameAudioFocus() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val request = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_GAME)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setOnAudioFocusChangeListener { }
                    .build()
                audioFocusRequest = request
                am.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.AUDIOFOCUS_GAIN)
            }
        }
    }

    override fun onDestroy() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am?.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am?.abandonAudioFocus(null)
            }
        }
        super.onDestroy()
    }
}
