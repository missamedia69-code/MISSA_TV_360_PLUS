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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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

    /**
     * Musique : la vidéo du titre écouté est affichée dans la bannière. Le titre est chargé
     * image + son dès le départ (Audio), donc le passage audio ↔ vidéo est instantané.
     */
    var musicVideo by mutableStateOf(false)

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
    fun play(context: Context, item: XItem, startMs: Long? = null) {
        val app = context.applicationContext
        if (XPlayer.state.value.audio != null) Audio.stop()
        universe = Nav.universe
        this.item = item
        val where = Nav.universe.id
        XApp.scope.launch {
            val start = startMs ?: Library.position(item.apiName, item.url)?.takeIf { !it.watched }?.positionMs ?: 0L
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

/** Hauteur de l'image de la bannière-lecteur : 16:9 sur téléphone, 300 dp sur tablette. */
private fun Modifier.stageSize(wide: Boolean) = if (wide) fillMaxWidth().height(300.dp) else fillMaxWidth().aspectRatio(16f / 9f)

/**
 * Bannière de l'univers [u] : la vidéo en cours dans la bannière, sinon l'écoute en cours de cet
 * univers, sinon [fallback] (carrousel, bannières publicitaires).
 */
@Composable
fun StageBanner(u: XUniverse, wide: Boolean, fallback: @Composable () -> Unit) {
    val ps by XPlayer.state.collectAsState()
    when {
        Stage.universe == u && Stage.item != null -> VideoStage(wide)
        Stage.listensIn(u, ps.audio?.kind) -> AudioStage(wide)
        else -> fallback()
    }
}

/** Image du lecteur (sans commandes propres quand [controls] est faux). */
@OptIn(UnstableApi::class)
@Composable
private fun StageVideo(controls: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    AndroidView(
        factory = {
            PlayerView(it).apply {
                useController = controls
                controllerShowTimeoutMs = 2_500
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                player = XPlayer.player(context)
            }
        },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

/**
 * Vidéo dans la bannière (Docs & Live, Enfants) : l'image, puis le titre dessous ; la bannière
 * s'arrête au titre, les rangées défilent sous lui (demande du propriétaire).
 */
@Composable
private fun VideoStage(wide: Boolean) {
    val state by XPlayer.state.collectAsState()
    val item = Stage.item ?: return
    Column(Modifier.fillMaxWidth().background(XColors.Surface)) {
        Box(Modifier.stageSize(wide).background(Color.Black)) {
            StageVideo(controls = true, modifier = Modifier.fillMaxSize())
            if (state.failed) Text(stringResource(R.string.audio_unavailable), color = XColors.Error, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.Center))
            Row(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                StageButton("⛶", stringResource(R.string.tv_fullscreen)) { Stage.expand() }
                StageButton("✕", stringResource(R.string.close)) { Stage.close() }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(state.title.ifBlank { item.name }, color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp)
            item.subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(XColors.Divider))
    }
}

/**
 * Lecteur audio de la bannière (Musique, Podcasts, Radio), en trois étages qui ne se chevauchent
 * jamais : pochette (ou vidéo du titre) et titre ; barre d'avance fine ; commandes. En musique,
 * « Vidéo » montre l'image du titre déjà chargée : pas d'attente.
 */
@Composable
private fun AudioStage(wide: Boolean) {
    val context = LocalContext.current
    val state by XPlayer.state.collectAsState()
    val q by Audio.state.collectAsState()
    val pb = rememberPlayback()
    val audio = state.audio ?: return
    val item = q.current
    val music = item != null && Play.isMusic(item)
    val hasVideo = state.current?.audioUrl != null
    val showVideo = music && Stage.musicVideo && hasVideo
    Column(Modifier.fillMaxWidth().background(XColors.Surface)) {
        Box(Modifier.fillMaxWidth()) {
            // Fond : la pochette floutée et assombrie (couleurs du titre écouté).
            if (!showVideo) audio.artwork?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().blur(24.dp).alpha(0.45f))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x55000000), XColors.Surface))))
            }
            if (showVideo) {
                Column(Modifier.fillMaxWidth()) {
                    Box(Modifier.stageSize(wide).background(Color.Black)) {
                        StageVideo(controls = false, modifier = Modifier.fillMaxSize())
                    }
                    // Titre et artiste sous la vidéo (demande du propriétaire).
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp)) {
                        Text(state.title.ifBlank { item?.name.orEmpty() }, color = XColors.Text, fontSize = if (wide) 18.sp else 15.sp,
                            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = if (wide) 22.sp else 19.sp)
                        (audio.artist ?: item?.subtitle)?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(audio.artwork, if (wide) 120 else 76)
                    Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(when (audio.kind) {
                                AudioInfo.Kind.RADIO -> R.string.universe_radio_title
                                AudioInfo.Kind.MUSIC -> R.string.universe_music_title
                                AudioInfo.Kind.PODCAST -> R.string.universe_podcasts_title
                            }).uppercase() + "  ·  " + stringResource(R.string.radio_now_playing),
                            color = XColors.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1,
                        )
                        Text(state.title, color = XColors.Text, fontSize = if (wide) 19.sp else 15.sp, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = if (wide) 23.sp else 19.sp)
                        Text(
                            when {
                                state.failed -> stringResource(R.string.audio_unavailable)
                                state.sources.isEmpty() -> stringResource(R.string.loading)
                                audio.kind == AudioInfo.Kind.RADIO -> "● " + stringResource(R.string.badge_live) +
                                    (audio.artist?.let { "  ·  $it" } ?: "")
                                else -> audio.artist ?: item?.subtitle.orEmpty()
                            },
                            color = when {
                                state.failed -> XColors.Error
                                audio.kind == AudioInfo.Kind.RADIO && state.sources.isNotEmpty() -> XColors.Live
                                else -> XColors.TextDim
                            },
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (pb.duration > 0) SeekBar(pb, Modifier.padding(horizontal = 16.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                if (q.queue.size > 1) RoundIcon("⏮", size = 36) { Audio.previous() }
                if (pb.duration > 0 && !music) RoundIcon("↺", size = 36) { XPlayer.seekBy(-15_000) }
                RoundIcon(if (pb.playing) "❚❚" else "▶", primary = true, size = 44) { XPlayer.toggle() }
                if (pb.duration > 0 && !music) RoundIcon("↻", size = 36) { XPlayer.seekBy(30_000) }
                if (q.queue.size > 1) RoundIcon("⏭", size = 36) { Audio.next() }
            }
            // Tous les boutons du lecteur dans cette rangée (demande du propriétaire) : rien au
            // bord de l'image, que certaines télés coupent.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (music) {
                    var continuous by remember { mutableStateOf(Audio.continuous) }
                    GridTab(if (wide) "∞  " + stringResource(R.string.stage_continuous) else "∞", selected = continuous,
                        modifier = Modifier.width(if (wide) 118.dp else 44.dp)) {
                        continuous = !continuous; Audio.continuous = continuous
                    }
                }
                if (music && item != null) {
                    // Audio ↔ vidéo : l'image est déjà là (même lecture), sinon on la charge à la même seconde.
                    GridTab(if (showVideo) "♪  " + stringResource(R.string.stage_audio_short) else "▶  " + stringResource(R.string.stage_video_short),
                        selected = showVideo, modifier = Modifier.width(if (wide) 104.dp else 92.dp)) {
                        if (hasVideo) Stage.musicVideo = !Stage.musicVideo
                        else { val at = XPlayer.position(); Audio.stop(); Stage.play(context, item, at) }
                    }
                }
                // Vidéo du titre : plein écran ; sinon l'écran « En cours de lecture ».
                if (showVideo) StageButton("⛶", stringResource(R.string.tv_fullscreen)) { Stage.expand() }
                else StageButton("⤢", stringResource(R.string.stage_open)) { Nav.open(Screen.NowPlaying) }
                StageButton("✕", stringResource(R.string.close)) { Stage.musicVideo = false; Audio.stop() }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(XColors.Divider))
    }
}

/** Barre d'avance fine (4 dp) avec les temps de part et d'autre ; toucher ou glisser pour avancer. */
@Composable
private fun SeekBar(pb: Playback, modifier: Modifier = Modifier) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val fraction = drag ?: (pb.position.toFloat() / pb.duration).coerceIn(0f, 1f)
    val accent = XColors.Accent
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime((fraction * pb.duration).toLong()), color = XColors.TextDim, fontSize = 11.sp, maxLines = 1)
        var width by remember { mutableStateOf(1) }
        Box(
            Modifier.weight(1f).height(24.dp).padding(horizontal = 10.dp)
                .onSizeChanged { width = it.width.coerceAtLeast(1) }
                .pointerInput(pb.duration) {
                    detectTapGestures { o -> XPlayer.seekTo(((o.x / width).coerceIn(0f, 1f) * pb.duration).toLong()) }
                }
                .pointerInput(pb.duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> drag = (o.x / width).coerceIn(0f, 1f) },
                        onDragEnd = { drag?.let { XPlayer.seekTo((it * pb.duration).toLong()) }; drag = null },
                        onDragCancel = { drag = null },
                    ) { change, _ -> drag = (change.position.x / width).coerceIn(0f, 1f) }
                }
                .drawBehind {
                    val y = size.height / 2
                    val h = 4.dp.toPx()
                    drawRoundRect(Color(0x33FFFFFF), topLeft = androidx.compose.ui.geometry.Offset(0f, y - h / 2),
                        size = androidx.compose.ui.geometry.Size(size.width, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(h))
                    drawRoundRect(accent, topLeft = androidx.compose.ui.geometry.Offset(0f, y - h / 2),
                        size = androidx.compose.ui.geometry.Size(size.width * fraction, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(h))
                    drawCircle(accent, radius = 6.dp.toPx(), center = androidx.compose.ui.geometry.Offset(size.width * fraction, y))
                },
        )
        Text(formatTime(pb.duration), color = XColors.TextDim, fontSize = 11.sp, maxLines = 1)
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
