package com.missax.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.account.Promos
import com.missax.core.catalog.Details
import com.missax.core.catalog.XItem
import com.missax.core.db.HistoryEntry
import com.missax.core.db.Library
import com.missax.core.universe.Tile
import com.missax.core.universe.XUniverse
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Titre qui donne ses couleurs (téléphone) ou son image (TV) au fond de l'écran. */
object Ambient {
    var item by mutableStateOf<XItem?>(null)

    /** Image de la fiche ouverte (adresse, en-têtes, déjà large), sur grand écran. */
    var page by mutableStateOf<Triple<String, Map<String, String>?, Boolean>?>(null)

    /** Affiches qui ne se chargent pas : ces titres ne sont pas mis en avant. */
    var broken by mutableStateOf(emptySet<String>())
}

/** TV : la vignette qui prend le focus se présente dans la bannière (null ailleurs). */
val LocalTileFocus = compositionLocalOf<((Tile) -> Unit)?> { null }

/** Version plus nette d'une affiche TMDB, pour le grand format. */
private val TMDB_SIZE = Regex("""(image\.tmdb\.org/t/p/)w(?:92|154|185|300|342|500)/""")
fun largePoster(url: String) = if (Prefs.dataSaver) url else url.replace(TMDB_SIZE, "$1w780/")

/**
 * Fond de l'écran, derrière l'en-tête et la page. Téléphone : les couleurs de l'affiche, floutées.
 * TV : l'affiche elle-même à droite, fondue dans le noir pour que le texte reste lisible.
 */
@Composable
fun AmbientBackground(tv: Boolean) {
    if (Nav.current is Screen.Detail) {
        Ambient.page?.let { (url, headers, landscape) -> AmbientImage(url, headers, tv = true, landscape = landscape) }
        return
    }
    val item = Ambient.item
    val u = if (Nav.page == Page.UNIVERSE) Nav.universe else null
    // Téléphone : la lueur de l'univers remplit le fond ; une affiche mise en avant la remplace.
    if (u != null && (tv || item == null)) UniverseGlow(u)
    if (Prefs.lightDevice) { if (item != null) AmbientImage(item, tv) }
    else Crossfade(item, animationSpec = tween(500), label = "fond") { if (it != null) AmbientImage(it, tv) }
}

@Composable
private fun AmbientImage(item: XItem, tv: Boolean) { item.poster?.let { AmbientImage(it, item.posterHeaders, tv) } }

/** [landscape] : image déjà large (fiche d'un titre), montrée sans recadrer vers le haut. */
@Composable
fun AmbientImage(url: String, headers: Map<String, String>?, tv: Boolean, landscape: Boolean = false) {
    val bg = XColors.Background
    if (tv) Box(Modifier.fillMaxSize()) {
        AsyncImage(
            posterRequest(largePoster(url), headers), null, contentScale = ContentScale.Crop,
            alignment = BiasAlignment(0f, if (landscape) 0f else -0.75f), onError = { Ambient.broken = Ambient.broken + url },
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.62f),
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0.38f to bg, 0.55f to bg.copy(alpha = 0.78f), 0.82f to bg.copy(alpha = 0.18f), 1f to bg.copy(alpha = 0.5f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to bg.copy(alpha = 0.85f), 0.2f to bg.copy(alpha = 0.1f), 0.38f to bg.copy(alpha = 0.1f), 0.72f to bg.copy(alpha = 0.92f), 1f to bg)))
        return
    }
    Box(Modifier.fillMaxWidth().height(620.dp)) {
        val smooth = android.os.Build.VERSION.SDK_INT >= 31 && !Prefs.lightDevice
        val context = coil3.compose.LocalPlatformContext.current
        val small = remember(url) {
            coil3.request.ImageRequest.Builder(context).data(url)
                .size(if (smooth) 60 else 6, if (smooth) 90 else 8)
                .precision(coil3.size.Precision.EXACT).scale(coil3.size.Scale.FILL).memoryCacheKey("ambiance:$url")
                .apply {
                    val h = headers
                    if (!h.isNullOrEmpty()) httpHeaders(NetworkHeaders.Builder().apply { h.forEach { (k, v) -> set(k, v) } }.build())
                }.build()
        }
        AsyncImage(small, null, contentScale = ContentScale.Crop, alpha = 0.7f,
            modifier = Modifier.fillMaxSize().then(if (smooth) Modifier.blur(50.dp) else Modifier))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to bg.copy(alpha = 0.5f), 0.35f to bg.copy(alpha = 0.2f), 0.75f to bg.copy(alpha = 0.75f), 1f to bg)))
    }
}

/** Petite étiquette d'information (année, genre, note) : jamais cliquable. */
@Composable
fun InfoChip(text: String, accent: Boolean = false) = Text(
    text, color = if (accent) XColors.Accent else XColors.Text, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1,
    modifier = Modifier.background(Color(0x1FFFFFFF), CircleShape).padding(horizontal = 11.dp, vertical = 4.dp),
)

/** Bouton rond discret (Ma liste, Plus d'infos). */
@Composable
fun RoundAction(icon: Int, description: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).focusCard(CircleShape, onClick = onClick).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x26FFFFFF), CircleShape),
        contentAlignment = Alignment.Center,
    ) { XIcon(icon, if (active) XColors.Accent else XColors.Text, size = 22, description = description) }
}

/** Action ronde avec son nom dessous (fiche d'un titre sur téléphone). */
@Composable
fun LabeledAction(icon: Int, label: String, active: Boolean = false, onClick: () -> Unit) =
    Column(Modifier.width(78.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RoundAction(icon, label, active, onClick)
        Text(label, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }

/** Étiquettes d'un titre : note, année, genres, sinon la source. */
fun infoOf(tile: Tile, year: Int?, tags: List<String>?): List<String> = listOfNotNull(
    (year ?: tile.item.year)?.toString(),
    tags?.firstOrNull { it.length <= 16 },
    tile.item.subtitle?.takeIf { it.length <= 22 },
).ifEmpty { listOfNotNull(tile.item.apiName.takeIf { tile.sources.size <= 1 }) }

/**
 * Bannière du téléphone : une grande affiche au centre, les suivantes en pile derrière ; on les
 * fait glisser du doigt. Le fond de l'écran prend les couleurs de l'affiche du centre.
 */
@Composable
fun PileHero(tiles: List<Tile>, ads: List<Promos.Promo>, u: XUniverse) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val broken = Ambient.broken
    val slides = remember(tiles, ads, broken) {
        val l: MutableList<Any> = tiles.filter { it.item.poster !in broken }.ifEmpty { tiles }.toMutableList()
        ads.sortedBy { it.position }.forEach { l.add((it.position - 1).coerceIn(0, l.size), it) }
        l.toList()
    }
    val n = slides.size
    // Grand nombre de pages : la pile tourne en rond, à gauche comme à droite.
    val pager = rememberPagerState(initialPage = remember { 500 - 500 % n }) { 1000 }
    LaunchedEffect(n, pager.settledPage) {
        if (Prefs.dataSaver || n < 2) return@LaunchedEffect
        delay(8_000)
        if (!pager.isScrollInProgress && pager.currentPage < 998) pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(600))
    }
    val slide = slides[pager.currentPage % n]
    val ad = slide as? Promos.Promo
    val tile = slide as? Tile
    LaunchedEffect(tile) { Ambient.item = tile?.item }
    DisposableEffect(Unit) { onDispose { Ambient.item = null } }
    var subscribe by remember { mutableStateOf(false) }
    if (subscribe) SubscriptionDialog(startOnPlans = true) { subscribe = false }

    val w = (LocalConfiguration.current.screenHeightDp * 0.245f).coerceIn(140f, 210f).dp
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            HorizontalPager(
                pager, Modifier.fillMaxWidth().height(w * 1.5f + 10.dp), pageSize = PageSize.Fixed(w),
                contentPadding = PaddingValues(horizontal = (maxWidth - w) / 2), beyondViewportPageCount = 1, userScrollEnabled = n > 1,
            ) { page ->
                val s = slides[page % n]
                Box(
                    Modifier.zIndex(if (page == pager.currentPage) 1f else 0f).size(w, w * 1.5f)
                        .graphicsLayer {
                            val off = (pager.currentPage - page) + pager.currentPageOffsetFraction
                            val a = abs(off).coerceAtMost(1f)
                            scaleX = 1f - 0.2f * a; scaleY = scaleX
                            rotationZ = -7f * off.coerceIn(-1f, 1f)
                            translationX = off * size.width * 0.42f
                        }
                        .drawWithContent {
                            drawContent()
                            val a = abs((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceAtMost(1f)
                            if (a > 0f) drawRoundRect(Color.Black.copy(alpha = 0.55f * a), cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()))
                        }
                        .focusCard(RoundedCornerShape(18.dp)) {
                            if (page != pager.currentPage) scope.launch { pager.animateScrollToPage(page) }
                            else when (s) {
                                is Tile -> Nav.openTile(s)
                                is Promos.Promo -> promoAction(context, s) { subscribe = true }
                            }
                        }
                        .background(XColors.Surface),
                ) {
                    when (s) {
                        is Tile -> {
                            // Vignette large (vidéo) : montrée entière sur ses propres couleurs.
                            var wideImage by remember(s.key) { mutableStateOf(false) }
                            val url = s.item.poster.orEmpty()
                            if (wideImage) HeroBackdrop(url, s.item.posterHeaders, veil = false)
                            AsyncImage(
                                posterRequest(largePoster(url), s.item.posterHeaders), s.item.name,
                                contentScale = if (wideImage) ContentScale.Fit else ContentScale.Crop,
                                onSuccess = { r -> val z = r.painter.intrinsicSize; wideImage = z.width > z.height * 0.95f },
                                onError = { Ambient.broken = Ambient.broken + url },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        is Promos.Promo -> {
                            LaunchedEffect(s.id, pager.settledPage) { if (page == pager.settledPage) { delay(1_000); Promos.viewed(s) } }
                            val image = s.imageMobile ?: s.image
                            HeroBackdrop(image, null, veil = false)
                            AsyncImage(image, s.title.ifBlank { null }, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                            Text(stringResource(R.string.ad_label), color = XColors.Text, fontSize = 10.sp,
                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0x99000000), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp))
                        }
                    }
                }
            }
        }
        // Hauteur fixe sous la pile : les rangées ne bougent pas quand l'affiche change.
        Column(Modifier.height(132.dp).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (ad != null) {
                HeroTitle(ad.title.ifBlank { stringResource(R.string.ad_label) })
                Text(ad.subtitle, color = XColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp, bottom = 12.dp))
                PillButton(ad.cta.ifBlank { stringResource(R.string.ad_cta_default) }) { promoAction(context, ad) { subscribe = true } }
            } else if (tile != null) {
                var details by remember(tile) { mutableStateOf(Details.cached(tile.item)) }
                LaunchedEffect(tile) {
                    if (details == null && !Prefs.dataSaver && !Prefs.lightDevice && !tile.item.isYouTube) {
                        delay(700) // pas de chargement pour une affiche seulement traversée du doigt
                        details = Details.load(tile.item, 12_000)
                    }
                }
                val favorites by Library.favoriteKeys.collectAsState()
                HeroTitle(details?.name ?: tile.item.name)
                Row(Modifier.padding(top = 7.dp, bottom = 12.dp).height(25.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (tile.item.score > 0) InfoChip("★ " + String.format(java.util.Locale.getDefault(), "%.1f", tile.item.score), accent = true)
                    infoOf(tile, details?.year, details?.tags).take(3).forEach { InfoChip(it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillButton("▶   " + stringResource(watchLabel(tile, u))) { Play.watch(context, tile) }
                    val fav = Library.keyOf(tile.item) in favorites
                    RoundAction(if (fav) R.drawable.ic_star else R.drawable.ic_star_outline, stringResource(R.string.favorite), fav) {
                        Library.toggleFavorite(tile.item, u.id)
                    }
                    RoundAction(R.drawable.ic_info, stringResource(R.string.more_info)) { Nav.openTile(tile) }
                }
            }
        }
    }
}

fun watchLabel(tile: Tile, u: XUniverse) = when {
    u == XUniverse.MUSIC || u == XUniverse.PODCASTS || u == XUniverse.RADIO -> R.string.listen
    tile.item.live || u == XUniverse.LIVE || u == XUniverse.SPORTS -> R.string.watch_live
    else -> R.string.watch
}

@Composable
private fun HeroTitle(text: String) = Text(
    text, color = XColors.Text, fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1,
    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
)

/** Action principale du téléphone : pleine, très arrondie. */
@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(modifier.height(48.dp).focusCard(shape, onClick = onClick).background(XColors.Accent).padding(horizontal = 30.dp), contentAlignment = Alignment.Center) {
        Text(text, color = XColors.OnAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** « Reprendre » sur téléphone : carte large avec le titre, ce qu'il reste et l'avancement. */
@Composable
fun ResumeCard(e: HistoryEntry, item: XItem, label: String, onLongClick: () -> Unit, onClick: () -> Unit) {
    Box(Modifier.size(220.dp, 124.dp).focusCard(RoundedCornerShape(14.dp), onLongClick = onLongClick, onClick = onClick).background(XColors.Surface)) {
        if (item.poster != null) AsyncImage(
            posterRequest(largePoster(item.poster), item.posterHeaders), item.name, contentScale = ContentScale.Crop,
            alignment = BiasAlignment(0f, -0.6f), modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xE6000000))))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(item.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (label.isNotBlank()) Text(label, color = Color(0xFFCBD5E1), fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(7.dp))
            ProgressLine(e.fraction, Modifier.clip(CircleShape))
        }
    }
}
