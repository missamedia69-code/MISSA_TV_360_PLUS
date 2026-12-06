package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.platform.LocalConfiguration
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
    val compact = LocalConfiguration.current.screenWidthDp < 420
    val controlSize = if (compact) 34 else 40
    val coverSize = if (compact) 36 else 44
    Column(modifier.fillMaxWidth().background(XColors.SurfaceHigh)) {
        if (pb.duration > 0) ProgressLine(pb.position.toFloat() / pb.duration, Modifier.fillMaxWidth())
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 9.dp),
        ) {
            Row(
                Modifier.weight(1f).focusCard(RoundedCornerShape(8.dp)) { Nav.open(Screen.NowPlaying) }.padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(audio.artwork, coverSize)
                Column(Modifier.padding(start = if (compact) 6.dp else 10.dp).weight(1f)) {
                    Text(state.title, color = XColors.Text, fontSize = if (compact) 13.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            state.failed -> stringResource(R.string.audio_unavailable)
                            state.sources.isEmpty() -> stringResource(R.string.loading)
                            else -> audio.artist ?: item?.subtitle.orEmpty()
                        },
                        color = XColors.TextDim, fontSize = if (compact) 10.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (q.queue.size > 1) RoundIcon("⏮", size = controlSize) { Audio.previous() }
            RoundIcon(if (pb.playing) "❚❚" else "▶", primary = true, size = controlSize) { XPlayer.toggle() }
            if (q.queue.size > 1) RoundIcon("⏭", size = controlSize) { Audio.next() }
            RoundIcon("✕", size = controlSize) { Audio.stop() }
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
private fun Cover(url: String?, size: Int) {
    Box(Modifier.size(size.dp).background(XColors.Surface, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        Text("♪", color = XColors.TextDim, fontSize = (size / 2).sp)
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun AudioTitle(
    title: String,
    artist: String?,
    kind: AudioInfo.Kind,
    failed: Boolean,
    sleepAt: Long,
    modifier: Modifier = Modifier,
) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Column(
        modifier,
        horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(when (kind) {
                AudioInfo.Kind.RADIO -> R.string.universe_radio_title
                AudioInfo.Kind.MUSIC -> R.string.universe_music_title
                AudioInfo.Kind.PODCAST -> R.string.universe_podcasts_title
            }).uppercase(),
            color = XColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        )
        Text(title, color = XColors.Text, fontSize = if (wide) 22.sp else 24.sp,
            fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis,
            textAlign = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center)
        artist?.let { Text(it, color = XColors.TextDim, fontSize = 15.sp, maxLines = 2,
            textAlign = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center) }
        if (failed) Text(stringResource(R.string.audio_unavailable), color = XColors.Error, fontSize = 14.sp)
        if (sleepAt > 0) {
            val min = ((sleepAt - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)
            Text(stringResource(R.string.sleep_in, min), color = XColors.Accent, fontSize = 14.sp)
        }
    }
}

/** Écoute en cours : pochette, avance, file d'attente, vitesse (podcasts), minuterie, clip. */
@Composable
fun NowPlayingScreen() {
    val context = LocalContext.current
    val state by XPlayer.state.collectAsState()
    val q by Audio.state.collectAsState()
    val pb = rememberPlayback()
    val audio = state.audio
    if (audio == null) {
        LaunchedEffect(Unit) { Nav.back() }
        return
    }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    val viewport = LocalConfiguration.current.screenWidthDp
    val wide = viewport >= 600
    val artworkSize = if (wide) 180 else (viewport - 120).coerceIn(150, 220)
    LazyColumn(
        Modifier.fillMaxSize().background(XColors.Background).statusBarsPadding(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Cover(audio.artwork, 180)
                    AudioTitle(state.title, audio.artist, audio.kind, state.failed, q.sleepAt, Modifier.weight(1f))
                }
            } else {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Cover(audio.artwork, artworkSize)
                    AudioTitle(state.title, audio.artist, audio.kind, state.failed, q.sleepAt, Modifier.fillMaxWidth())
                }
            }
        }
        item {
            if (pb.duration > 0) {
                Column {
                    ProgressLine(pb.position.toFloat() / pb.duration, Modifier.fillMaxWidth().height(4.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(formatTime(pb.position), color = XColors.TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(formatTime(pb.duration), color = XColors.TextDim, fontSize = 12.sp)
                    }
                }
            } else if (audio.kind == AudioInfo.Kind.RADIO && state.sources.isNotEmpty()) {
                Badge(stringResource(R.string.badge_live), XColors.Live)
            }
        }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (q.queue.size > 1) RoundIcon("⏮", size = if (wide) 52 else 46) { Audio.previous() }
                if (pb.duration > 0) RoundIcon("↺", size = if (wide) 52 else 46) { XPlayer.seekBy(-15_000) }
                RoundIcon(if (pb.playing) "❚❚" else "▶", primary = true, size = 64, modifier = Modifier.focusRequester(playFocus)) { XPlayer.toggle() }
                if (pb.duration > 0) RoundIcon("↻", size = if (wide) 52 else 46) { XPlayer.seekBy(30_000) }
                if (q.queue.size > 1) RoundIcon("⏭", size = if (wide) 52 else 46) { Audio.next() }
                val item = q.current
                if (item != null && Play.isMusic(item)) XButton(stringResource(R.string.see_clip), primary = false) { Play.clip(context, item) }
            }
        }
        if (audio.kind == AudioInfo.Kind.PODCAST) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(stringResource(R.string.menu_speed), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, end = 4.dp)) }
                items(listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) { v ->
                    Pill("${v}×".replace(".0×", "×"), pb.speed == v) { Audio.speed(v) }
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(stringResource(R.string.sleep_timer), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, end = 4.dp)) }
                items(listOf(15, 30, 45, 60, 90)) { m -> Pill("$m min", false) { Audio.sleep(m) } }
                if (q.sleepAt > 0) item { Pill(stringResource(R.string.cancel), false) { Audio.sleep(0) } }
            }
        }
        if (q.queue.size > 1) {
            item { Text(stringResource(R.string.up_next), color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            itemsIndexed(q.queue, key = { i, it -> "$i|${it.url}" }) { i, it ->
                QueueLine(it, i == q.index) { Audio.select(i) }
            }
        }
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

@Composable
private fun PodcastInfo(
    feed: Podcasts.Feed?,
    show: XItem,
    favorite: Boolean,
    first: FocusRequester,
    onListen: (Podcasts.Feed) -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(feed?.title ?: show.name, color = XColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        (feed?.author ?: show.subtitle)?.let { Text(it, color = XColors.TextDim, fontSize = 14.sp) }
        feed?.description?.let { Text(it, color = XColors.TextDim, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            feed?.takeIf { it.episodes.isNotEmpty() }?.let { f ->
                XButton(stringResource(R.string.listen), modifier = Modifier.focusRequester(first)) { onListen(f) }
            }
            XButton(
                (if (favorite) "♥ " else "♡ ") + stringResource(R.string.favorite),
                primary = false,
                onClick = onFavorite,
            )
        }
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
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Column(Modifier.fillMaxSize().background(XColors.Background).statusBarsPadding()) {
        Box(Modifier.weight(1f)) {
            LazyColumn(contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    if (wide) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            Cover(feed?.image ?: show.poster, 160)
                            PodcastInfo(
                                feed, show, Library.keyOf(show) in favorite, first,
                                onListen = { f -> Audio.podcast(context, show, f.episodes, 0); Nav.open(Screen.NowPlaying) },
                                onFavorite = { Library.toggleFavorite(show, "podcasts") },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Cover(feed?.image ?: show.poster, 160)
                            PodcastInfo(
                                feed, show, Library.keyOf(show) in favorite, first,
                                onListen = { f -> Audio.podcast(context, show, f.episodes, 0); Nav.open(Screen.NowPlaying) },
                                onFavorite = { Library.toggleFavorite(show, "podcasts") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                when {
                    failed -> item { Message(stringResource(R.string.podcast_error), Modifier.height(160.dp)) }
                    feed == null -> item { Message(stringResource(R.string.loading), Modifier.height(160.dp)) }
                    else -> {
                        item { Text(stringResource(R.string.episodes_count, feed!!.episodes.size), color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
                        itemsIndexed(feed!!.details, key = { i, e -> "$i|${e.item.url}" }) { i, e ->
                            val p = byData[Library.dataKey(show.apiName, e.item.url)]
                            EpisodeLine(e, p?.let { if (it.durationMs > 0) it.positionMs.toFloat() / it.durationMs else 0f } ?: 0f) {
                                Audio.podcast(context, show, feed!!.episodes, i)
                                Nav.open(Screen.NowPlaying)
                            }
                        }
                    }
                }
            }
        }
        MiniPlayer()
    }
    LaunchedEffect(feed) { if (feed != null) runCatching { first.requestFocus() } }
}

@Composable
private fun EpisodeLine(e: Podcasts.Episode, fraction: Float, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().focusCard(RoundedCornerShape(8.dp), onClick = onClick).background(XColors.Surface).padding(12.dp)) {
        Text(e.item.name, color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            e.date?.let { Text(it, color = XColors.TextDim, fontSize = 12.sp) }
            if (e.seconds > 0) Text(formatTime(e.seconds * 1000), color = XColors.TextDim, fontSize = 12.sp)
            if (fraction >= Library.WATCHED) Text("✓", color = XColors.Focus, fontSize = 12.sp)
        }
        if (fraction > 0.01f && fraction < Library.WATCHED) ProgressLine(fraction, Modifier.padding(top = 6.dp))
    }
}
