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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.focus.focusRequester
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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

/** Univers à bannière-lecteur fixe (téléphone, tablette). */
private val STAGED = setOf(XUniverse.DOCS, XUniverse.KIDS, XUniverse.MUSIC, XUniverse.PODCASTS)

/** Univers remplis par YouTube : ils n'ont pas besoin d'extension. */
private val YOUTUBE_FED = setOf(XUniverse.DOCS, XUniverse.KIDS, XUniverse.SHORTS)

/** Largeur d'une affiche et nombre de colonnes d'une grille. */
fun gridColumns(width: Dp, horizontal: Boolean = false): Int {
    val card = if (horizontal) POSTER_WIDE + 16.dp else POSTER + 16.dp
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
    // Catalogue pas encore relu ou pas encore trié : on patiente, ce n'est pas « aucun contenu ».
    val sorted by Universes.sorted.collectAsState()
    val preparing = !catalog.loaded || (catalog.rows.isNotEmpty() && sorted !== catalog.rows)
    val f = remember(u) { UFilter.of(u) }
    val title = stringResource(u.title)

    val rows = remember(content, f.excluded, f.sort) {
        content.rows.map { it.copy(tiles = f.apply(it.tiles)) }.filter { it.tiles.isNotEmpty() }
    }
    val featured = remember(content) {
        // Accueil et univers des extensions : on met d'abord en avant leurs titres (fiches riches).
        val youtubeFed = u in YOUTUBE_FED
        featuredOf(content.rows) { youtubeFed || !it.item.isYouTube }.ifEmpty { featuredOf(content.rows) { true } }
    }
    // Bannières publicitaires (section 23.2) : au plus 2, sur la bannière de l'Accueil seulement.
    val promos by com.missax.core.account.Promos.state.collectAsState()
    val ads = remember(promos, u) { if (u == XUniverse.HOME) com.missax.core.account.Promos.forHome(promos) else emptyList() }
    val lang = if (androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("en") ||
        java.util.Locale.getDefault().language == "en") "en" else "fr"
    LaunchedEffect(u, lang) { if (u == XUniverse.HOME) com.missax.core.account.Promos.refresh(lang) }
    var sourcesOpen by remember { mutableStateOf(false) }
    var chipsOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    val history by Library.history.collectAsState()
    val resume = remember(history, u) {
        history.filter { !it.finished && (u == XUniverse.HOME || it.universe == u.id) }.take(20)
    }
    val favEntries by Library.favorites.collectAsState()
    val favorites = remember(favEntries) { favEntries.mapNotNull { it.xItem } }
    var options by remember { mutableStateOf<HistoryEntry?>(null) }
    var removed by remember { mutableStateOf<HistoryEntry?>(null) }

    // Bannière-lecteur (demande du propriétaire) : fixe en haut sur téléphone et tablette dans
    // Docs & Live, Enfants, Musique et Podcasts ; seules les rangées défilent dessous.
    val tv = remember { context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) }
    val fixed = !tv && u in STAGED && Stage.roomy(context)
    val ps by com.missax.core.player.XPlayer.state.collectAsState()
    androidx.compose.runtime.DisposableEffect(u) {
        onDispose { if (Stage.universe == u && Nav.current !is Screen.Player) Stage.close() }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val boxWidth = maxWidth
        val banner: @Composable () -> Unit = {
            StageBanner(u, wide) {
                if (featured.isNotEmpty()) Carousel(featured, ads, u, wide)
                else Box(Modifier.fillMaxWidth().height(heroHeight(wide)).background(XColors.Surface))
            }
        }
        Column(Modifier.fillMaxSize()) {
        if (fixed) banner()
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
            // Place du carrousel toujours réservée : sinon la liste garde sa position sous lui.
            val staged = Stage.universe == u || Stage.listensIn(u, ps.audio?.kind)
            if (!fixed && (featured.isNotEmpty() || content.rows.isEmpty() || staged)) item(key = "carousel") { banner() }
            if (resume.isNotEmpty()) item(key = "resume") {
                ResumeRow(resume, audio = u == XUniverse.MUSIC || u == XUniverse.PODCASTS || u == XUniverse.RADIO,
                    onOptions = { options = it })
            }
            // Accueil : les cartes « Explorer les univers » faisaient doublon avec la roue de
            // l'en-tête (demande du propriétaire) ; « Ma liste » prend leur place.
            if (u == XUniverse.HOME && favorites.isNotEmpty()) item(key = "favorites") {
                ItemRow(stringResource(R.string.favorites), favorites) { Play.open(context, it, favorites) }
            }

            // États obligatoires quand il n'y a rien à montrer.
            if (content.rows.isEmpty()) {
                item(key = "empty") {
                    val youtubeFed = u in YOUTUBE_FED
                    when {
                        ext.loading || catalog.refreshing || preparing -> ShimmerRows()
                        !Play.online(context) -> EmptyState(stringResource(R.string.empty_offline), stringResource(R.string.action_retry)) {
                            Catalog.refresh(); YouTubeCatalog.refreshAll()
                        }
                        // Box : aucune extension n'est chargée d'avance, on regarde celles qui sont installées.
                        !youtubeFed && (if (Extensions.batchMode) Extensions.installedCount() == 0 else ext.providers.isEmpty()) -> EmptyState(
                            stringResource(R.string.empty_no_extension), stringResource(R.string.action_setup),
                        ) { Nav.go(Page.SETTINGS) }
                        else -> EmptyState(stringResource(R.string.empty_universe, title), stringResource(R.string.action_refresh)) {
                            Catalog.refresh(); YouTubeCatalog.refreshAll()
                        }
                    }
                }
                return@LazyColumn
            }

            item(key = "filters") {
                FilterBar(content, f, catalog.updatedAt, catalog.refreshing,
                    onFilters = { chipsOpen = true }, onSources = { sourcesOpen = true }, onSort = { sortOpen = true })
            }

            val chip = f.chip
            if (chip != null) {
                // Une catégorie choisie : toute la catégorie en grille.
                val tiles = f.apply(content.tiles.filter { chip in it.categories })
                if (tiles.isEmpty()) item(key = "nofilter") { NoResult(f) }
                val horizontal = content.rows.firstOrNull { it.id == chip }?.horizontal == true
                val cols = gridColumns(boxWidth, horizontal)
                tileGrid(tiles, cols, horizontal) { Play.open(context, it, tiles) }
            } else {
                if (rows.isEmpty()) item(key = "nofilter") { NoResult(f) }
                val shown = if (f.expanded) rows else rows.take(FIRST_ROWS)
                items(shown, key = { "row_" + it.id }) { row ->
                    RowSection(row, onSeeAll = { Nav.open(Screen.Grid(u, row.id)) }) { Play.open(context, it, row.tiles) }
                }
            if (rows.size > FIRST_ROWS && !f.expanded) item(key = "more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        ActionLink(stringResource(R.string.more_categories, rows.size - FIRST_ROWS) + "  ›") { f.expanded = true }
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
    if (sortOpen) SortDialog(f) { sortOpen = false }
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
            horizontalArrangement = Arrangement.spacedBy(16.dp),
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

/** Hauteur des héros et bannières, partout (consigne « pastilles », section 7) : 240 dp, 230 dp sur téléphone. */
fun heroHeight(wide: Boolean) = if (wide) 240.dp else 230.dp

@Composable
private fun Carousel(tiles: List<Tile>, ads: List<com.missax.core.account.Promos.Promo>, u: XUniverse, wide: Boolean) {
    val context = LocalContext.current
    // Contenus et bannières : chaque bannière à sa place (1 à 8), sinon à la fin.
    val slides = remember(tiles, ads) {
        val l: MutableList<Any> = tiles.toMutableList()
        ads.sortedBy { it.position }.forEach { l.add((it.position - 1).coerceAtMost(l.size), it) }
        l.toList()
    }
    var index by remember(slides) { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    var refocus by remember { mutableStateOf(false) }
    var subscribe by remember { mutableStateOf(false) }
    val primary = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(slides, focused, Prefs.dataSaver) {
        if (Prefs.dataSaver || focused || slides.size < 2) return@LaunchedEffect
        while (true) {
            delay(8_000)
            index = (index + 1) % slides.size
        }
    }
    // Le bouton change en passant d'un contenu à une bannière : on lui rend le focus.
    LaunchedEffect(index) {
        if (!refocus) return@LaunchedEffect
        // Le nouveau bouton peut mettre quelques images à apparaître : on réessaie un court instant.
        repeat(10) { delay(40); runCatching { primary.requestFocus() }; if (focused) { refocus = false; return@LaunchedEffect } }
        refocus = false
    }
    val slide = slides[index % slides.size]
    val ad = slide as? com.missax.core.account.Promos.Promo
    val tile = slide as? Tile ?: tiles.first()
    var details by remember(tile) { mutableStateOf(Details.cached(tile.item)) }
    LaunchedEffect(tile) {
        // Box : pas de fiche complète ici. Le carrousel rechargeait une extension entière à chaque
        // image (toutes les 8 s) : la mémoire montait sans rien faire. Le titre et l'affiche suffisent.
        if (details == null && !Prefs.dataSaver && !Prefs.lightDevice && !tile.item.isYouTube) details = Details.load(tile.item, 12_000)
    }
    val d = details
    val live = tile.item.live || u == XUniverse.LIVE || u == XUniverse.SPORTS
    val audio = u == XUniverse.MUSIC || u == XUniverse.PODCASTS || u == XUniverse.RADIO

    fun step(delta: Int) { refocus = focused; index = (index + delta + slides.size) % slides.size }
    if (subscribe) SubscriptionDialog(startOnPlans = true) { subscribe = false }

    Box(
        Modifier.fillMaxWidth().height(heroHeight(wide))
            .onFocusChanged { focused = it.hasFocus },
    ) {
        if (ad != null) AdSlide(ad, wide, primary, ::step) { promoAction(context, ad) { subscribe = true } }
        else {
        val image = d?.backgroundPosterUrl ?: tile.item.poster
        if (image != null) {
            AsyncImage(
                model = posterRequest(image, tile.item.posterHeaders), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
        // Voile localisé derrière le texte (55–65 %), sans flou ; dégradé bas léger, juste pour
        // fondre l'image dans la page : les couleurs de l'image restent visibles.
        Box(Modifier.fillMaxHeight().fillMaxWidth(if (wide) 0.62f else 1f).background(
            Brush.horizontalGradient(listOf(XColors.Background.copy(alpha = 0.62f), XColors.Background.copy(alpha = 0.45f), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(0.35f).background(
            Brush.verticalGradient(listOf(Color.Transparent, XColors.Background.copy(alpha = 0.85f)))))
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 14.dp, end = 24.dp)
                .fillMaxWidth(if (wide) 0.55f else 1f),
        ) {
            Text(stringResource(R.string.featured).uppercase(), color = XColors.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp)
            Text(
                d?.name ?: tile.item.name, color = XColors.Text, fontSize = if (wide) 26.sp else 22.sp, lineHeight = if (wide) 30.sp else 26.sp,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                (d?.year ?: tile.item.year)?.toString(),
                d?.tags?.take(3)?.joinToString(" · ")?.ifBlank { null },
                tile.item.subtitle,
                tile.item.apiName.takeIf { tile.sources.size <= 1 },
            ).joinToString("   ")
            Text(meta, color = XColors.TextDim, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(vertical = 3.dp))
            d?.plot?.let {
                Text(it, color = XColors.Text, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            // Une seule action pleine (Regarder) ; « Plus d'infos » est un lien texte.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val watch = when {
                    audio -> R.string.listen
                    live -> R.string.watch_live
                    else -> R.string.watch
                }
                XButton(
                    "▶  " + stringResource(watch),
                    modifier = Modifier.focusRequester(primary).onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft) { step(-1); true } else false
                    },
                ) { Play.watch(context, tile) }
                ActionLink(
                    stringResource(R.string.more_info),
                    modifier = Modifier.onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) { step(1); true } else false
                    },
                ) { Nav.openTile(tile) }
            }
        }
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            slides.indices.forEach { i ->
                Box(
                    Modifier.size(if (i == index) 9.dp else 7.dp)
                        .background(if (i == index) XColors.Accent else Color(0x66FFFFFF), CircleShape),
                )
            }
        }
    }
}

/**
 * Bannière publicitaire (section 23.2) : image 16:9 (ou mobile sur téléphone en portrait),
 * texte et bouton sauf si le texte est dans l'image, mention discrète « Publicité ».
 * Vue comptée après 1 s d'affichage réel (une fois par jour).
 */
@Composable
private fun AdSlide(
    p: com.missax.core.account.Promos.Promo, wide: Boolean, primary: androidx.compose.ui.focus.FocusRequester,
    step: (Int) -> Unit, onClick: () -> Unit,
) {
    LaunchedEffect(p.id) { delay(1_000); com.missax.core.account.Promos.viewed(p) }
    val arrows = Modifier.onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown) false
        else when (it.key) { Key.DirectionLeft -> { step(-1); true }; Key.DirectionRight -> { step(1); true }; else -> false }
    }
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = if (!wide && p.imageMobile != null) p.imageMobile else p.image, contentDescription = p.title.ifBlank { null },
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
        if (p.textInImage) {
            // Le texte est dans l'image : toute la bannière est le bouton (OK de la télécommande).
            Box(Modifier.fillMaxSize().focusRequester(primary).then(arrows).focusCard(RoundedCornerShape(0.dp), onClick = onClick))
        } else {
            Box(Modifier.fillMaxHeight().fillMaxWidth(if (wide) 0.62f else 1f).background(
                Brush.horizontalGradient(listOf(XColors.Background.copy(alpha = 0.62f), XColors.Background.copy(alpha = 0.45f), Color.Transparent))))
            Column(
                Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 14.dp, end = 24.dp).fillMaxWidth(if (wide) 0.55f else 1f),
            ) {
                if (p.title.isNotBlank()) Text(p.title, color = XColors.Text, fontSize = if (wide) 26.sp else 22.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (p.subtitle.isNotBlank()) Text(p.subtitle, color = XColors.Text, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                Spacer(Modifier.height(10.dp))
                XButton(p.cta.ifBlank { stringResource(R.string.ad_cta_default) }, modifier = Modifier.focusRequester(primary).then(arrows), onClick = onClick)
            }
        }
        Text(stringResource(R.string.ad_label), color = XColors.TextDim, fontSize = 10.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 12.dp))
    }
}

/** Action d'une bannière : rien, lien, univers, recherche, chaîne TV ou abonnement. */
private fun promoAction(context: android.content.Context, p: com.missax.core.account.Promos.Promo, onSubscribe: () -> Unit) {
    com.missax.core.account.Promos.clicked(p)
    val v = p.actionValue.trim()
    when (p.action) {
        "url" -> if (v.startsWith("https://") || v.startsWith("http://")) runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(v))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        "universe" -> XUniverse.byId(v)?.let { Nav.go(it) }
        "search" -> if (v.isNotBlank()) Nav.search(v)
        "channel" -> {
            // Box : la liste des chaînes n'est peut-être pas encore lue.
            com.missax.core.live.LiveTv.start(context)
            com.missax.XApp.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                val list = kotlinx.coroutines.withTimeoutOrNull(30_000) {
                    com.missax.core.live.LiveTv.state.first { it.channels.isNotEmpty() }
                }?.channels ?: return@launch
                list.firstOrNull { it.name.equals(v, true) || it.url == v || it.number.toString() == v }?.let { playChannel(it, list) }
            }
        }
        "subscribe" -> onSubscribe()
    }
}

@Composable
fun UniverseCard(u: XUniverse, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    Column(
        // Sans fond ni cadre au repos (consigne « pastilles ») : contour seulement au focus.
        modifier.heightIn(min = 96.dp).onFocusChanged { focused = it.hasFocus }.focusCard(shape, onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        UniverseIcon(u, focused, 48, Modifier.padding(bottom = 4.dp))
        Text(stringResource(u.shortTitle), color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(stringResource(u.subtitle), color = XColors.TextDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Barre de filtres (consigne « pastilles », section 2) : 3 contrôles au plus — le filtre
 * appliqué (seule pastille, supprimable), « Filtres » (catégories dans un panneau), puis les
 * listes discrètes Source et Tri.
 */
@Composable
private fun FilterBar(
    content: UniverseContent, f: UFilter, updatedAt: Long, refreshing: Boolean,
    onFilters: () -> Unit, onSources: () -> Unit, onSort: () -> Unit,
) {
    val total = content.sources.size
    val kept = content.sources.keys.count { it !in f.excluded }
    val chipRow = content.rows.firstOrNull { it.id == f.chip }
    // Grille de 3 contrôles de même largeur (demande du propriétaire) : plus rien de caché à droite.
    val cells = buildList<@Composable (Modifier) -> Unit> {
        if (content.rows.size >= 2) add { m ->
            GridSelect(stringResource(R.string.categories),
                chipRow?.let { stringResource(it.chipRes) } ?: stringResource(R.string.chip_all), m, active = chipRow != null, onClick = onFilters)
        }
        add { m ->
            GridSelect(stringResource(R.string.filter_source),
                if (f.excluded.isEmpty()) stringResource(R.string.filter_all_n, total) else "$kept / $total", m,
                active = f.excluded.isNotEmpty(), onClick = onSources)
        }
        add { m -> GridSelect(stringResource(R.string.filter_sort), stringResource(sortLabel(f.sort)), m, active = f.sort != Sort.RECOMMENDED, onClick = onSort) }
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp)) {
        ControlGrid(cells)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (f.active) ActionLink(stringResource(R.string.action_reset_filters), icon = "✕", dim = true) { f.reset() }
            Spacer(Modifier.weight(1f))
            UpdatedLabel(updatedAt, refreshing, Modifier.padding(end = 4.dp))
        }
    }
}

private fun sortLabel(s: Sort) = when (s) {
    Sort.RECOMMENDED -> R.string.sort_recommended
    Sort.AZ -> R.string.sort_az
    Sort.RATING -> R.string.sort_rating
}

@Composable
private fun SortDialog(f: UFilter, onClose: () -> Unit) {
    TvDialog(onDismissRequest = onClose) {
        Column(Modifier.widthIn(max = 420.dp).background(XColors.Surface, RoundedCornerShape(20.dp)).padding(20.dp)) {
            Text(stringResource(R.string.filter_sort), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 8.dp))
            Sort.entries.forEach { s -> ChoiceRow(stringResource(sortLabel(s)), f.sort == s) { f.sort = s; onClose() } }
        }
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
                .background(XColors.Surface, RoundedCornerShape(20.dp)).padding(20.dp),
        ) {
            Text(stringResource(R.string.sources_title, title), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.sources_search)) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionLink(stringResource(R.string.select_all)) { excluded = emptySet() }
                ActionLink(stringResource(R.string.select_none), dim = true) { excluded = content.sources.keys }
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
            Text(stringResource(R.string.filters), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.categories), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            LazyColumn(Modifier.padding(top = 8.dp)) {
                item(key = "all") { ChoiceRow(stringResource(R.string.chip_all), f.chip == null) { f.chip = null; onClose() } }
                items(rows, key = { it.id }) { row ->
                    ChoiceRow(stringResource(row.titleRes), f.chip == row.id, trailing = row.tiles.size.toString()) {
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
            color = XColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp, bottom = 6.dp),
        )
        val horizontal = entries.all { it.xItem?.isYouTube == true }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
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
