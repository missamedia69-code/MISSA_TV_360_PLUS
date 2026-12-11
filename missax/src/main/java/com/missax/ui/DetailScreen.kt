package com.missax.ui

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.catalog.Details
import com.missax.core.catalog.XItem
import com.missax.core.player.Ep
import com.missax.core.player.Links
import com.missax.core.player.PlayMeta
import com.missax.core.db.Library
import com.missax.core.universe.MediaUniverseClassifier
import com.missax.core.universe.Tile
import com.missax.core.universe.Universes
import com.missax.core.youtube.YouTube
import kotlinx.coroutines.launch

private sealed interface DetailState {
    data object Loading : DetailState
    data object Failed : DetailState
    data class Ready(val api: MainAPI, val data: LoadResponse) : DetailState
}

/** Source préférée d'un titre (5.3 : reprise automatiquement la fois suivante). */
private fun prefKey(item: XItem) = "src_" + MediaUniverseClassifier.normalizeTitleKey(item.name, "series")

/** Fiche d'un contenu (cahier des charges, section 6). */
@Composable
fun DetailScreen(item: XItem, sources: List<XItem>) {
    if (item.isYouTube) return YouTubeDetail(item)
    val ordered = remember(item, sources) {
        val all = (sources.ifEmpty { listOf(item) }).distinctBy { it.apiName }
        val pref = Prefs.getString(prefKey(item))
        all.sortedByDescending { it.apiName == pref }
    }
    var current by remember(ordered) { mutableStateOf(ordered.first()) }
    var state by remember(current) { mutableStateOf<DetailState>(DetailState.Loading) }
    var choosing by remember { mutableStateOf(false) }
    var attempt by remember(current) { mutableStateOf(0) }

    LaunchedEffect(current, attempt) {
        state = DetailState.Loading
        val api = Details.resolve(current)
        val data = com.missax.core.plugins.PluginPopups.userAction { Details.load(current) }
        state = if (api != null && data != null) DetailState.Ready(api, data) else DetailState.Failed
    }

    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            DetailState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = XColors.Accent)
            }
            DetailState.Failed -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                EmptyState(stringResource(R.string.load_failed), stringResource(R.string.action_retry)) { attempt++ }
                if (ordered.size > 1) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    XButton(stringResource(R.string.choose_source, item.name)) { choosing = true }
                }
            }
            is DetailState.Ready -> DetailContent(s.api, s.data, current, ordered.size) { choosing = true }
        }
    }

    if (choosing) {
        TvDialog(onDismissRequest = { choosing = false }) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp)
                    .background(XColors.Surface, RoundedCornerShape(16.dp)).padding(20.dp),
            ) {
                Text(stringResource(R.string.choose_source, item.name), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                LazyColumn(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ordered, key = { it.apiName }) { src ->
                        ChoiceRow(src.apiName, src.apiName == current.apiName) {
                            Prefs.putString(prefKey(item), src.apiName)
                            current = src
                            choosing = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailContent(
    api: MainAPI,
    data: LoadResponse,
    item: XItem,
    sourceCount: Int,
    onChooseSource: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wide = LocalConfiguration.current.screenWidthDp >= 600

    val episodes: List<Episode> = remember(data) {
        when (data) {
            is TvSeriesLoadResponse -> data.episodes
            is AnimeLoadResponse -> data.episodes.values.maxByOrNull { it.size }.orEmpty()
            else -> emptyList()
        }
    }
    val seasons = remember(episodes) {
        episodes.groupBy { it.season ?: 1 }.toSortedMap()
            .mapValues { (_, list) -> list.sortedBy { it.episode ?: Int.MAX_VALUE } }
    }
    val playable = remember(data) { PlayMeta.episodesOf(data) }
    val history by Library.history.collectAsState()
    val resume = history.firstOrNull { it.showKey == Library.keyOf(item) }
        ?.takeIf { h -> !h.finished && playable.any { it.data == h.dataUrl } }
    val progress by remember(item) { Library.progressOf(item) }.collectAsState(emptyList())
    val progressByData = remember(progress) { progress.associateBy { it.dataKey } }
    var season by remember(seasons, resume?.season) { mutableStateOf(resume?.season?.takeIf { it in seasons } ?: seasons.keys.firstOrNull() ?: 1) }
    val favorites by Library.favoriteKeys.collectAsState()
    val favorite = Library.keyOf(item) in favorites

    fun play(ep: Ep, fromStart: Boolean = false) {
        Prefs.putString(prefKey(item), item.apiName)
        Play.episode(context, item, ep, playable, fromStart)
    }

    fun trailer() = scope.launch {
        val id = data.trailers.firstNotNullOfOrNull { YouTube.videoId(it.extractorUrl) }
            ?: YouTube.search("${data.name} ${data.year ?: ""} bande annonce", max = 1).firstOrNull()?.id
        if (id == null) Toast.makeText(context, R.string.trailer_none, Toast.LENGTH_SHORT).show()
        else {
            Links.playYouTube(context.applicationContext, id, data.name + " · " + context.getString(R.string.trailer))
            Nav.open(Screen.Player())
        }
    }

    fun share() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "${data.name}\n${data.url}")
        runCatching { context.startActivity(Intent.createChooser(send, data.name)) }
    }

    // Titres similaires : ceux de l'extension, sinon ceux de la même catégorie (MissaSimilar).
    val universes by Universes.state.collectAsState()
    val similar: List<XItem> = remember(data, universes) {
        data.recommendations?.takeIf { it.isNotEmpty() }?.map { XItem.from(it) }
            ?: similarFromUniverses(item, universes.values.flatMap { it.tiles })
    }

    Box(Modifier.fillMaxSize()) {
        val backdrop = data.backgroundPosterUrl ?: data.posterUrl ?: item.poster
        if (backdrop != null) {
            Backdrop(posterRequest(backdrop, data.posterHeaders ?: item.posterHeaders), wide)
        }
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(if (wide) 24.dp else 16.dp)) {
            item(key = "head") {
                Row {
                    if (wide) {
                        AsyncImage(
                            posterRequest(data.posterUrl ?: item.poster ?: "", data.posterHeaders ?: item.posterHeaders),
                            data.name, contentScale = ContentScale.Crop,
                            modifier = Modifier.width(190.dp).aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(10.dp)).background(XColors.Surface),
                        )
                        Spacer(Modifier.width(28.dp))
                    }
                    Column(Modifier.fillMaxWidth()) {
                        Text(data.name, color = XColors.Text, fontSize = if (wide) 30.sp else 22.sp, fontWeight = FontWeight.Bold)
                        val status = (data as? TvSeriesLoadResponse)?.showStatus ?: (data as? AnimeLoadResponse)?.showStatus
                        val meta = listOfNotNull(
                            data.year?.toString(),
                            data.duration?.let { stringResource(R.string.minutes, it) },
                            data.score?.toDouble(10)?.takeIf { it > 0 }?.let { "★ " + "%.1f".format(it) },
                            when (status) {
                                ShowStatus.Ongoing -> stringResource(R.string.status_ongoing)
                                ShowStatus.Completed -> stringResource(R.string.status_completed)
                                else -> null
                            },
                            data.tags?.take(4)?.joinToString(" · ")?.ifBlank { null },
                        ).joinToString("   ")
                        Text(meta, color = XColors.TextDim, fontSize = if (wide) 14.sp else 12.sp, modifier = Modifier.padding(vertical = if (wide) 8.dp else 6.dp))
                        data.plot?.let {
                            // Sur téléphone : 4 lignes, le reste au toucher (le texte ne pousse plus les épisodes hors de l'écran).
                            var more by remember { mutableStateOf(false) }
                            Text(it, color = XColors.Text, fontSize = if (wide) 15.sp else 13.sp, lineHeight = if (wide) 21.sp else 18.sp,
                                maxLines = if (more) 30 else if (wide) 6 else 4, overflow = TextOverflow.Ellipsis,
                                modifier = if (wide) Modifier else Modifier.clickable { more = !more })
                        }
                        Spacer(Modifier.height(if (wide) 16.dp else 10.dp))
                        if (!wide) {
                            // Téléphone (demande du propriétaire) : « Regarder » sur toute la
                            // largeur, puis les autres actions en grille de 3 : rien ne défile.
                            val first = playable.firstOrNull()
                            if (first != null) {
                                val playFocus = remember { FocusRequester() }
                                LaunchedEffect(playFocus) { runCatching { playFocus.requestFocus() } }
                                if (resume != null) {
                                    val where = listOfNotNull(
                                        listOfNotNull(resume.season?.let { "S$it" }, resume.episode?.let { "E$it" }).joinToString("").ifBlank { null },
                                        resume.positionMs.takeIf { it > 0 }?.let { formatTime(it) },
                                    ).joinToString(" · ")
                                    XButton(
                                        "▶  " + stringResource(R.string.resume) + if (where.isNotBlank()) "  ($where)" else "",
                                        modifier = Modifier.fillMaxWidth().focusRequester(playFocus),
                                    ) { Play.resume(context, resume) }
                                } else {
                                    XButton("▶  " + stringResource(R.string.watch), modifier = Modifier.fillMaxWidth().focusRequester(playFocus)) { play(first) }
                                }
                            }
                            val cells = buildList<@Composable (Modifier) -> Unit> {
                                if (resume != null && first != null) add { m ->
                                    GridAction("↺", stringResource(R.string.from_start), m) {
                                        play(playable.firstOrNull { it.data == resume.dataUrl } ?: first, fromStart = true)
                                    }
                                }
                                add { m -> GridAction(if (favorite) "♥" else "♡", stringResource(R.string.favorite), m) { Library.toggleFavorite(item, Play.universe) } }
                                if (sourceCount > 1) add { m -> GridSelect(stringResource(R.string.filter_source), item.apiName, m, onClick = onChooseSource) }
                                add { m -> GridAction("▷", stringResource(R.string.trailer), m) { trailer() } }
                                add { m -> GridAction("↗", stringResource(R.string.share), m, dim = true) { share() } }
                                add { m -> GridAction("⌕", stringResource(R.string.search_elsewhere), m, dim = true) { Nav.search(data.name) } }
                            }
                            ControlGrid(cells, Modifier.padding(top = 8.dp))
                        } else LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            val first = playable.firstOrNull()
                            if (first != null) item {
                                // La télécommande arrive directement sur « Regarder » / « Reprendre ».
                                val playFocus = remember { FocusRequester() }
                                LaunchedEffect(playFocus) { runCatching { playFocus.requestFocus() } }
                                if (resume != null) {
                                    val where = listOfNotNull(
                                        listOfNotNull(resume.season?.let { "S$it" }, resume.episode?.let { "E$it" }).joinToString("").ifBlank { null },
                                        resume.positionMs.takeIf { it > 0 }?.let { formatTime(it) },
                                    ).joinToString(" · ")
                                    XButton(
                                        "▶  " + stringResource(R.string.resume) + if (where.isNotBlank()) "  ($where)" else "",
                                        modifier = Modifier.focusRequester(playFocus),
                                    ) { Play.resume(context, resume) }
                                } else {
                                    XButton("▶  " + stringResource(R.string.watch), modifier = Modifier.focusRequester(playFocus)) { play(first) }
                                }
                            }
                            if (resume != null && first != null) item {
                                ActionLink(stringResource(R.string.from_start), icon = "↺") {
                                    play(playable.firstOrNull { it.data == resume.dataUrl } ?: first, fromStart = true)
                                }
                            }
                            item {
                                ActionLink(stringResource(R.string.favorite), icon = if (favorite) "♥" else "♡") {
                                    Library.toggleFavorite(item, Play.universe)
                                }
                            }
                            if (sourceCount > 1) item {
                                SelectLink(stringResource(R.string.filter_source), item.apiName, onClick = onChooseSource)
                            }
                            item { ActionLink(stringResource(R.string.trailer), icon = "▷") { trailer() } }
                            item { ActionLink(stringResource(R.string.share), icon = "↗", dim = true) { share() } }
                            item { ActionLink(stringResource(R.string.search_elsewhere), icon = "⌕", dim = true) { Nav.search(data.name) } }
                        }
                    }
                }
            }
            data.actors?.takeIf { it.isNotEmpty() }?.let { actors ->
                item(key = "cast") {
                    Section(stringResource(R.string.cast))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(actors.take(30)) { a ->
                            Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(72.dp).clip(CircleShape).background(XColors.SurfaceHigh), contentAlignment = Alignment.Center) {
                                    if (a.actor.image != null) AsyncImage(a.actor.image, a.actor.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else Text(a.actor.name.take(1), color = XColors.TextDim, fontSize = 24.sp)
                                }
                                Text(a.actor.name, color = XColors.Text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp))
                                (a.roleString ?: a.voiceActor?.name)?.let {
                                    Text(it, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            if (episodes.isNotEmpty()) {
                if (seasons.size > 1) item(key = "seasons") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 24.dp)) {
                        items(seasons.keys.toList()) { n -> Pill(stringResource(R.string.season, n), n == season) { season = n } }
                    }
                }
                item(key = "eps") { Section(stringResource(R.string.episodes) + " (" + seasons[season].orEmpty().size + ")") }
                items(seasons[season].orEmpty(), key = { "ep_" + it.data }) { ep ->
                    val p = progressByData[Library.dataKey(item.apiName, ep.data)]
                    EpisodeItem(ep, p?.fraction ?: 0f, p?.watched == true, current = resume?.dataUrl == ep.data, wide = wide) {
                        playable.firstOrNull { it.data == ep.data }?.let { play(it) }
                    }
                }
            }
            if (similar.isNotEmpty()) item(key = "similar") {
                Section(stringResource(R.string.similar))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(similar, key = { it.apiName + it.url }) { rec -> PosterCard(rec, false) { Play.open(context, rec) } }
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) = Text(
    text, color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
)

private fun similarFromUniverses(item: XItem, tiles: List<Tile>): List<XItem> {
    val mine = tiles.firstOrNull { t -> t.sources.any { it.url == item.url && it.apiName == item.apiName } } ?: return emptyList()
    val cats = mine.categories.toSet()
    return tiles.asSequence()
        .filter { it.key != mine.key && it.categories.any { c -> c in cats } }
        .distinctBy { it.key }
        .sortedByDescending { t -> t.categories.count { it in cats } }
        .take(20).map { it.item }.toList()
}

/**
 * Ligne d'épisode (demande du propriétaire) : liste simple avec petite miniature, sans carte
 * ni fond ; numéro, titre, durée et deux lignes de résumé ; filet fin entre les épisodes.
 */
@Composable
private fun EpisodeItem(ep: Episode, fraction: Float, watched: Boolean, current: Boolean, wide: Boolean, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth()
                .focusCard(RoundedCornerShape(8.dp), onClick = onClick)
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(if (wide) 140.dp else 104.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(XColors.SurfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (ep.posterUrl != null) AsyncImage(ep.posterUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text(ep.episode?.toString() ?: "•", color = XColors.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("▶", color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center)
                    .background(Color(0x99000000), CircleShape).padding(horizontal = 7.dp, vertical = 3.dp))
                if (watched) Badge("✓", XColors.Focus, Modifier.align(Alignment.TopEnd).padding(3.dp), XColors.OnAccent)
                if (fraction > 0f) ProgressLine(fraction, Modifier.align(Alignment.BottomStart))
            }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                val number = ep.episode?.let { stringResource(R.string.episode_n, it) }
                Text(
                    listOfNotNull(number, ep.name?.takeIf { it != number }).joinToString(" · "),
                    color = if (current) XColors.Accent else XColors.Text, fontSize = if (wide) 15.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                ep.runTime?.takeIf { it > 0 }?.let {
                    Text(stringResource(R.string.minutes, it), color = XColors.TextDim, fontSize = 11.sp)
                }
                ep.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = XColors.TextDim, fontSize = if (wide) 13.sp else 12.sp, lineHeight = if (wide) 17.sp else 15.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(XColors.Divider))
    }
}

/** Fiche courte d'une vidéo YouTube (Docs & Live, Enfants). */
@Composable
private fun YouTubeDetail(item: XItem) {
    val context = LocalContext.current
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Box(Modifier.fillMaxSize()) {
        item.poster?.let {
            Backdrop(it, wide)
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
            Row {
                AsyncImage(
                    item.poster, item.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(if (wide) 360.dp else 160.dp).aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp)).background(XColors.Surface),
                )
                Spacer(Modifier.width(24.dp))
                Column {
                    Text(item.name, color = XColors.Text, fontSize = if (wide) 26.sp else 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(
                        item.subtitle,
                        item.minutes?.let { stringResource(R.string.minutes, it) },
                        if (item.live) stringResource(R.string.badge_live) else null,
                        "YouTube",
                    ).joinToString("   ")
                    Text(meta, color = XColors.TextDim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                    val playFocus = remember { FocusRequester() }
                    LaunchedEffect(playFocus) { runCatching { playFocus.requestFocus() } }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                        XButton(
                            "▶  " + stringResource(if (item.live) R.string.watch_live else R.string.watch),
                            modifier = Modifier.focusRequester(playFocus),
                        ) { Play.youtube(context, item) }
                        XButton(stringResource(R.string.search_elsewhere), primary = false) { Nav.search(item.name) }
                    }
                }
            }
        }
    }
}

/**
 * Image de fond de la fiche : bandeau de 240 dp en haut (230 sur téléphone), sans flou, fondu
 * vers le fond par un dégradé bas léger (consigne « pastilles », section 7).
 */
@Composable
private fun Backdrop(model: Any, wide: Boolean) {
    Box(Modifier.fillMaxWidth().height(if (wide) 240.dp else 230.dp)) {
        AsyncImage(model, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.45f))
        Box(
            Modifier.fillMaxSize().background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0.4f to androidx.compose.ui.graphics.Color.Transparent, 1f to XColors.Background,
                ),
            ),
        )
    }
}
