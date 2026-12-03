package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.catalog.Catalog
import com.missax.core.catalog.Details
import com.missax.core.db.HistoryEntry
import com.missax.core.db.Library
import com.missax.core.plugins.Extensions
import com.missax.core.universe.Tile
import com.missax.core.universe.URow
import com.missax.core.universe.UniverseContent
import com.missax.core.universe.Universes
import com.missax.core.universe.XUniverse
import com.missax.core.youtube.YouTubeCatalog
import kotlinx.coroutines.delay

enum class Sort { RECOMMENDED, AZ, RATING }

/** Filtres d'un univers, gardés en mémoire quand on passe d'un univers à l'autre. */
class UFilter {
    var chip by mutableStateOf<String?>(null)
    var excluded by mutableStateOf(emptySet<String>())
    var sort by mutableStateOf(Sort.RECOMMENDED)
    var expanded by mutableStateOf(false)

    val active get() = chip != null || excluded.isNotEmpty() || sort != Sort.RECOMMENDED
    fun reset() { chip = null; excluded = emptySet(); sort = Sort.RECOMMENDED }

    fun apply(tiles: List<Tile>): List<Tile> {
        val kept = if (excluded.isEmpty()) tiles
        else tiles.filter { t -> t.sources.any { it.apiName !in excluded } }
        return when (sort) {
            Sort.RECOMMENDED -> kept
            Sort.AZ -> kept.sortedBy { it.item.name.lowercase() }
            Sort.RATING -> kept.sortedByDescending { it.item.score }
        }
    }

    companion object {
        private val all = HashMap<XUniverse, UFilter>()
        fun of(u: XUniverse) = all.getOrPut(u) { UFilter() }
    }
}

private const val FIRST_ROWS = 8
private const val FIRST_CHIPS = 8

/** Largeur d'une affiche et nombre de colonnes d'une grille. */
fun gridColumns(width: Dp, horizontal: Boolean = false): Int {
    val card = if (horizontal) 220.dp + 14.dp else 128.dp + 14.dp
    return ((width - 48.dp) / card).toInt().coerceAtLeast(2)
}

/** Modèle commun d'un écran d'univers (cahier des charges, section 4). */
@Composable
fun UniverseScreen(u: XUniverse) {
    val context = LocalContext.current
    val all by Universes.state.collectAsState()
    val ext by Extensions.state.collectAsState()
    val catalog by Catalog.state.collectAsState()
    val content = all[u.id] ?: UniverseContent()
    val f = remember(u) { UFilter.of(u) }
    val title = stringResource(u.title)

    val rows = remember(content, f.excluded, f.sort) {
        content.rows.map { it.copy(tiles = f.apply(it.tiles)) }.filter { it.tiles.isNotEmpty() }
    }
    val featured = remember(content) {
        // Accueil et univers des extensions : on met d'abord en avant leurs titres (fiches riches).
        val youtubeFed = u == XUniverse.DOCS || u == XUniverse.KIDS
        featuredOf(content.rows) { youtubeFed || !it.item.isYouTube }.ifEmpty { featuredOf(content.rows) { true } }
    }
    var sourcesOpen by remember { mutableStateOf(false) }
    var chipsOpen by remember { mutableStateOf(false) }
    val history by Library.history.collectAsState()
    val resume = remember(history, u) {
        history.filter { !it.finished && (u == XUniverse.HOME || it.universe == u.id) }.take(20)
    }
    val favEntries by Library.favorites.collectAsState()
    val favorites = remember(favEntries) { favEntries.mapNotNull { it.xItem } }
    var options by remember { mutableStateOf<HistoryEntry?>(null) }
    var removed by remember { mutableStateOf<HistoryEntry?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            // Place du carrousel toujours réservée : sinon la liste garde sa position sous lui.
            if (featured.isNotEmpty() || content.rows.isEmpty()) item(key = "carousel") {
                if (featured.isNotEmpty()) Carousel(featured, u, wide)
                else Box(Modifier.fillMaxWidth().height(if (wide) 340.dp else 260.dp).background(XColors.Surface))
            }
            if (resume.isNotEmpty()) item(key = "resume") {
                ResumeRow(resume, audio = u == XUniverse.MUSIC || u == XUniverse.PODCASTS || u == XUniverse.RADIO,
                    onOptions = { options = it })
            }
            if (u == XUniverse.HOME) item(key = "explore") { ExploreUniverses() }

            // États obligatoires quand il n'y a rien à montrer.
            if (content.rows.isEmpty()) {
                item(key = "empty") {
                    val youtubeFed = u == XUniverse.DOCS || u == XUniverse.KIDS
                    when {
                        ext.loading || catalog.refreshing -> ShimmerRows()
                        !Play.online(context) -> EmptyState(stringResource(R.string.empty_offline), stringResource(R.string.action_retry)) {
                            Catalog.refresh(); YouTubeCatalog.refreshAll()
                        }
                        !youtubeFed && ext.providers.isEmpty() -> EmptyState(
                            stringResource(R.string.empty_no_extension), stringResource(R.string.action_setup),
                        ) { Nav.go(Page.SETTINGS) }
                        else -> EmptyState(stringResource(R.string.empty_universe, title), stringResource(R.string.action_refresh)) {
                            Catalog.refresh(); YouTubeCatalog.refreshAll()
                        }
                    }
                }
                return@LazyColumn
            }

            item(key = "chips") {
                ChipBar(content.rows, f) { chipsOpen = true }
            }
            item(key = "filters") {
                FilterBar(content, f, catalog.updatedAt, catalog.refreshing) { sourcesOpen = true }
            }

            val chip = f.chip
            if (chip != null) {
                // Une catégorie choisie : toute la catégorie en grille.
                val tiles = f.apply(content.tiles.filter { chip in it.categories })
                if (tiles.isEmpty()) item(key = "nofilter") { NoResult(f) }
                val horizontal = content.rows.firstOrNull { it.id == chip }?.horizontal == true
                val cols = gridColumns(maxWidth, horizontal)
                tileGrid(tiles, cols, horizontal) { Play.open(context, it, tiles) }
            } else {
                if (rows.isEmpty()) item(key = "nofilter") { NoResult(f) }
                val shown = if (f.expanded) rows else rows.take(FIRST_ROWS)
                items(shown, key = { "row_" + it.id }) { row ->
                    RowSection(row, onSeeAll = { Nav.open(Screen.Grid(u, row.id)) }) { Play.open(context, it, row.tiles) }
                }
                if (u == XUniverse.HOME && favorites.isNotEmpty() && f.chip == null) item(key = "favorites") {
                ItemRow(stringResource(R.string.favorites), favorites) { Play.open(context, it, favorites) }
            }
            if (rows.size > FIRST_ROWS && !f.expanded) item(key = "more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        XButton(stringResource(R.string.more_categories, rows.size - FIRST_ROWS), primary = false) {
                            f.expanded = true
                        }
                    }
                }
            }
        }
    }

    options?.let { entry ->
        ResumeOptions(entry, onRemove = { Library.remove(entry); removed = entry; options = null },
            onClear = { Library.clearHistory(); options = null }, onClose = { options = null })
    }
    removed?.let { entry ->
        LaunchedEffect(entry) { delay(6_000); removed = null }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Row(
                Modifier.padding(24.dp).background(XColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.removed, entry.xItem?.name ?: entry.title), color = XColors.Text, fontSize = 14.sp,
                    modifier = Modifier.padding(end = 16.dp))
                XButton(stringResource(R.string.undo), primary = false) { Library.restore(entry); removed = null }
            }
        }
    }
    if (sourcesOpen) SourcesDialog(title, content, f) { sourcesOpen = false }
    if (chipsOpen) CategoriesDialog(content.rows, f) { chipsOpen = false }
}

/** Grille de tuiles dans une LazyColumn (une ligne = un item). */
fun androidx.compose.foundation.lazy.LazyListScope.tileGrid(
    tiles: List<Tile>,
    columns: Int,
    horizontal: Boolean,
    onTile: (Tile) -> Unit,
) {
    val lines = tiles.chunked(columns)
    items(lines.size, key = { "grid_$it" }) { i ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            lines[i].forEach { tile -> TileCard(tile, horizontal) { onTile(tile) } }
        }
    }
}

@Composable
private fun NoResult(f: UFilter) =
    EmptyState(stringResource(R.string.empty_filter), stringResource(R.string.action_reset_filters)) { f.reset() }

/** 5 à 8 titres avec affiche, pris en tête des premières rangées. */
private fun featuredOf(rows: List<URow>, accept: (Tile) -> Boolean): List<Tile> {
    val out = LinkedHashMap<String, Tile>()
    var depth = 0
    while (out.size < 8 && depth < 6) {
        for (row in rows.take(6)) {
            val t = row.tiles.getOrNull(depth) ?: continue
            if (t.item.poster != null && accept(t)) out.putIfAbsent(t.key, t)
            if (out.size >= 8) break
        }
        depth++
    }
    return out.values.toList()
}

@Composable
private fun Carousel(tiles: List<Tile>, u: XUniverse, wide: Boolean) {
    val context = LocalContext.current
    var index by remember(tiles) { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(tiles, focused, Prefs.dataSaver) {
        if (Prefs.dataSaver || focused || tiles.size < 2) return@LaunchedEffect
        while (true) {
            delay(8_000)
            index = (index + 1) % tiles.size
        }
    }
    val tile = tiles[index % tiles.size]
    var details by remember(tile) { mutableStateOf(Details.cached(tile.item)) }
    LaunchedEffect(tile) {
        if (details == null && !Prefs.dataSaver && !tile.item.isYouTube) details = Details.load(tile.item, 12_000)
    }
    val d = details
    val live = tile.item.live || u == XUniverse.LIVE || u == XUniverse.SPORTS
    val audio = u == XUniverse.MUSIC || u == XUniverse.PODCASTS || u == XUniverse.RADIO

    fun step(delta: Int) { index = (index + delta + tiles.size) % tiles.size }

    Box(
        Modifier.fillMaxWidth().height(if (wide) 340.dp else 260.dp)
            .onFocusChanged { focused = it.hasFocus },
    ) {
        val image = d?.backgroundPosterUrl ?: tile.item.poster
        if (image != null) {
            AsyncImage(
                model = posterRequest(image, tile.item.posterHeaders), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(XColors.Background, XColors.Background.copy(alpha = 0.6f), Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, XColors.Background), startY = 300f)))
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 20.dp, end = 24.dp)
                .fillMaxWidth(if (wide) 0.55f else 1f),
        ) {
            Text(stringResource(R.string.featured).uppercase(), color = XColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                d?.name ?: tile.item.name, color = XColors.Text, fontSize = if (wide) 30.sp else 24.sp,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                (d?.year ?: tile.item.year)?.toString(),
                d?.tags?.take(3)?.joinToString(" · ")?.ifBlank { null },
                tile.item.subtitle,
                if (tile.sources.size > 1) stringResource(R.string.badge_sources, tile.sources.size) else tile.item.apiName,
            ).joinToString("   ")
            Text(meta, color = XColors.TextDim, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(vertical = 4.dp))
            d?.plot?.let {
                Text(it, color = XColors.Text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val watch = when {
                    audio -> R.string.listen
                    live -> R.string.watch_live
                    else -> R.string.watch
                }
                XButton(
                    "▶  " + stringResource(watch),
                    modifier = Modifier.onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft) { step(-1); true } else false
                    },
                ) { Play.watch(context, tile) }
                XButton(
                    stringResource(R.string.more_info), primary = false,
                    modifier = Modifier.onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) { step(1); true } else false
                    },
                ) { Nav.openTile(tile) }
            }
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            tiles.indices.forEach { i ->
                Box(
                    Modifier.size(if (i == index) 9.dp else 7.dp)
                        .background(if (i == index) XColors.Accent else Color(0x88FFFFFF), CircleShape),
                )
            }
        }
    }
}

/** Les 11 cartes « Explorer les univers » de l'Accueil. */
@Composable
private fun ExploreUniverses() {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.explore_universes), color = XColors.Text, fontSize = 18.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp, bottom = 6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(XUniverse.content, key = { it.id }) { u -> UniverseCard(u, Modifier.width(170.dp)) { Nav.go(u) } }
        }
    }
}

@Composable
fun UniverseCard(u: XUniverse, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.heightIn(min = 96.dp).focusCard(shape, onClick = onClick)
            .background(Brush.linearGradient(listOf(XColors.SurfaceHigh, XColors.Surface)), shape)
            .padding(12.dp),
    ) {
        Text(u.icon, fontSize = 24.sp)
        Text(stringResource(u.shortTitle), color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(stringResource(u.subtitle), color = XColors.TextDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ChipBar(rows: List<URow>, f: UFilter, onMore: () -> Unit) {
    if (rows.size < 2) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "all") { Pill(stringResource(R.string.chip_all), f.chip == null) { f.chip = null } }
        val first = rows.take(FIRST_CHIPS).toMutableList()
        // La catégorie choisie depuis « Plus… » reste visible.
        rows.firstOrNull { it.id == f.chip }?.let { if (it !in first) first += it }
        items(first, key = { it.id }) { row ->
            Pill(stringResource(row.chipRes), f.chip == row.id) { f.chip = if (f.chip == row.id) null else row.id }
        }
        if (rows.size > FIRST_CHIPS) item(key = "more") { Pill(stringResource(R.string.chip_more), false, onClick = onMore) }
    }
}

@Composable
private fun FilterBar(content: UniverseContent, f: UFilter, updatedAt: Long, refreshing: Boolean, onSources: () -> Unit) {
    val total = content.sources.size
    val kept = content.sources.keys.count { it !in f.excluded }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item {
            Pill(
                if (f.excluded.isEmpty()) stringResource(R.string.sources_all, total)
                else stringResource(R.string.sources_some, kept, total),
                f.excluded.isNotEmpty(), onClick = onSources,
            )
        }
        item { Spacer(Modifier.width(8.dp)) }
        items(Sort.entries.toList()) { s ->
            val label = when (s) {
                Sort.RECOMMENDED -> R.string.sort_recommended
                Sort.AZ -> R.string.sort_az
                Sort.RATING -> R.string.sort_rating
            }
            Pill(stringResource(label), f.sort == s) { f.sort = s }
        }
        item { UpdatedLabel(updatedAt, refreshing, Modifier.padding(start = 12.dp)) }
    }
}

/** « Mis à jour à l'instant / il y a N min ». */
@Composable
fun UpdatedLabel(updatedAt: Long, refreshing: Boolean, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val text = when {
        refreshing -> stringResource(R.string.updating)
        updatedAt <= 0L -> return
        else -> {
            val min = ((now - updatedAt) / 60_000).toInt()
            when {
                min < 1 -> stringResource(R.string.updated_now)
                min < 60 -> stringResource(R.string.updated_min, min)
                else -> stringResource(R.string.updated_hours, min / 60)
            }
        }
    }
    Text(text, color = XColors.TextDim, fontSize = 12.sp, modifier = modifier)
}

@Composable
private fun SourcesDialog(title: String, content: UniverseContent, f: UFilter, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var excluded by remember { mutableStateOf(f.excluded) }
    TvDialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp)
                .background(XColors.Surface, RoundedCornerShape(16.dp)).padding(20.dp),
        ) {
            Text(stringResource(R.string.sources_title, title), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.sources_search)) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(stringResource(R.string.select_all), false) { excluded = emptySet() }
                Pill(stringResource(R.string.select_none), false) { excluded = content.sources.keys }
            }
            val list = content.sources.entries.sortedByDescending { it.value }
                .filter { query.isBlank() || it.key.contains(query, true) }
            val searchOnly = content.searchOnly.filter { it !in content.sources && (query.isBlank() || it.contains(query, true)) }
            LazyColumn(Modifier.weight(1f, fill = false).padding(vertical = 8.dp)) {
                items(list, key = { it.key }) { (name, count) ->
                    val checked = name !in excluded
                    Row(
                        Modifier.fillMaxWidth()
                            .focusCard(RoundedCornerShape(8.dp)) { excluded = if (checked) excluded + name else excluded - name }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked, onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = XColors.Accent, checkmarkColor = XColors.OnAccent),
                        )
                        Text(name, color = XColors.Text, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Text(stringResource(R.string.source_titles, count), color = XColors.TextDim, fontSize = 13.sp)
                    }
                }
                items(searchOnly, key = { "so_$it" }) { name ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(name, color = XColors.TextDim, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 32.dp))
                        Text(stringResource(R.string.search_only), color = XColors.TextDim, fontSize = 12.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                XButton(stringResource(R.string.cancel), primary = false, onClick = onClose)
                XButton(stringResource(R.string.ok)) { f.excluded = excluded; onClose() }
            }
        }
    }
}

@Composable
private fun CategoriesDialog(rows: List<URow>, f: UFilter, onClose: () -> Unit) {
    TvDialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp)
                .background(XColors.Surface, RoundedCornerShape(16.dp)).padding(20.dp),
        ) {
            Text(stringResource(R.string.categories), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            LazyColumn(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.id }) { row ->
                    Pill(stringResource(row.titleRes) + "  (" + row.tiles.size + ")", f.chip == row.id, Modifier.fillMaxWidth()) {
                        f.chip = row.id; onClose()
                    }
                }
            }
        }
    }
}

/** « Reprendre la lecture » / « Reprendre l'écoute » : barre de progression sur chaque vignette. */
@Composable
private fun ResumeRow(entries: List<HistoryEntry>, audio: Boolean, onOptions: (HistoryEntry) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            stringResource(if (audio) R.string.universe_resume_listening_title else R.string.universe_resume_watching_title),
            color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp, bottom = 6.dp),
        )
        val horizontal = entries.all { it.xItem?.isYouTube == true }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(entries, key = { it.showKey }) { e ->
                val item = e.xItem ?: return@items
                val label = listOfNotNull(
                    listOfNotNull(e.season?.let { "S$it" }, e.episode?.let { "E$it" }).joinToString("").ifBlank { null },
                    // Durée de plus de 6 h : source mal décrite, on ne l’affiche pas.
                    if (e.durationMs in 1..6 * 3_600_000L) formatTime(e.durationMs - e.positionMs) else null,
                ).joinToString(" · ")
                PosterCard(
                    item.copy(subtitle = label.ifBlank { null }), horizontal, progress = e.fraction,
                    onLongClick = { onOptions(e) },
                ) { Play.resume(context, e) }
            }
        }
    }
}

@Composable
private fun ResumeOptions(entry: HistoryEntry, onRemove: () -> Unit, onClear: () -> Unit, onClose: () -> Unit) {
    TvDialog(onDismissRequest = onClose) {
        Column(
            Modifier.background(XColors.Surface, RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(entry.xItem?.name ?: entry.title, color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            XButton(stringResource(R.string.remove), modifier = Modifier.fillMaxWidth(), onClick = onRemove)
            XButton(stringResource(R.string.clear_all), primary = false, modifier = Modifier.fillMaxWidth(), onClick = onClear)
            XButton(stringResource(R.string.cancel), primary = false, modifier = Modifier.fillMaxWidth(), onClick = onClose)
        }
    }
}
