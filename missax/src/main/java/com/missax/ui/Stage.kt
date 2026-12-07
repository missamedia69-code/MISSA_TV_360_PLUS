package com.missax.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.XApp
import com.missax.core.audio.Audio
import com.missax.core.catalog.XItem
import com.missax.core.db.Library
import com.missax.core.player.AudioInfo
import com.missax.core.player.Ep
import com.missax.core.player.Links
import com.missax.core.player.PlayMeta
import com.missax.core.player.XPlayer
import com.missax.core.universe.XUniverse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bannière-lecteur (demande du propriétaire, décembre 2026) : dans Docs & Live, Enfants,
 * Musique, Podcasts et Radio, la bannière du haut reste fixe et devient le lecteur. Une vidéo
 * choisie se lit dedans (au lieu d'ouvrir le lecteur plein écran) ; une écoute en cours y montre
 * un vrai lecteur audio. Sur TV, la vidéo garde le plein écran (télécommande).
 */
object Stage {
    /** Univers où une vidéo se lit dans la bannière (null : aucune). */
    var universe by mutableStateOf<XUniverse?>(null)
        private set
    var item by mutableStateOf<XItem?>(null)
        private set

    /** Plein écran ouvert depuis la bannière : au retour, la vidéo continue dans la bannière. */
    var expanded = false

    /** Univers dont la bannière peut lire des vidéos. */
    private val VIDEO = setOf(XUniverse.DOCS, XUniverse.KIDS, XUniverse.MUSIC)

    private fun tv(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    /** La vidéo demandée doit-elle se lire dans la bannière de l'écran affiché ? */
    fun accepts(context: Context): Boolean =
        !tv(context) && Nav.current == Screen.Main && Nav.page == Page.UNIVERSE && Nav.universe in VIDEO && roomy(context)

    /** Assez de hauteur pour une bannière fixe (pas un téléphone couché). */
    fun roomy(context: Context) = context.resources.configuration.screenHeightDp >= 520

    /** Lit [item] (vidéo YouTube) dans la bannière, en reprenant à la position enregistrée. */
    fun play(context: Context, item: XItem) {
        val app = context.applicationContext
        if (XPlayer.state.value.audio != null) Audio.stop()
        universe = Nav.universe
        this.item = item
        val where = Nav.universe.id
        XApp.scope.launch {
            val start = Library.position(item.apiName, item.url)?.takeIf { !it.watched }?.positionMs ?: 0L
            val meta = PlayMeta(item, where, item.url, item.name, startMs = start, episodes = listOf(Ep(item.url, item.name)))
            withContext(Dispatchers.Main) { Links.play(app, null, meta) }
        }
    }

    /** Ferme la vidéo de la bannière (la bannière redevient normale). */
    fun close() {
        if (universe == null) return
        universe = null
        item = null
        XPlayer.stop()
    }

    fun expand() {
        expanded = true
        Nav.open(Screen.Player())
    }

    /** L'écoute en cours appartient-elle à l'univers [u] ? (sa bannière la montre). */
    fun listensIn(u: XUniverse, kind: AudioInfo.Kind?): Boolean = when (kind) {
        AudioInfo.Kind.RADIO -> u == XUniverse.RADIO
        AudioInfo.Kind.MUSIC -> u == XUniverse.MUSIC
        AudioInfo.Kind.PODCAST -> u == XUniverse.PODCASTS
        null -> false
    }

    /** Le mini-lecteur du bas se cache quand la bannière de l'univers affiché montre déjà l'écoute. */
    fun hidesMiniPlayer(kind: AudioInfo.Kind?): Boolean =
        Nav.current == Screen.Main && Nav.page == Page.UNIVERSE && listensIn(Nav.universe, kind)
}

/** Hauteur de la bannière-lecteur : 16:9 sur téléphone, 300 dp sur tablette. */
private fun Modifier.stageSize(wide: Boolean) = if (wide) fillMaxWidth().height(300.dp) else fillMaxWidth().aspectRatio(16f / 9f)

/**
 * Bannière de l'univers [u] : la vidéo en cours dans la bannière, sinon l'écoute en cours de cet
 * univers, sinon [fallback] (carrousel, bannières publicitaires).
 */
@Composable
fun StageBanner(u: XUniverse, wide: Boolean, fallback: @Composable () -> Unit) {
    val ps by XPlayer.state.collectAsState()
    when {
        Stage.universe == u && Stage.item != null -> VideoStage(u, wide)
        Stage.listensIn(u, ps.audio?.kind) -> AudioStage(wide)
        else -> fallback()
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoStage(u: XUniverse, wide: Boolean) {
    val context = LocalContext.current
    val state by XPlayer.state.collectAsState()
    val item = Stage.item ?: return
    Box(Modifier.stageSize(wide).background(Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = true
                    controllerShowTimeoutMs = 2_500
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    player = XPlayer.player(context)
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        if (state.failed) Text(stringResource(R.string.audio_unavailable), color = XColors.Error, fontSize = 14.sp,
            modifier = Modifier.align(Alignment.Center))
        // Barre du haut : titre, retour à l'écoute (musique), plein écran, fermer.
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent)))
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(state.title.ifBlank { item.name }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (u == XUniverse.MUSIC && Play.isMusic(item)) StageButton("♪", stringResource(R.string.stage_audio)) {
                Stage.close()
                Audio.play(context, listOf(item), 0, AudioInfo.Kind.MUSIC)
            }
            StageButton("⛶", stringResource(R.string.tv_fullscreen)) { Stage.expand() }
            StageButton("✕", stringResource(R.string.close)) { Stage.close() }
        }
    }
}

/** Lecteur audio de la bannière : pochette, titre, avance, commandes, clip (musique). */
@Composable
private fun AudioStage(wide: Boolean) {
    val context = LocalContext.current
    val state by XPlayer.state.collectAsState()
    val q by Audio.state.collectAsState()
    val pb = rememberPlayback()
    val audio = state.audio ?: return
    val item = q.current
    var seeking by remember { mutableStateOf<Float?>(null) }
    Box(Modifier.stageSize(wide).background(XColors.Surface)) {
        // Fond : la pochette agrandie, floutée et assombrie (couleurs du titre écouté).
        audio.artwork?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(24.dp).alpha(0.55f))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), XColors.Background.copy(alpha = 0.92f)))))
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(when (audio.kind) {
                        AudioInfo.Kind.RADIO -> R.string.universe_radio_title
                        AudioInfo.Kind.MUSIC -> R.string.universe_music_title
                        AudioInfo.Kind.PODCAST -> R.string.universe_podcasts_title
                    }).uppercase() + "  ·  " + stringResource(R.string.radio_now_playing),
                    color = XColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.weight(1f),
                )
                StageButton("⤢", stringResource(R.string.stage_open)) { Nav.open(Screen.NowPlaying) }
                StageButton("✕", stringResource(R.string.close)) { Audio.stop() }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Cover(audio.artwork, if (wide) 150 else 96)
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(state.title, color = XColors.Text, fontSize = if (wide) 20.sp else 16.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = if (wide) 24.sp else 20.sp)
                    Text(
                        when {
                            state.failed -> stringResource(R.string.audio_unavailable)
                            state.sources.isEmpty() -> stringResource(R.string.loading)
                            else -> audio.artist ?: item?.subtitle.orEmpty()
                        },
                        color = if (state.failed) XColors.Error else XColors.TextDim, fontSize = 13.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (audio.kind == AudioInfo.Kind.RADIO && state.sources.isNotEmpty() && !state.failed) {
                        Text("● " + stringResource(R.string.badge_live), color = XColors.Live, fontSize = 11.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (item != null && Play.isMusic(item)) {
                        ActionLink(stringResource(R.string.stage_video), icon = "▶", modifier = Modifier.padding(top = 2.dp)) {
                            Audio.stop()
                            Stage.play(context, item)
                        }
                    }
                }
            }
            if (pb.duration > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(((seeking ?: (pb.position.toFloat() / pb.duration)) * pb.duration).toLong()),
                        color = XColors.TextDim, fontSize = 11.sp)
                    Slider(
                        value = seeking ?: (pb.position.toFloat() / pb.duration).coerceIn(0f, 1f),
                        onValueChange = { seeking = it },
                        onValueChangeFinished = { seeking?.let { XPlayer.seekTo((it * pb.duration).toLong()) }; seeking = null },
                        colors = SliderDefaults.colors(thumbColor = XColors.Accent, activeTrackColor = XColors.Accent,
                            inactiveTrackColor = Color(0x33FFFFFF)),
                        modifier = Modifier.weight(1f).height(28.dp).padding(horizontal = 8.dp),
                    )
                    Text(formatTime(pb.duration), color = XColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                if (q.queue.size > 1) RoundIcon("⏮", size = 38) { Audio.previous() }
                if (pb.duration > 0) RoundIcon("↺", size = 38) { XPlayer.seekBy(-15_000) }
                RoundIcon(if (pb.playing) "❚❚" else "▶", primary = true, size = 46) { XPlayer.toggle() }
                if (pb.duration > 0) RoundIcon("↻", size = 38) { XPlayer.seekBy(30_000) }
                if (q.queue.size > 1) RoundIcon("⏭", size = 38) { Audio.next() }
            }
        }
    }
}

@Composable
fun StageButton(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(2.dp).semantics { contentDescription = description }.focusCard(RoundedCornerShape(50), onClick = onClick)
            .background(Color(0x55000000), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(icon, color = Color.White, fontSize = 15.sp)
    }
}
