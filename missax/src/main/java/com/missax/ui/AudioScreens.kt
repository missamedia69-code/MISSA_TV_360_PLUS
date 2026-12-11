package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.core.audio.Audio
import com.missax.core.audio.Podcasts
import com.missax.core.catalog.XItem
import com.missax.core.db.Library
import com.missax.core.player.AudioInfo
import com.missax.core.player.XPlayer
import kotlinx.coroutines.delay

/** État du lecteur relu deux fois par seconde (lecture, position, durée, vitesse). */
data class Playback(val playing: Boolean = false, val position: Long = 0, val duration: Long = 0, val speed: Float = 1f)

@Composable
fun rememberPlayback(): Playback {
    val context = LocalContext.current
    val pb by produceState(Playback()) {
        val p = XPlayer.player(context)
        while (true) {
            value = Playback(p.isPlaying || (p.playWhenReady && p.playbackState == androidx.media3.common.Player.STATE_BUFFERING),
                p.currentPosition, p.duration.takeIf { it > 0 } ?: 0, p.playbackParameters.speed)
            delay(500)
        }
    }
    return pb
}

/** Mini-lecteur affiché au-dessus de la barre du bas pendant une écoute. */
@Composable
fun MiniPlayer(modifier: Modifier = Modifier) {
    val state by XPlayer.state.collectAsState()
    val audio = state.audio ?: return
    val q by Audio.state.collectAsState()
    val pb = rememberPlayback()
    val item = q.current
    Column(modifier.fillMaxWidth().background(XColors.SurfaceHigh)) {
        if (pb.duration > 0) ProgressLine(pb.position.toFloat() / pb.duration, Modifier.fillMaxWidth())
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.weight(1f).focusCard(RoundedCornerShape(8.dp)) { Nav.open(Screen.NowPlaying) }.padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(audio.artwork, 44)
                Column(Modifier.padding(start = 10.dp).weight(1f)) {
                    Text(state.title, color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            state.failed -> stringResource(R.string.audio_unavailable)
                            state.sources.isEmpty() -> stringResource(R.string.loading)
                            else -> audio.artist ?: item?.subtitle.orEmpty()
                        },
                        color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (q.queue.size > 1) RoundIcon("⏮") { Audio.previous() }
            RoundIcon(if (pb.playing) "❚❚" else "▶", primary = true) { XPlayer.toggle() }
            if (q.queue.size > 1) RoundIcon("⏭") { Audio.next() }
            RoundIcon("✕") { Audio.stop() }
        }
    }
}

@Composable
fun RoundIcon(text: String, primary: Boolean = false, size: Int = 42, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(size.dp).focusCard(RoundedCornerShape(50), onClick = onClick)
            .background(if (primary) XColors.Accent else XColors.Surface, RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (primary) XColors.OnAccent else Color.White, fontSize = (size * 0.42f).sp)
    }
}

@Composable
fun Cover(url: String?, size: Int) {
    Box(Modifier.size(size.dp).background(XColors.Surface, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        Text("♪", color = XColors.TextDim, fontSize = (size / 2).sp)
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
    }
}

/** Sur TV, lancer une écoute ouvre le lecteur en grand (la petite barre seule ne suffisait pas). */
fun openPlayerOnTv(context: android.content.Context) {
    if (Device.isTv(context) && Nav.current != Screen.NowPlaying) Nav.open(Screen.NowPlaying)
}

/** Grande pochette du lecteur : logo de la radio (avec ses secours) ou pochette du titre. */
@Composable
private fun BigCover(item: XItem?, artwork: String?, size: androidx.compose.ui.unit.Dp) {
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.size(size).clip(shape).background(XColors.Surface), contentAlignment = Alignment.Center) {
        if (item != null && item.apiName == com.missax.core.audio.Radio.API_NAME) {
            StationLogo(item, Modifier.fillMaxSize(), corner = 24.dp, initialsSize = (size.value / 4).sp)
        } else {
            Text("♪", color = XColors.TextDim, fontSize = (size.value / 3).sp)
            (artwork ?: item?.poster)?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
    }
}

/**
 * Écoute en cours, en grand : fond tiré de la pochette, grande pochette, titre, avance ou badge
 * « En direct », gros boutons, vitesse (podcasts), minuterie, clip, et la suite de la file.
 * Côte à côte sur TV et tablette, l'un sous l'autre sur téléphone.
 */
@Composable
fun NowPlayingScreen() {
    val context = LocalContext.current
    val state by XPlayer.state.collectAsState()
    val q by Audio.state.collectAsState()
    val pb = rememberPlayback()
    val audio = state.audio
    if (audio == null) {
        // Ouvert dès le choix : l'écoute peut mettre un instant à démarrer (épisode, flux à
        // trouver). On attend 6 s avant de refermer, au lieu de se refermer aussitôt.
        LaunchedEffect(Unit) {
            delay(6_000)
            if (XPlayer.state.value.audio == null && Nav.current == Screen.NowPlaying) Nav.back()
        }
        Box(Modifier.fillMaxSize().background(XColors.Background), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.loading), color = XColors.TextDim, fontSize = 16.sp)
        }
        return
    }
    val wide = Device.wide(context)
    val tv = remember { Device.isTv(context) }
    val light = com.missax.core.Prefs.lightDevice
    val item = q.current
    val art = audio.artwork ?: item?.poster
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    val glow = when (audio.kind) {
        AudioInfo.Kind.RADIO -> Color(0xFF0F766E)
        AudioInfo.Kind.MUSIC -> Color(0xFF7C3AED)
        AudioInfo.Kind.PODCAST -> Color(0xFFB45309)
    }

    Box(Modifier.fillMaxSize().background(XColors.Background)) {
        // Fond : la pochette agrandie et assombrie (floutée quand l'appareil le permet).
        if (art != null && (item?.apiName != com.missax.core.audio.Radio.API_NAME)) {
            AsyncImage(
                art, null,
                Modifier.fillMaxSize().then(
                    if (!light && android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(40.dp) else Modifier
                ),
                contentScale = ContentScale.Crop, alpha = if (light) 0.25f else 0.45f,
            )
        }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(
            listOf(glow.copy(alpha = 0.55f), Color.Transparent), radius = 1400f)))
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
            listOf(Color(0x66000000), Color(0xCC05070C), XColors.Background))))

        val controls: @Composable (Int) -> Unit = { s ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (q.queue.size > 1) RoundIcon("⏮", size = s) { Audio.previous() }
                if (pb.duration > 0) RoundIcon("↺", size = s) { XPlayer.seekBy(-15_000) }
                RoundIcon(if (pb.playing) "❚❚" else "▶", primary = true, size = s + 12, modifier = Modifier.focusRequester(playFocus)) { XPlayer.toggle() }
                if (pb.duration > 0) RoundIcon("↻", size = s) { XPlayer.seekBy(30_000) }
                if (q.queue.size > 1) RoundIcon("⏭", size = s) { Audio.next() }
                if (wide) RoundIcon("✕", size = s - 6) { Audio.stop(); Nav.back() }
            }
        }
        // Une seule ligne de réglages : clip (musique), vitesse (podcasts), minuterie.
        val extras: @Composable () -> Unit = {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item != null && Play.isMusic(item)) item {
                    XButton(stringResource(R.string.see_clip), primary = false, modifier = Modifier.padding(end = 10.dp)) { Play.clip(context, item) }
                }
                if (audio.kind == AudioInfo.Kind.PODCAST) {
                    item { Text(stringResource(R.string.menu_speed), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(end = 2.dp)) }
                    items(listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) { v -> Pill("${v}×".replace(".0×", "×"), pb.speed == v) { Audio.speed(v) } }
                    item { Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(22.dp).background(XColors.Divider)) }
                }
                item { Text(stringResource(R.string.sleep_timer), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(end = 2.dp)) }
                items(listOf(15, 30, 45, 60, 90)) { m -> Pill("$m min", false) { Audio.sleep(m) } }
                if (q.sleepAt > 0) item { Pill(stringResource(R.string.cancel), false) { Audio.sleep(0) } }
            }
        }

        if (wide) {
            // TV et tablette : tout tient dans l'écran, sans défiler. Pochette à gauche, infos,
            // boutons et réglages à droite, la suite de la file en bas.
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 40.dp, vertical = 18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    BigCover(item, audio.artwork, if (tv) 180.dp else 210.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Info(state.title, audio, q, pb, playing = pb.playing, big = true)
                        controls(46)
                        extras()
                    }
                }
                if (q.queue.size > 1) {
                    Text(stringResource(R.string.up_next), color = XColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                    // La suite en vignettes, la piste en cours en premier.
                    val next = q.queue.indices.drop(q.index) + q.queue.indices.take(q.index)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(next, key = { "q$it" }) { i -> QueueCard(q.queue[i], i == q.index, wideCard = audio.kind == AudioInfo.Kind.PODCAST) { Audio.select(i) } }
                    }
                }
            }
        } else LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    BigCover(item, audio.artwork, 230.dp)
                    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) { Info(state.title, audio, q, pb, playing = pb.playing, big = false) }
                }
            }
            item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { controls(52) } }
            item { extras() }
            if (q.queue.size > 1) {
                item { Text(stringResource(R.string.up_next), color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                itemsIndexed(q.queue, key = { i, it -> "$i|${it.url}" }) { i, it ->
                    QueueLine(it, i == q.index) { Audio.select(i) }
                }
            }
        }
    }
}

/** Nature de l'écoute, titre, artiste, état, et l'avance (ou « En direct »). */
@Composable
private fun Info(title: String, audio: AudioInfo, q: Audio.State, pb: Playback, playing: Boolean, big: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (playing) Equalizer(size = 16.dp)
            Text(
                stringResource(when (audio.kind) {
                    AudioInfo.Kind.RADIO -> R.string.universe_radio_title
                    AudioInfo.Kind.MUSIC -> R.string.universe_music_title
                    AudioInfo.Kind.PODCAST -> R.string.universe_podcasts_title
                }).uppercase(),
                color = XColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
            )
        }
        Text(title, color = XColors.Text, fontSize = if (big) 25.sp else 22.sp, lineHeight = if (big) 30.sp else 27.sp,
            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        audio.artist?.let { Text(it, color = Color(0xFFCBD5E1), fontSize = if (big) 16.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        val state by XPlayer.state.collectAsState()
        if (state.failed) Text(stringResource(R.string.audio_unavailable), color = XColors.Error, fontSize = 14.sp)
        else if (state.sources.isEmpty()) Text(stringResource(R.string.loading), color = XColors.TextDim, fontSize = 14.sp)
        if (q.sleepAt > 0) {
            val min = ((q.sleepAt - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)
            Text(stringResource(R.string.sleep_in, min), color = XColors.Accent, fontSize = 14.sp)
        }
        if (pb.duration > 0) {
            Column(Modifier.padding(top = 4.dp)) {
                ProgressLine(pb.position.toFloat() / pb.duration, Modifier.fillMaxWidth().height(5.dp))
                Row(Modifier.fillMaxWidth().padding(top = 5.dp)) {
                    Text(formatTime(pb.position), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(formatTime(pb.duration), color = XColors.TextDim, fontSize = 13.sp)
                }
            }
        } else if (audio.kind == AudioInfo.Kind.RADIO && state.sources.isNotEmpty()) {
            Badge(stringResource(R.string.badge_live), XColors.Live, Modifier.padding(top = 4.dp))
        }
    }
}

/** Vignette de la file (TV et tablette) : carrée (radio, musique) ou large avec le titre (épisodes). */
@Composable
private fun QueueCard(item: XItem, current: Boolean, wideCard: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    if (wideCard) {
        Row(
            Modifier.width(250.dp).height(70.dp).focusCard(shape, onClick = onClick).background(XColors.Surface, shape)
                .then(if (current) Modifier.border(2.dp, XColors.Accent, shape) else Modifier).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Cover(item.poster, 54)
            Column(Modifier.weight(1f)) {
                if (current) Equalizer(size = 12.dp)
                Text(item.name, color = if (current) XColors.Accent else XColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
            }
        }
        return
    }
    Column(Modifier.width(88.dp)) {
        Box(
            Modifier.size(88.dp).focusCard(shape, onClick = onClick).background(XColors.Surface, shape)
                .then(if (current) Modifier.border(2.dp, XColors.Accent, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (item.apiName == com.missax.core.audio.Radio.API_NAME) StationLogo(item, Modifier.fillMaxSize(), corner = 14.dp, initialsSize = 18.sp)
            else {
                Text("♪", color = XColors.TextDim, fontSize = 28.sp)
                item.poster?.let { AsyncImage(it, null, Modifier.fillMaxSize().clip(shape), contentScale = ContentScale.Crop) }
            }
            if (current) Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color(0xCC000000), RoundedCornerShape(7.dp)).padding(4.dp)) { Equalizer(size = 12.dp) }
        }
        Text(item.name, color = if (current) XColors.Accent else XColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun QueueLine(item: XItem, current: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().focusCard(RoundedCornerShape(8.dp), onClick = onClick)
            .background(if (current) XColors.SurfaceHigh else Color.Transparent).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(item.poster, 40)
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(item.name, color = if (current) XColors.Accent else XColors.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.subtitle?.let { Text(it, color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        item.minutes?.let { Text("$it min", color = XColors.TextDim, fontSize = 12.sp) }
    }
}

/** Épisodes d'un podcast, lus à l'ouverture depuis son flux RSS. */
@Composable
fun PodcastScreen(show: XItem) {
    val context = LocalContext.current
    var feed by remember { mutableStateOf<Podcasts.Feed?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(show) {
        feed = Podcasts.episodes(show)
        failed = feed == null
    }
    val progress by remember(show) { Library.progressOf(show) }.collectAsState(emptyList())
    val byData = progress.associateBy { it.dataKey }
    val favorite by Library.favoriteKeys.collectAsState()
    val first = remember { FocusRequester() }
    val ps by XPlayer.state.collectAsState()
    val wide = Device.wide(androidx.compose.ui.platform.LocalContext.current)
    val playingHere = ps.audio?.kind == AudioInfo.Kind.PODCAST && Audio.state.collectAsState().value.show?.url == show.url
    val pad = if (wide) 24.dp else 16.dp
    // Mise en page téléphone revue (demande du propriétaire) : l'épisode écouté se lit dans la
    // bannière-lecteur fixe en haut ; dessous, l'en-tête compact du podcast (pochette, titre,
    // boutons côte à côte, jamais de texte vertical) ; seule la liste des épisodes défile.
    Column(Modifier.fillMaxSize().background(XColors.Background).statusBarsPadding()) {
        if (playingHere) StageBanner(com.missax.core.universe.XUniverse.PODCASTS, wide) {}
        Column(Modifier.padding(start = pad, end = pad, top = 12.dp, bottom = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!playingHere) Cover(feed?.image ?: show.poster, if (wide) 140 else 88)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(feed?.title ?: show.name, color = XColors.Text, fontSize = if (wide) 22.sp else 18.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = if (wide) 26.sp else 22.sp)
                    (feed?.author ?: show.subtitle)?.let { Text(it, color = XColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (!playingHere) feed?.description?.let {
                        Text(it, color = XColors.TextDim, fontSize = 12.sp, maxLines = if (wide) 4 else 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                    }
                }
            }
            // TV et tablette : boutons compacts (« Écouter » en pastille, favori en étoile ronde),
            // comme la bannière Radio ; les deux grands boutons à moitié d'écran étaient trop gros.
            val f = feed
            val canListen = f != null && f.episodes.isNotEmpty() && !playingHere
            val fav = Library.keyOf(show) in favorite
            if (wide) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (canListen) PillButton("▶   " + stringResource(R.string.listen), Modifier.focusRequester(first)) {
                    Audio.podcast(context, show, f!!.episodes, 0)
                    openPlayerOnTv(context)
                }
                RoundAction(if (fav) R.drawable.ic_star else R.drawable.ic_star_outline, stringResource(R.string.favorite), fav) {
                    Library.toggleFavorite(show, "podcasts")
                }
            } else Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canListen) XButton("▶  " + stringResource(R.string.listen),
                    modifier = Modifier.weight(1f).focusRequester(first)) {
                    Audio.podcast(context, show, f!!.episodes, 0)
                    openPlayerOnTv(context)
                }
                XButton(
                    (if (fav) "♥  " else "♡  ") + stringResource(R.string.favorite), primary = false,
                    modifier = Modifier.weight(1f),
                ) { Library.toggleFavorite(show, "podcasts") }
            }
        }
        Box(Modifier.weight(1f)) {
            LazyColumn(contentPadding = PaddingValues(start = pad, end = pad, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    failed -> item { Message(stringResource(R.string.podcast_error), Modifier.height(160.dp)) }
                    feed == null -> item { Message(stringResource(R.string.loading), Modifier.height(160.dp)) }
                    else -> {
                        item { Text(stringResource(R.string.episodes_count, feed!!.episodes.size), color = XColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                        itemsIndexed(feed!!.details, key = { i, e -> "$i|${e.item.url}" }) { i, e ->
                            val p = byData[Library.dataKey(show.apiName, e.item.url)]
                            val current = playingHere && Audio.state.value.current?.url == e.item.url
                            EpisodeLine(e, p?.let { if (it.durationMs > 0) it.positionMs.toFloat() / it.durationMs else 0f } ?: 0f, current) {
                                Audio.podcast(context, show, feed!!.episodes, i)
                                openPlayerOnTv(context)
                            }
                        }
                    }
                }
            }
        }
        if (!playingHere) MiniPlayer()
    }
    LaunchedEffect(feed) { if (feed != null) runCatching { first.requestFocus() } }
}

@Composable
private fun EpisodeLine(e: Podcasts.Episode, fraction: Float, current: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().focusCard(RoundedCornerShape(8.dp), onClick = onClick).background(XColors.Surface).padding(12.dp)) {
        if (current) Text("♪ " + stringResource(R.string.radio_now_playing), color = XColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(e.item.name, color = if (current) XColors.Accent else XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            e.date?.let { Text(it, color = XColors.TextDim, fontSize = 12.sp) }
            if (e.seconds > 0) Text(formatTime(e.seconds * 1000), color = XColors.TextDim, fontSize = 12.sp)
            if (fraction >= Library.WATCHED) Text("✓", color = XColors.Focus, fontSize = 12.sp)
        }
        if (fraction > 0.01f && fraction < Library.WATCHED) ProgressLine(fraction, Modifier.padding(top = 6.dp))
    }
}
