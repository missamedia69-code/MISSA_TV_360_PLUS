package com.missax.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import com.missax.core.live.Epg
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.XKeys
import com.missax.core.live.Channel
import com.missax.core.player.Links
import com.missax.core.player.XPlayer
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Fenêtre de l'activité (image dans l'image). */
object XWindow {
    var pip by mutableStateOf(false)
}

/**
 * Lecteur plein écran (cahier des charges, section 7).
 * TV : OK = contrôles ; gauche / droite = ±10 s ; haut / bas en direct = zapping ;
 * haut (film) ou MENU = menu du lecteur. Téléphone : double tape ±10 s, glisser à gauche
 * = luminosité, à droite = volume, horizontal = avancer.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(zap: List<Channel>?) {
    val context = LocalContext.current
    val state by XPlayer.state.collectAsState()
    val live = zap != null
    val channel = if (live) LiveZap.current else null
    val tv = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val narrow = !tv && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600

    var banner by remember { mutableIntStateOf(0) } // incrémenté = bandeau ré-affiché
    var bannerVisible by remember { mutableStateOf(true) }
    var typed by remember { mutableStateOf("") }
    var view by remember { mutableStateOf<PlayerView?>(null) }
    var controls by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var channelList by remember { mutableStateOf(false) }
    var menuTab by remember { mutableIntStateOf(0) }
    // TV, films et séries : notre propre barre (OK), à la place des commandes du lecteur intégré.
    val tvVod = tv && !live
    var tvBar by remember { mutableStateOf(false) }
    var poke by remember { mutableIntStateOf(0) } // une touche relance le délai d'effacement
    var locked by remember { mutableStateOf(false) }
    var unlockHint by remember { mutableIntStateOf(0) }
    var flash by remember { mutableStateOf<String?>(null) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var nextCancelled by remember(state.meta?.dataUrl) { mutableStateOf(false) }

    LaunchedEffect(banner, channel) {
        bannerVisible = true
        delay(4_000)
        bannerVisible = false
    }
    LaunchedEffect(tvBar, poke, menu) {
        if (!tvBar || menu) return@LaunchedEffect
        delay(6_000)
        while (!XPlayer.player(context).playWhenReady) delay(500) // en pause, la barre reste
        tvBar = false
    }
    androidx.activity.compose.BackHandler(enabled = tvBar && !menu) { tvBar = false }
    LaunchedEffect(flash) { if (flash != null) { delay(900); flash = null } }
    // En quittant le lecteur, l'appli retrouve la rotation automatique.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { (context as? android.app.Activity)?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    // Numéro tapé : la chaîne change 1,5 s après le dernier chiffre.
    LaunchedEffect(typed) {
        if (typed.isEmpty()) return@LaunchedEffect
        delay(1_500)
        typed.toIntOrNull()?.let { LiveZap.jump(it) }
        typed = ""
    }
    // Lecteur externe (réglage) : films et séries s'ouvrent dans VLC, MX Player...
    LaunchedEffect(state.sources.firstOrNull()?.url) {
        val src = state.sources.firstOrNull() ?: return@LaunchedEffect
        if (!PlayerPrefs.external || live || state.meta == null || state.audio != null || src.offline || src.audioUrl != null) return@LaunchedEffect
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(android.net.Uri.parse(src.url), if (src.kind == com.missax.core.player.XSource.Kind.HLS) "application/x-mpegURL" else "video/*")
            .putExtra("title", state.title)
            .putExtra("headers", (src.headers + listOfNotNull(src.referer?.let { "Referer" to it })).flatMap { listOf(it.key, it.value) }.toTypedArray())
        val ok = runCatching { context.startActivity(android.content.Intent.createChooser(intent, state.title)) }.isSuccess
        if (ok) { XPlayer.stop(); Nav.back() }
    }
    // Épisode suivant : compte à rebours dans les 15 dernières secondes.
    LaunchedEffect(state.meta?.dataUrl, nextCancelled) {
        countdown = null
        if (live || nextCancelled || !PlayerPrefs.autoNext) return@LaunchedEffect
        while (true) {
            delay(1_000)
            if (XPlayer.state.value.meta?.next == null) continue
            val dur = XPlayer.duration()
            val left = dur - XPlayer.position()
            if (XPlayer.ended() || (dur > 60_000 && left <= 1_000)) {
                countdown = null
                Links.playNext(context)
                return@LaunchedEffect
            }
            countdown = if (dur > 60_000 && left <= 15_000) (left / 1000).toInt() else null
        }
    }

    DisposableEffect(live) {
        var openedByOk = false
        XKeys.handler = handler@{ event ->
            val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            // Le relâchement de l'appui qui a ouvert la barre ne doit pas mettre en pause.
            if (ok && openedByOk && (event.action == KeyEvent.ACTION_UP || event.repeatCount > 0)) {
                if (event.action == KeyEvent.ACTION_UP) openedByOk = false
                return@handler true
            }
            if (event.action != KeyEvent.ACTION_DOWN || menu || channelList) return@handler false
            if (tvVod && tvBar) {
                poke++
                if (event.keyCode == KeyEvent.KEYCODE_MENU) { menuTab = 0; menu = true; return@handler true }
                return@handler event.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT && Links.playNext(context)
            }
            // Plus rien à lire : les touches vont aux boutons affichés.
            if (tvVod && XPlayer.state.value.failed && event.keyCode != KeyEvent.KEYCODE_MENU) return@handler false
            val controllerShown = view?.isControllerFullyVisible == true
            when (event.keyCode) {
                // OK : nom, avancement et boutons. Le lecteur n'a pas toujours le focus de la
                // télécommande (la touche se perdait) : on affiche la barre et on le lui donne.
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    val v = view
                    if (tvVod && countdown == null && !XPlayer.state.value.failed) { openedByOk = true; tvBar = true; true }
                    else if (tvVod || v == null || controllerShown || locked || countdown != null || XPlayer.state.value.failed) false
                    else {
                        v.requestFocus()
                        v.showController()
                        v.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_play_pause)?.requestFocus()
                        true
                    }
                }
                KeyEvent.KEYCODE_CHANNEL_UP -> if (live) { LiveZap.step(+1); banner++; true } else false
                KeyEvent.KEYCODE_CHANNEL_DOWN -> if (live) { LiveZap.step(-1); banner++; true } else false
                KeyEvent.KEYCODE_DPAD_UP -> when {
                    controllerShown -> false
                    live -> { LiveZap.step(+1); banner++; true }
                    tvVod && (countdown != null || XPlayer.state.value.failed) -> false
                    else -> { menuTab = 0; menu = true; true }
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (tvVod && countdown == null && !XPlayer.state.value.failed) { tvBar = true; true } else if (live && !controllerShown) { LiveZap.step(-1); banner++; true } else false
                KeyEvent.KEYCODE_DPAD_LEFT -> when {
                    controllerShown -> false
                    live -> { channelList = true; true } // liste des chaînes + guide
                    else -> { XPlayer.seekBy(-PlayerPrefs.seekMs); flash = "−${PlayerPrefs.seekMs / 1000} s"; banner++; true }
                }
                KeyEvent.KEYCODE_GUIDE -> if (live) { channelList = true; true } else false
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!live && !controllerShown) { XPlayer.seekBy(PlayerPrefs.seekMs); flash = "+${PlayerPrefs.seekMs / 1000} s"; banner++; true } else false
                KeyEvent.KEYCODE_MENU -> { menuTab = 0; menu = true; true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> if (!live) Links.playNext(context) else { LiveZap.step(+1); true }
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (live) {
                    typed = (typed + (event.keyCode - KeyEvent.KEYCODE_0)).takeLast(5); true
                } else false
                KeyEvent.KEYCODE_INFO -> { banner++; true }
                else -> false
            }
        }
        onDispose { XKeys.handler = null }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = XPlayer.player(ctx)
                    keepScreenOn = true
                    if (tvVod) { isFocusable = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS }
                    setShowSubtitleButton(true)
                    setShowPreviousButton(false)
                    setShowNextButton(false)
                    controllerShowTimeoutMs = 4_000
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    resizeMode = PlayerPrefs.resizeMode
                    PlayerPrefs.applySubtitles(this)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                        controls = v == android.view.View.VISIBLE
                        if (controls) banner++
                    })
                    view = this
                }
            },
            update = {
                it.useController = !tvVod && !locked && !XWindow.pip
                // Le rouage du bas doublait « Options » de la barre du haut : retiré.
                it.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_settings)?.visibility = android.view.View.GONE
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.player = null },
        )

        // Gestes du téléphone (contrôles masqués) et écran verrouillé.
        if (!tv && !XWindow.pip && (!controls || locked)) {
            Gestures(live, locked, view, onFlash = { flash = it }, onLockedTap = { unlockHint++ })
        }

        if (state.sources.isEmpty() && !state.failed) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = XColors.Accent)
        }
        if (state.failed) {
            Column(
                Modifier.align(Alignment.Center).background(Color(0xCC000000), RoundedCornerShape(8.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.all_failed), color = Color.White, fontSize = 18.sp)
                if (state.meta != null) {
                    // Télécommande : le bouton est prêt, OK relance tout de suite.
                    val retry = remember { androidx.compose.ui.focus.FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { retry.requestFocus() } }
                    XButton(stringResource(R.string.reload_links), modifier = Modifier.focusRequester(retry)) { Links.reload(context) }
                }
            }
        }
        flash?.let {
            Text(
                it, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center).background(Color(0x99000000), RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
        if (XWindow.pip) return@Box

        if ((bannerVisible || typed.isNotEmpty() || controls) && !locked) {
            if (live && channel != null) {
                // Téléphone en portrait : sous la rangée « Options », pas dessous.
                // Sous la barre du haut quand elle est affichée (deux étages en portrait).
                ChannelBanner(channel, typed, Modifier.align(Alignment.TopStart)
                    .padding(top = if (controls) (if (narrow) 128.dp else 72.dp) else 0.dp))
                Column(
                    Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ZapButton("▲") { LiveZap.step(+1); banner++ }
                    ZapButton("▼") { LiveZap.step(-1); banner++ }
                }
            }
        }
        if (live && channelList && !locked) {
            ChannelOverlay(onClose = { channelList = false }) { ch ->
                LiveZap.tune(ch)
                channelList = false
                banner++
            }
        }
        // Barre du haut (demande du propriétaire) : fond en dégradé sur toute la largeur,
        // retour et titre à gauche, puis les actions en vraies icônes avec leur libellé
        // dessous (cibles de 56 dp). Téléphone en portrait : les actions passent sur une
        // seconde ligne, réparties sur toute la largeur.
        val canDownload = !live && !com.missax.core.Profiles.kidsMode && com.missax.core.downloads.Downloads.canDownload(state.meta, state.current)
        val dl by com.missax.core.downloads.Downloads.items.collectAsState()
        val dlId = state.meta?.let { com.missax.core.downloads.Downloads.idFor(it) }
        val have = dlId != null && dl.any { it.id == dlId || it.id == "${dlId}_live" }
        fun download() {
            val m = state.meta; val src = state.current
            if (have || m == null || src == null) return
            // Direct : enregistré au fur et à mesure, terminé à la fin du direct.
            val isLive = XPlayer.player(context).isCurrentMediaItemLive
            com.missax.core.downloads.Downloads.add(context, m, src, live = isLive)
            android.widget.Toast.makeText(
                context,
                if (isLive) context.getString(R.string.dl_live_started, m.title) else context.getString(R.string.dl_queued, m.title),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
        if (tvVod && countdown == null && !state.failed && (tvBar || bannerVisible)) {
            androidx.compose.runtime.key(tvBar) {
                TvPlayerBar(
                    state.title, state.notice, buttons = tvBar,
                    onNext = if (state.meta?.next != null) ({ Links.playNext(context); Unit }) else null,
                    onDownload = if (canDownload && !have) ({ download() }) else null,
                ) { t -> menuTab = t; menu = true }
            }
        }
        val showTop = !tvVod && !locked && (controls || (!live && (bannerVisible || typed.isNotEmpty())))
        if (showTop) {
            val actions: @Composable () -> Unit = {
                if (state.meta?.next != null) PlayerAction(R.drawable.ic_skip_next, stringResource(R.string.next_episode_short)) { Links.playNext(context) }
                if (canDownload) PlayerAction(if (have) R.drawable.ic_check else R.drawable.ic_download, stringResource(if (have) R.string.dl_added else R.string.dl_download)) { download() }
                PlayerAction(R.drawable.ic_settings, stringResource(R.string.player_menu)) { menu = true }
                if (!tv) PlayerAction(R.drawable.ic_rotate, stringResource(R.string.player_rotate)) {
                    // « Pivoter » (demande du propriétaire) : paysage ↔ portrait, sans dépendre de
                    // la rotation automatique du téléphone.
                    val act = context as? android.app.Activity
                    if (act != null) {
                        val landscape = act.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                        act.requestedOrientation = if (landscape) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                }
                if (!tv) PlayerAction(R.drawable.ic_lock, stringResource(R.string.player_lock)) { locked = true; view?.hideController() }
            }
            Column(
                Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xCC000000), Color(0x66000000), Color.Transparent)))
                    .statusBarsPadding().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!tv) PlayerAction(R.drawable.ic_arrow_back, null) {
                        (context as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed()
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp, end = 8.dp)) {
                        if (!live) {
                            Text(state.title, color = Color.White, fontSize = if (narrow) 16.sp else 18.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = if (narrow) 20.sp else 23.sp)
                            state.notice?.let { Text(it, color = Color(0xFFB0B8C4), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    if (controls && !narrow) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { actions() }
                }
                if (controls && narrow) Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) { actions() }
            }
        }
        if (locked) {
            var hintVisible by remember { mutableStateOf(true) }
            LaunchedEffect(unlockHint) { hintVisible = true; delay(3_000); hintVisible = false }
            if (hintVisible) ActionLink(stringResource(R.string.unlock), Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 16.dp)
                .background(Color(0x66000000), RoundedCornerShape(12.dp)), icon = "🔓") {
                locked = false
            }
        }
        countdown?.let { left ->
            val next = state.meta?.next
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 96.dp)
                    .background(Color(0xDD111111), RoundedCornerShape(12.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.next_episode, left), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                next?.let { Text(it.title, color = XColors.TextDim, fontSize = 13.sp, maxLines = 1) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    XButton(stringResource(R.string.play_now)) { Links.playNext(context) }
                    XButton(stringResource(R.string.cancel), primary = false) { nextCancelled = true }
                }
            }
        }
    }

    if (menu) PlayerMenu(live, view, menuTab) { menu = false }
}

/** Gestes : double tape ±10 s, luminosité (gauche), volume (droite), glisser pour avancer. */
@OptIn(UnstableApi::class)
@Composable
private fun Gestures(
    live: Boolean,
    locked: Boolean,
    view: PlayerView?,
    onFlash: (String) -> Unit,
    onLockedTap: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(locked, live) {
                detectTapGestures(
                    onTap = { if (locked) onLockedTap() else view?.showController() },
                    onDoubleTap = { off ->
                        if (locked || live) return@detectTapGestures
                        if (off.x < size.width / 2) { XPlayer.seekBy(-PlayerPrefs.seekMs); onFlash("−${PlayerPrefs.seekMs / 1000} s") }
                        else { XPlayer.seekBy(PlayerPrefs.seekMs); onFlash("+${PlayerPrefs.seekMs / 1000} s") }
                    },
                )
            }
            .pointerInput(locked, live) {
                if (locked) return@pointerInput
                var mode = 0 // 1 luminosité, 2 volume, 3 avance
                var start = Offset.Zero
                var total = Offset.Zero
                var startValue = 0f
                var seekStart = 0L
                detectDragGestures(
                    onDragStart = { start = it; total = Offset.Zero; mode = 0 },
                    onDragEnd = {
                        if (mode == 3) XPlayer.seekTo(seekStart + (total.x / size.width * 120_000).toLong())
                        mode = 0
                    },
                ) { change, drag ->
                    change.consume()
                    total += drag
                    if (mode == 0 && (abs(total.x) > 24 || abs(total.y) > 24)) {
                        mode = when {
                            abs(total.x) > abs(total.y) -> if (live) -1 else 3
                            start.x < size.width / 2 -> 1
                            else -> 2
                        }
                        startValue = when (mode) {
                            1 -> activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: 0.5f
                            2 -> audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            else -> 0f
                        }
                        seekStart = XPlayer.position()
                    }
                    val delta = -total.y / (size.height * 0.8f)
                    when (mode) {
                        1 -> {
                            val v = (startValue + delta).coerceIn(0.01f, 1f)
                            activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = v } }
                            onFlash(context.getString(R.string.brightness, (v * 100).toInt()))
                        }
                        2 -> {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val v = (startValue + delta).coerceIn(0f, 1f)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).toInt(), 0)
                            onFlash(context.getString(R.string.volume, (v * 100).toInt()))
                        }
                        3 -> {
                            val offset = (total.x / size.width * 120_000).toLong()
                            val sign = if (offset >= 0) "+" else "−"
                            onFlash("$sign${formatTime(abs(offset))}  →  ${formatTime((seekStart + offset).coerceAtLeast(0))}")
                        }
                    }
                }
            },
    )
}

@Composable
private fun ChannelBanner(ch: Channel, typed: String, modifier: Modifier) {
    Row(
        modifier.padding(24.dp).background(Color(0xCC000000), RoundedCornerShape(10.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            typed.ifEmpty { ch.number.toString() }, color = XColors.Accent,
            fontSize = 30.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(end = 16.dp),
        )
        if (ch.logo != null) {
            AsyncImage(ch.logo, null, modifier = Modifier.size(72.dp, 44.dp).padding(end = 14.dp))
        }
        Column(Modifier.widthIn(max = 560.dp)) {
            Text(ch.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            val guide by Epg.guide.collectAsState()
            guide.hashCode()
            val (now, next) = Epg.nowNext(ch)
            if (now != null) {
                Text(stringResource(R.string.epg_now, clock(now.start), clock(now.end), now.title),
                    color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ProgressLine(now.fraction(), Modifier.padding(vertical = 4.dp).width(320.dp))
            }
            if (next != null) {
                Text(stringResource(R.string.epg_next, clock(next.start), next.title),
                    color = XColors.TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                listOfNotNull(ch.group, ch.country).joinToString(" · ") + "   " + stringResource(R.string.zap_hint),
                color = XColors.TextDim, fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun ZapButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.size(56.dp).focusCard(shape, onClick = onClick).background(Color(0x99000000), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 22.sp)
    }
}

private val clockFormat = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
fun clock(ms: Long): String = clockFormat.format(ms)

/** Liste des chaînes en surimpression (flèche gauche) et guide de la chaîne focalisée. */
@Composable
private fun ChannelOverlay(onClose: () -> Unit, onPick: (Channel) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    val list = LiveZap.list.ifEmpty { listOfNotNull(LiveZap.current) }
    val start = list.indexOfFirst { it.url == LiveZap.current?.url }.coerceAtLeast(0)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(maxOf(start - 3, 0))
    var focused by remember { mutableStateOf(list.getOrNull(start)) }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val guide by Epg.guide.collectAsState()
    guide.hashCode()
    Row(Modifier.fillMaxSize().background(Color(0xB3000000))) {
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.width(380.dp).fillMaxHeight(), state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(list.size, key = { list[it].number }) { i ->
                val ch = list[i]
                val (now, _) = Epg.nowNext(ch)
                Row(
                    (if (i == start) Modifier.focusRequester(first) else Modifier)
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) focused = ch }
                        .focusCard(RoundedCornerShape(8.dp)) { onPick(ch) }
                        .background(if (ch.url == LiveZap.current?.url) XColors.SurfaceHigh else Color(0x66000000))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(ch.number.toString(), color = XColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
                    Box(Modifier.size(48.dp, 30.dp), contentAlignment = Alignment.Center) {
                        if (ch.logo != null) AsyncImage(ch.logo, null, Modifier.fillMaxSize())
                    }
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(ch.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        now?.let { Text(it.title, color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val ch = focused
            Text(stringResource(R.string.epg_title) + (ch?.let { " — " + it.name } ?: ""), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            val now = System.currentTimeMillis()
            val progs = Epg.programs(ch).filter { it.end > now }.take(12)
            if (progs.isEmpty()) Text(stringResource(R.string.epg_none), color = XColors.TextDim, fontSize = 15.sp)
            progs.forEach { p ->
                val current = now >= p.start
                Row {
                    Text(clock(p.start), color = if (current) XColors.Accent else XColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp))
                    Column {
                        Text(p.title, color = Color.White, fontSize = 15.sp, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (current) {
                            p.description?.let { Text(it, color = XColors.TextDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            ProgressLine(p.fraction(now), Modifier.padding(top = 4.dp).width(280.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Action de la barre du haut du lecteur : icône 24 dp, libellé court dessous, cible de 56 dp. */
@Composable
private fun PlayerAction(icon: Int, label: String?, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(min = 56.dp).focusCard(RoundedCornerShape(12.dp), onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        XIcon(icon, Color.White, size = 24, description = label)
        if (label != null) Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
}
