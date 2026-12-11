package com.missax.ui

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextAlign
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    val wide = Device.wide(androidx.compose.ui.platform.LocalContext.current)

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

    val first = playable.firstOrNull()
    val headers = data.posterHeaders ?: item.posterHeaders
    // Image large si elle existe et se charge, sinon l'affiche.
    val landscape = data.backgroundPosterUrl?.takeIf { it.isNotBlank() && it !in Ambient.broken }
    val image = landscape ?: data.posterUrl ?: item.poster
    var more by remember { mutableStateOf(false) }
    val status = (data as? TvSeriesLoadResponse)?.showStatus ?: (data as? AnimeLoadResponse)?.showStatus
    val chips = listOfNotNull(
        data.year?.toString(),
        data.duration?.takeIf { it in 1..600 }?.let { stringResource(R.string.minutes, it) },
        when (status) {
            ShowStatus.Ongoing -> stringResource(R.string.status_ongoing)
            ShowStatus.Completed -> stringResource(R.string.status_completed)
            else -> null
        },
    ) + data.tags.orEmpty().filter { it.length <= 18 }.take(if (wide) 3 else 2)
    val score = data.score?.toDouble(10)?.takeIf { it > 0 }
    // « Reprendre · S1 E4 » : ce que lance le grand bouton, et ce qu'il reste à voir.
    val playLabel = if (resume != null) listOfNotNull(
        stringResource(R.string.resume),
        listOfNotNull(resume.season?.let { "S$it" }, resume.episode?.let { "E$it" }).joinToString(" ").ifBlank { null },
    ).joinToString(" · ") else stringResource(R.string.watch)
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(playFocus) { runCatching { playFocus.requestFocus() } }
    fun start() { if (resume != null) Play.resume(context, resume) else first?.let { play(it) } }
    fun restart() { first?.let { f -> play(playable.firstOrNull { it.data == resume?.dataUrl } ?: f, fromStart = true) } }

    val cast = data.actors.orEmpty()
    val tabs = listOfNotNull(
        DetailTab.EPISODES.takeIf { episodes.isNotEmpty() },
        DetailTab.SIMILAR.takeIf { similar.isNotEmpty() },
        DetailTab.CAST.takeIf { cast.isNotEmpty() },
    )
    var picked by remember(data) { mutableStateOf<DetailTab?>(null) }
    val tab = picked?.takeIf { it in tabs } ?: tabs.firstOrNull()
    val side = if (wide) 24.dp else 16.dp

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tv = remember { isTv(context) }
        val columns = gridColumns(maxWidth, false)
        // Grand écran : l'image occupe la droite et se fond dans la page.
        if (wide && image != null) androidx.compose.runtime.DisposableEffect(image) {
            Ambient.page = Triple(image, headers, landscape != null)
            onDispose { Ambient.page = null }
        }
        // Défilement au plus court : le titre reste visible quand « Regarder » prend le focus.
        val shortest = remember { object : androidx.compose.foundation.gestures.BringIntoViewSpec {} }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides shortest) {
        LazyColumn(Modifier.fillMaxSize().then(if (wide) Modifier.safeDrawingPadding() else Modifier.navigationBarsPadding()),
            contentPadding = PaddingValues(top = if (wide) 24.dp else 0.dp, bottom = 32.dp)) {
            if (wide) item(key = "head") {
                Column(Modifier.fillMaxWidth(0.6f).padding(horizontal = side)) {
                    Text(data.name, color = XColors.Text, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        score?.let { InfoChip("★ " + "%.1f".format(it), accent = true) }
                        chips.forEach { InfoChip(it) }
                    }
                    data.plot?.let(::plainText)?.let {
                        Text(it, color = Color(0xFFCBD5E1), fontSize = 15.sp, lineHeight = 21.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    if (first != null) Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        XButton("▶  $playLabel", modifier = Modifier.focusRequester(playFocus)) { start() }
                        if (resume != null) ResumeProgress(resume, Modifier.padding(start = 18.dp).width(220.dp))
                    }
                }
                LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = side - 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (resume != null && first != null) item { ActionLink(stringResource(R.string.from_start), icon = "↺") { restart() } }
                    item { ActionLink(stringResource(R.string.favorite), icon = if (favorite) "♥" else "♡") { Library.toggleFavorite(item, Play.universe) } }
                    if (sourceCount > 1) item { SelectLink(stringResource(R.string.filter_source), item.apiName, onClick = onChooseSource) }
                    item { ActionLink(stringResource(R.string.trailer), icon = "▷") { trailer() } }
                    if (!tv) item { ActionLink(stringResource(R.string.share), icon = "↗", dim = true) { share() } }
                    item { ActionLink(stringResource(R.string.search_elsewhere), icon = "⌕", dim = true) { Nav.search(data.name) } }
                }
            } else item(key = "head") {
                // Téléphone : grande image en haut, jusque sous la barre d'état, fondue dans la page.
                Box(Modifier.fillMaxWidth().height(if (landscape != null) 300.dp else 380.dp)) {
                    if (image != null) AsyncImage(
                        posterRequest(largePoster(image), headers), null, contentScale = ContentScale.Crop, onError = { Ambient.broken = Ambient.broken + image },
                        alignment = androidx.compose.ui.BiasAlignment(0f, if (landscape != null) 0f else -0.7f), modifier = Modifier.fillMaxSize(),
                    )
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0f to XColors.Background.copy(alpha = 0.55f), 0.25f to Color.Transparent, 0.55f to Color.Transparent, 1f to XColors.Background)))
                    Box(Modifier.statusBarsPadding().padding(start = 12.dp, top = 6.dp).size(44.dp)
                        .focusCard(CircleShape) { Nav.back() }.background(Color(0x80000000)), contentAlignment = Alignment.Center) {
                        XIcon(R.drawable.ic_arrow_back, Color.White, size = 22, description = stringResource(R.string.back))
                    }
                    Text(data.name, color = XColors.Text, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 4.dp))
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = side), horizontalAlignment = Alignment.CenterHorizontally) {
                    FlowRow(Modifier.padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        score?.let { InfoChip("★ " + "%.1f".format(it), accent = true) }
                        chips.forEach { InfoChip(it) }
                    }
                    if (first != null) PillButton("▶   $playLabel", Modifier.fillMaxWidth().focusRequester(playFocus)) { start() }
                    if (resume != null) ResumeProgress(resume, Modifier.fillMaxWidth().padding(top = 10.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        LabeledAction(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline, stringResource(R.string.favorites), favorite) {
                            Library.toggleFavorite(item, Play.universe)
                        }
                        LabeledAction(R.drawable.ic_trailer, stringResource(R.string.trailer)) { trailer() }
                        if (sourceCount > 1) LabeledAction(R.drawable.ic_source, stringResource(R.string.filter_source)) { onChooseSource() }
                        LabeledAction(R.drawable.ic_more_vert, stringResource(R.string.more_actions)) { more = true }
                    }
                }
                data.plot?.let(::plainText)?.takeIf { it.isNotBlank() }?.let { plot ->
                    var full by remember { mutableStateOf(false) }
                    var cut by remember { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 8.dp).clickable { full = !full }) {
                        Text(plot, color = Color(0xFFCBD5E1), fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (full) 40 else 3,
                            overflow = TextOverflow.Ellipsis, onTextLayout = { if (!full) cut = it.hasVisualOverflow })
                        if (cut) Text(stringResource(if (full) R.string.read_less else R.string.read_more), color = XColors.Accent, fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (tabs.isNotEmpty()) item(key = "tabs") {
                LazyRow(Modifier.padding(top = 10.dp, bottom = 4.dp), contentPadding = PaddingValues(horizontal = side - 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 8.dp)) {
                    items(tabs) { t -> Pill(stringResource(t.label), t == tab) { picked = t } }
                }
            }
            when (tab) {
                DetailTab.EPISODES -> {
                    if (seasons.size > 1) item(key = "seasons") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = side), modifier = Modifier.padding(vertical = 6.dp)) {
                            items(seasons.keys.toList()) { n -> ChoiceChip(stringResource(R.string.season, n), n == season) { season = n } }
                        }
                    }
                    items(seasons[season].orEmpty(), key = { "ep_" + it.data }) { ep ->
                        val p = progressByData[Library.dataKey(item.apiName, ep.data)]
                        Box(Modifier.padding(horizontal = side - 4.dp)) {
                            EpisodeItem(ep, p?.fraction ?: 0f, p?.watched == true, current = resume?.dataUrl == ep.data, wide = wide) {
                                playable.firstOrNull { it.data == ep.data }?.let { play(it) }
                            }
                        }
                    }
                }
                DetailTab.SIMILAR -> if (wide) item(key = "similar") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = side, vertical = 8.dp)) {
                        items(similar.distinctBy { it.apiName + it.url }, key = { it.apiName + it.url }) { rec -> PosterCard(rec, false) { Play.open(context, rec) } }
                    }
                } else items(similar.chunked(columns)) { line ->
                    Row(Modifier.padding(horizontal = side, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        line.forEach { rec -> PosterCard(rec, false) { Play.open(context, rec) } }
                    }
                }
                DetailTab.CAST -> item(key = "cast") { CastRow(cast, side) }
                null -> Unit
            }
        }
        }
    }
    if (more) TvDialog(onDismissRequest = { more = false }) {
        Column(Modifier.fillMaxWidth().background(XColors.Surface, RoundedCornerShape(16.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(data.name, color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
            if (resume != null && first != null) ChoiceRow(stringResource(R.string.from_start), false) { more = false; restart() }
            ChoiceRow(stringResource(R.string.search_elsewhere), false) { more = false; Nav.search(data.name) }
            ChoiceRow(stringResource(R.string.share), false) { more = false; share() }
        }
    }
}

private enum class DetailTab(val label: Int) { EPISODES(R.string.episodes), SIMILAR(R.string.similar), CAST(R.string.cast) }

/** Avancement de ce qu'on reprend : barre et temps restant. */
@Composable
private fun ResumeProgress(resume: com.missax.core.db.HistoryEntry, modifier: Modifier) {
    if (resume.durationMs <= 0) return
    Column(modifier) {
        ProgressLine(resume.fraction, Modifier.clip(CircleShape))
        Text(stringResource(R.string.time_remaining, formatTime((resume.durationMs - resume.positionMs).coerceAtLeast(0))),
            color = XColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
    }
}

/** Petite pastille de choix (saison). */
@Composable
fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit) = Text(
    text, color = if (selected) XColors.OnAccent else XColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    modifier = Modifier.focusCard(CircleShape, onClick = onClick).background(if (selected) XColors.Accent else Color(0x1FFFFFFF))
        .padding(horizontal = 16.dp, vertical = 8.dp),
)

@Composable
private fun CastRow(actors: List<com.lagradost.cloudstream3.ActorData>, side: androidx.compose.ui.unit.Dp) =
    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = side, vertical = 10.dp)) {
        items(actors.take(30)) { a ->
            Column(Modifier.width(84.dp).focusCard(RoundedCornerShape(10.dp)) { Nav.search(a.actor.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(72.dp).clip(CircleShape).background(XColors.SurfaceHigh), contentAlignment = Alignment.Center) {
                    if (a.actor.image != null) AsyncImage(a.actor.image, a.actor.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else Text(a.actor.name.take(1), color = XColors.TextDim, fontSize = 24.sp)
                }
                Text(a.actor.name, color = XColors.Text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                (a.roleString ?: a.voiceActor?.name)?.let {
                    Text(it, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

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
                    // « Episode 7 » de la source, déjà dit par le numéro : non répété.
                    listOfNotNull(number, ep.name?.takeIf { n -> number == null || !n.trim().matches(Regex("(?i)([ée]pisode|ep[.]?)[ ]*0*${ep.episode}")) }).joinToString(" · "),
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
    val wide = Device.wide(androidx.compose.ui.platform.LocalContext.current)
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
