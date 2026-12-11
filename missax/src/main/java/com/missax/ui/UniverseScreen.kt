package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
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
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
        // Accueil : pas de logo de chaîne en grand, les chaînes gardent leur rangée.
        val rowsForHero = if (u == XUniverse.HOME) content.rows.filter { it.id != com.missax.core.universe.MissaCategory.HOME_LIVE.id } else content.rows
        featuredOf(rowsForHero) { youtubeFed || !it.item.isYouTube }.ifEmpty { featuredOf(content.rows) { true } }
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
    val ps by com.missax.core.player.XPlayer.state.collectAsState()
    val staged = Stage.universe == u || Stage.listensIn(u, ps.audio?.kind)
    // Téléphone : la grande affiche défile comme à l'Accueil ; le lecteur, lui, reste fixe en haut.
    val fixed = !tv && u in STAGED && Stage.roomy(context) &&
        (staged || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600)
    androidx.compose.runtime.DisposableEffect(u) {
        onDispose { if (Stage.universe == u && Nav.current !is Screen.Player) Stage.close() }
    }

    // TV : la bannière reste en place et présente la vignette qui a le focus ; les rangées défilent dessous.
    val immersive = tv && !staged
    var preview by remember(u) { mutableStateOf<Tile?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val boxWidth = maxWidth
        val banner: @Composable () -> Unit = {
            StageBanner(u, wide) {
                when {
                    featured.isEmpty() -> Box(Modifier.fillMaxWidth().height(if (tv) tvHeroHeight() else heroHeight(wide)))
                    // Téléphone : grande affiche et pile ; bannière basse là où elle reste fixe en haut.
                    !wide && !fixed -> PileHero(featured, ads, u)
                    else -> Carousel(featured, ads, u, wide, tv, preview) { preview = null }
                }
            }
        }
        Column(Modifier.fillMaxSize()) {
        if (fixed || immersive) banner()
        androidx.compose.runtime.CompositionLocalProvider(LocalTileFocus provides if (immersive) { t -> preview = t } else null) {
        val list = androidx.compose.foundation.lazy.rememberLazyListState()
        // TV : la rangée choisie vient se caler juste sous la bannière, son titre visible (jamais un
        // bout de la précédente). Dans la rangée, le défilement horizontal garde la règle normale.
        val normalSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        val titleSpace = with(androidx.compose.ui.platform.LocalDensity.current) { 46.dp.toPx() }
        val rowSpec = remember(titleSpace) {
            object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                    if (size > titleSpace * 1.5f) offset - titleSpace else offset - titleSpace * 0.15f
            }
        }
        val rowScope: @Composable (@Composable () -> Unit) -> Unit = { inner ->
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides normalSpec, inner)
        }
        // Contenus arrivés après l'ouverture : on reste en haut tant que rien n'a été choisi.
        LaunchedEffect(content.rows.size, resume.isEmpty()) {
            if (immersive && preview == null) list.scrollToItem(0)
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides if (immersive) rowSpec else normalSpec,
        ) {
        val topRated = remember(content, u) { if (u == XUniverse.FILMS || u == XUniverse.SERIES) topRatedOf(content.tiles) else emptyList() }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, contentPadding = PaddingValues(bottom = if (immersive) 120.dp else 32.dp)) {
            // Place du carrousel toujours réservée : sinon la liste garde sa position sous lui.
            if (!fixed && !immersive && (featured.isNotEmpty() || content.rows.isEmpty() || staged)) item(key = "carousel") { banner() }
            // Filtres : une ligne fine juste sous la bannière.
            if (content.rows.isNotEmpty()) item(key = "filters") {
                FilterBar(content, f, catalog.updatedAt, catalog.refreshing,
                    onFilters = { chipsOpen = true }, onSources = { sourcesOpen = true }, onSort = { sortOpen = true })
            }
            if (u == XUniverse.KIDS && content.rows.size > 1) item(key = "bubbles") {
                rowScope { CategoryBubbles(content.rows, f.chip, if (wide) 24.dp else 16.dp) { f.chip = it } }
            }
            // Une catégorie choisie : sa grille vient directement sous les filtres.
            if (resume.isNotEmpty() && f.chip == null) item(key = "resume") {
                rowScope {
                    ResumeRow(resume, audio = u == XUniverse.MUSIC || u == XUniverse.PODCASTS || u == XUniverse.RADIO,
                        onOptions = { options = it })
                }
            }
            // Accueil : les cartes « Explorer les univers » faisaient doublon avec la roue de
            // l'en-tête (demande du propriétaire) ; « Ma liste » prend leur place.
            if (u == XUniverse.HOME && favorites.isNotEmpty() && f.chip == null) item(key = "favorites") {
                rowScope { ItemRow(stringResource(R.string.favorites), favorites) { Play.open(context, it, favorites) } }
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
                val line: @Composable (com.missax.core.universe.URow) -> Unit = { row ->
                    rowScope { RowSection(row, onSeeAll = { Nav.open(Screen.Grid(u, row.id)) }) { Play.open(context, it, row.tiles) } }
                }
                items(shown.take(1), key = { "row_" + it.id }) { line(it) }
                // « Top 10 » : les vraies notes données par les sources, pas un classement inventé.
                if (topRated.size == 10 && !f.active) item(key = "top10") {
                    rowScope { TopTen(stringResource(R.string.top10_rated), topRated) { Play.open(context, it, topRated) } }
                }
                items(shown.drop(1), key = { "row_" + it.id }) { line(it) }
            if (rows.size > FIRST_ROWS && !f.expanded) item(key = "more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        ActionLink(stringResource(R.string.more_categories, rows.size - FIRST_ROWS) + "  ›") { f.expanded = true }
                    }
                }
            }
            // Téléphone : la ligne des filtres n'a pas la place, la date de mise à jour est en bas.
            if (!wide) item(key = "updated") {
                UpdatedLabel(catalog.updatedAt, catalog.refreshing, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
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
            // Grille : les cases gardent leur taille (pas d'élargissement au focus).
            androidx.compose.runtime.CompositionLocalProvider(LocalTileFocus provides null) {
                lines[i].forEach { tile -> TileCard(tile, horizontal) { onTile(tile) } }
            }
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

/** Hauteur de la bannière : basse, pour qu'une rangée entière reste visible dessous sur TV. */
fun heroHeight(wide: Boolean) = if (wide) 164.dp else 196.dp

/** TV : bannière plus haute sur les grands écrans, sinon juste de quoi garder une rangée entière dessous. */
@Composable
fun tvHeroHeight() = if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 640) 236.dp else 178.dp

/**
 * Fond de la bannière : la même image réduite à quelques points puis étirée. Elle donne les
 * couleurs de l'affiche, sans calcul de flou (trop lourd pour une box), sous un voile sombre.
 */
@Composable
fun HeroBackdrop(url: String?, headers: Map<String, String>?, veil: Boolean = true) {
    val context = coil3.compose.LocalPlatformContext.current
    if (url != null) {
        val tiny = remember(url) {
            coil3.request.ImageRequest.Builder(context).data(url)
                .size(6, 4).precision(coil3.size.Precision.EXACT).scale(coil3.size.Scale.FILL)
                // Clé à part : sinon elle remplacerait la vraie affiche dans le cache.
                .memoryCacheKey("fond:$url")
                .apply {
                    if (!headers.isNullOrEmpty()) httpHeaders(
                        NetworkHeaders.Builder().apply { headers.forEach { (k, v) -> set(k, v) } }.build())
                }.build()
        }
        AsyncImage(tiny, null, contentScale = ContentScale.FillBounds, alpha = 0.55f, modifier = Modifier.fillMaxSize())
    }
    if (veil) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
        0f to XColors.Background, 0.35f to XColors.Background.copy(alpha = 0.85f), 1f to XColors.Background.copy(alpha = 0.25f))))
}

/** Image entière, dans ses proportions (affiche, pochette ou vignette), jamais étirée ni coupée. */
@Composable
private fun HeroPoster(tile: Tile, height: Dp, maxWidth: Dp, modifier: Modifier = Modifier, onBroken: (String) -> Unit) {
    var ratio by remember(tile.key) { androidx.compose.runtime.mutableFloatStateOf(2f / 3f) }
    val w = minOf(height * ratio, maxWidth)
    AsyncImage(
        model = posterRequest(tile.item.poster.orEmpty(), tile.item.posterHeaders), contentDescription = null,
        contentScale = ContentScale.Crop,
        onError = { onBroken(tile.item.poster.orEmpty()) },
        onSuccess = {
            val s = it.painter.intrinsicSize
            if (s.width > 0f && s.height > 0f) ratio = (s.width / s.height).coerceIn(0.6f, 1.8f)
        },
        modifier = modifier.size(w, w / ratio).clip(RoundedCornerShape(8.dp)).background(XColors.Surface),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Carousel(
    tiles: List<Tile>, ads: List<com.missax.core.account.Promos.Promo>, u: XUniverse, wide: Boolean,
    tv: Boolean = false, preview: Tile? = null, onLeavePreview: () -> Unit = {},
) {
    val context = LocalContext.current
    // Contenus et bannières : chaque bannière à sa place (1 à 8), sinon à la fin.
    // Titre dont l'affiche ne se charge pas : retiré de la bannière (pas de case vide).
    val broken = Ambient.broken
    val slides = remember(tiles, ads, broken) {
        val l: MutableList<Any> = tiles.filter { it.item.poster !in broken }.ifEmpty { tiles }.toMutableList()
        ads.sortedBy { it.position }.forEach { l.add((it.position - 1).coerceAtMost(l.size), it) }
        l.toList()
    }
    var index by remember(tiles, ads) { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    var refocus by remember { mutableStateOf(false) }
    var subscribe by remember { mutableStateOf(false) }
    val primary = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(slides, focused, preview, Prefs.dataSaver) {
        if (Prefs.dataSaver || focused || preview != null || slides.size < 2) return@LaunchedEffect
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
    val ad = if (preview != null) null else slide as? com.missax.core.account.Promos.Promo
    val tile = preview ?: slide as? Tile ?: tiles.first()
    if (tv) {
        // Court délai : en parcourant vite une rangée, on ne charge pas chaque image au passage.
        LaunchedEffect(tile, ad) { if (preview != null) delay(300); Ambient.item = if (ad == null) tile.item else null }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Ambient.item = null } }
    }
    var details by remember(tile) { mutableStateOf(Details.cached(tile.item)) }
    LaunchedEffect(tile) {
        // Box : pas de fiche complète ici. Le carrousel rechargeait une extension entière à chaque
        // image (toutes les 8 s) : la mémoire montait sans rien faire. Le titre et l'affiche suffisent.
        if (details == null && !Prefs.dataSaver && !Prefs.lightDevice && !tile.item.isYouTube) details = Details.load(tile.item, 12_000)
    }
    val d = details
    val live = tile.item.live || u == XUniverse.LIVE || u == XUniverse.SPORTS
    val audio = u == XUniverse.MUSIC || u == XUniverse.PODCASTS || u == XUniverse.RADIO

    fun step(delta: Int) { refocus = focused; onLeavePreview(); index = (index + delta + slides.size) % slides.size }
    if (subscribe) SubscriptionDialog(startOnPlans = true) { subscribe = false }

    Box(
        Modifier.fillMaxWidth().height(if (tv) tvHeroHeight() else heroHeight(wide))
            .onFocusChanged { focused = it.hasFocus },
    ) {
        if (ad != null) AdSlide(ad, wide, primary, ::step) { promoAction(context, ad) { subscribe = true } }
        else {
        if (!tv) HeroBackdrop(tile.item.poster, tile.item.posterHeaders)
        Row(
            Modifier.fillMaxSize().padding(start = if (wide) 24.dp else 16.dp, end = if (wide) 24.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(if (tv) Modifier.fillMaxWidth(0.5f) else Modifier.weight(1f).padding(end = 12.dp)) {
                Text(if (preview != null) tile.item.apiName.uppercase() else stringResource(R.string.featured).uppercase(), color = if (tv) XColors.Accent else XColors.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp, maxLines = 1)
                val name = d?.name ?: tile.item.name
                val long = name.length > 24
                Text(
                    name, color = XColors.Text, fontSize = if (tv) (if (long) 21.sp else 30.sp) else if (wide) 26.sp else 21.sp,
                    lineHeight = if (tv) (if (long) 24.sp else 35.sp) else if (wide) 29.sp else 25.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    (d?.year ?: tile.item.year)?.toString(),
                    d?.tags?.take(3)?.joinToString(" · ")?.ifBlank { null },
                    tile.item.subtitle,
                    tile.item.apiName.takeIf { tile.sources.size <= 1 },
                ).joinToString("   ")
                if (tv) {
                    Row(Modifier.padding(top = 7.dp, bottom = 10.dp).height(25.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (tile.item.score > 0) InfoChip("★ " + String.format(java.util.Locale.getDefault(), "%.1f", tile.item.score), accent = true)
                        infoOf(tile, d?.year, d?.tags).forEach { InfoChip(it) }
                    }
                    if (tvHeroHeight() >= 200.dp) d?.plot?.let(::plainText)?.let {
                        Text(it, color = Color(0xFFCBD5E1), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = 10.dp))
                    }
                } else Text(meta, color = XColors.TextDim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
                // Une seule action pleine (Regarder) ; « Plus d'infos » est un lien texte, qui passe
                // dessous sur un téléphone étroit.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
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
            val h = heroHeight(wide) - if (wide) 20.dp else 24.dp
            val onBroken: (String) -> Unit = { Ambient.broken = Ambient.broken + it }
            if (!tv) HeroPoster(tile, h, if (wide) 240.dp else 124.dp, onBroken = onBroken)
            // Grand écran : les deux titres suivants, en retrait (à la place des points).
            if (wide && !tv) {
                val next = (1 until slides.size).mapNotNull { slides[(index + it) % slides.size] as? Tile }.take(2)
                next.forEachIndexed { i, t ->
                    HeroPoster(t, h - 14.dp * (i + 1), 120.dp, Modifier.padding(start = 14.dp).alpha(if (i == 0) 0.6f else 0.38f), onBroken)
                }
            }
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
        // Bannière basse : l'image est montrée entière (son texte n'est jamais coupé), sur un fond
        // à ses couleurs. Téléphone avec texte de l'appli par-dessus : l'image remplit la bannière.
        val image = if (!wide && p.imageMobile != null) p.imageMobile else p.image
        HeroBackdrop(image, null)
        AsyncImage(
            model = image, contentDescription = p.title.ifBlank { null },
            contentScale = if (wide || p.textInImage) ContentScale.Fit else ContentScale.Crop,
            alignment = if (p.textInImage) Alignment.Center else Alignment.CenterEnd, modifier = Modifier.fillMaxSize(),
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
internal fun promoAction(context: android.content.Context, p: com.missax.core.account.Promos.Promo, onSubscribe: () -> Unit) {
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
 * Filtres sur une ligne fine, sans cadres : catégories, source, tri. Téléphone : le nom seul
 * au repos, la valeur choisie (en couleur d'accent) quand un filtre est appliqué.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterBar(
    content: UniverseContent, f: UFilter, updatedAt: Long, refreshing: Boolean,
    onFilters: () -> Unit, onSources: () -> Unit, onSort: () -> Unit,
) {
    val compact = isCompact()
    val total = content.sources.size
    val kept = content.sources.keys.count { it !in f.excluded }
    val chipRow = content.rows.firstOrNull { it.id == f.chip }
    Row(
        Modifier.fillMaxWidth().padding(start = if (compact) 6.dp else 14.dp, end = if (compact) 6.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 8.dp)) {
            if (content.rows.size >= 2) SelectLink(stringResource(R.string.categories),
                chipRow?.let { stringResource(it.chipRes) } ?: stringResource(R.string.chip_all), active = chipRow != null, short = compact, onClick = onFilters)
            SelectLink(stringResource(R.string.filter_source),
                if (f.excluded.isEmpty()) stringResource(R.string.filter_all_n, total) else "$kept / $total",
                active = f.excluded.isNotEmpty(), short = compact, onClick = onSources)
            SelectLink(stringResource(R.string.filter_sort), stringResource(sortLabel(f.sort)), active = f.sort != Sort.RECOMMENDED, short = compact, onClick = onSort)
            if (f.active) ActionLink(stringResource(R.string.action_reset_filters), icon = "✕", dim = true) { f.reset() }
        }
        if (!compact) UpdatedLabel(updatedAt, refreshing)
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
    val compact = isCompact()
    Column(Modifier.padding(bottom = 4.dp)) {
        Text(
            stringResource(if (audio) R.string.universe_resume_listening_title else R.string.universe_resume_watching_title),
            color = XColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = screenPadding(), top = if (compact) 0.dp else 7.dp, bottom = if (compact) 0.dp else 5.dp),
        )
        val horizontal = entries.all { it.xItem?.isYouTube == true }
        LazyRow(
            contentPadding = PaddingValues(horizontal = screenPadding(), vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(entries, key = { it.showKey }) { e ->
                val item = e.xItem ?: return@items
                val label = listOfNotNull(
                    listOfNotNull(e.season?.let { "S$it" }, e.episode?.let { "E$it" }).joinToString("").ifBlank { null },
                    // Durée de plus de 6 h : source mal décrite, on ne l’affiche pas.
                    if (e.durationMs in 1..6 * 3_600_000L) formatTime(e.durationMs - e.positionMs) else null,
                ).joinToString(" · ")
                if (compact && !audio) ResumeCard(e, item, label, onLongClick = { onOptions(e) }) { Play.resume(context, e) }
                else PosterCard(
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
