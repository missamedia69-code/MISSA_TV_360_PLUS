package com.missax.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.allowHardware
import coil3.toBitmap
import com.missax.core.Prefs
import com.missax.core.live.Channel
import com.missax.core.universe.URow
import com.missax.core.universe.XUniverse

/** Univers affiché : les cartes en prennent la forme (pochettes carrées, coins ronds des Enfants). */
val LocalUniverse = compositionLocalOf<XUniverse?> { null }

/** Lueur propre à chaque univers (deux couleurs) ; aucune pour ceux où les affiches suffisent. */
private fun glowOf(u: XUniverse): Pair<Color, Color>? = when (u) {
    XUniverse.DOCS -> Color(0xFF0EA5E9) to Color(0xFF0F766E)
    XUniverse.SHORTS -> Color(0xFFF59E0B) to Color(0xFFB91C1C)
    XUniverse.KIDS -> Color(0xFFEC4899) to Color(0xFF06B6D4)
    XUniverse.LIVE -> Color(0xFFDC2626) to Color(0xFF1D4ED8)
    XUniverse.SPORTS -> Color(0xFF16A34A) to Color(0xFF0369A1)
    XUniverse.MUSIC -> Color(0xFF9333EA) to Color(0xFFDB2777)
    XUniverse.PODCASTS -> Color(0xFFEA580C) to Color(0xFF7C3AED)
    XUniverse.RADIO -> Color(0xFF0D9488) to Color(0xFF4F46E5)
    XUniverse.GAMES -> Color(0xFF7C3AED) to Color(0xFF2563EB)
    else -> null
}

/** Deux halos de couleur en haut de l'écran : simple dégradé, sans calque ni flou (box faibles). */
@Composable
fun UniverseGlow(u: XUniverse, strength: Float = 1f) {
    val (a, b) = glowOf(u) ?: return
    Box(Modifier.fillMaxSize().drawBehind {
        val r = maxOf(size.width, size.height * 0.6f) * 0.75f
        drawRect(Brush.radialGradient(listOf(a.copy(alpha = 0.34f * strength), Color.Transparent), Offset(size.width * 0.08f, 0f), r))
        drawRect(Brush.radialGradient(listOf(b.copy(alpha = 0.30f * strength), Color.Transparent), Offset(size.width, 0f), r * 0.85f))
    })
}

/** Couleurs vives des bulles de catégories (Enfants). */
private val BUBBLES = listOf(0xFFEC4899, 0xFF06B6D4, 0xFFF59E0B, 0xFF22C55E, 0xFF8B5CF6, 0xFFEF4444).map { Color(it) }

/** Enfants : les catégories en grosses bulles de couleur ; toucher la bulle choisie revient à tout. */
@Composable
fun CategoryBubbles(rows: List<URow>, selected: String?, pad: Dp, onPick: (String?) -> Unit) {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(rows, key = { _, r -> "b_" + r.id }) { i, r ->
            val c = BUBBLES[i % BUBBLES.size]
            val on = selected == r.id
            Text(
                stringResource(r.titleRes), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.focusCard(CircleShape) { onPick(if (on) null else r.id) }
                    .background(Brush.horizontalGradient(listOf(c, c.copy(alpha = if (on) 1f else 0.55f))))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

/** Petites barres qui bougent : ça joue. Immobiles sur les box faibles. */
@Composable
fun Equalizer(color: Color = XColors.Accent, size: Dp = 18.dp) {
    val still = Prefs.lightDevice
    val t = if (still) null else rememberInfiniteTransition(label = "son")
    Row(Modifier.height(size), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        listOf(420 to 0.9f, 560 to 0.55f, 480 to 1f, 640 to 0.7f).forEach { (ms, peak) ->
            val h = t?.animateFloat(0.25f, peak, infiniteRepeatable(tween(ms), RepeatMode.Reverse), label = "barre")
            Box(Modifier.width(3.dp).fillMaxHeight().graphicsLayer {
                scaleY = h?.value ?: peak
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
            }.background(color, RoundedCornerShape(1.dp)))
        }
    }
}

/** Logos de chaînes : sombres = posés sur une plaque claire (sinon invisibles), gardé en mémoire. */
private val darkLogos = mutableStateMapOf<String, Boolean>()

private fun isDark(image: coil3.Image): Boolean = runCatching {
    val b = image.toBitmap()
    var sum = 0.0; var n = 0
    for (y in 0 until 12) for (x in 0 until 12) {
        val p = b.getPixel(x * (b.width - 1) / 11, y * (b.height - 1) / 11)
        if (android.graphics.Color.alpha(p) < 128) continue
        sum += 0.299 * android.graphics.Color.red(p) + 0.587 * android.graphics.Color.green(p) + 0.114 * android.graphics.Color.blue(p); n++
    }
    // Logo plein (image carrée opaque) : il porte déjà son fond.
    n in 1..125 && sum / n < 85
}.getOrDefault(false)

/** Logo d'une chaîne sur sa plaque arrondie ; sans logo, ses initiales. */
@Composable
fun ChannelLogo(ch: Channel, modifier: Modifier, padding: Dp = 5.dp) {
    var failed by remember(ch.logo) { mutableStateOf(false) }
    val logo = ch.logo
    val plate = if (logo != null && darkLogos[logo] == true) Color(0xFFE5E7EB) else Color(0x14FFFFFF)
    Box(modifier.background(plate, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        if (logo != null && !failed) {
            val context = coil3.compose.LocalPlatformContext.current
            val request = remember(logo) {
                coil3.request.ImageRequest.Builder(context).data(logo).allowHardware(false).build()
            }
            AsyncImage(
                request, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(padding),
                onError = { failed = true },
                onSuccess = { s -> if (logo !in darkLogos) darkLogos[logo] = isDark(s.result.image) },
            )
        } else Text(ch.name.take(3).uppercase(), color = XColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}


/**
 * Les dix titres les mieux notés. Une note presque parfaite vient de trois votes : écartée ; et
 * les titres connus (proposés par au moins trois sources) passent d'abord.
 */
fun topRatedOf(tiles: List<com.missax.core.universe.Tile>): List<com.missax.core.universe.Tile> {
    val rated = tiles.filter { it.item.poster != null }.mapNotNull { t ->
        val scores = t.sources.map { it.score }.filter { it in 5.0..9.5 }
        val known = t.sources.distinctBy { it.apiName }.size
        if (scores.isEmpty() || known < 2) null else Triple(t, scores.average(), known)
    }.map { (t, score, known) ->
        // Note pondérée : peu de sources = ramenée vers la moyenne (7), comme le font les sites de notes.
        Triple(t, (score * known + 7.0 * 3) / (known + 3), known)
    }.sortedByDescending { it.second }.distinctBy { it.first.item.name.lowercase() }
    val popular = rated.filter { it.third >= 3 }
    return (if (popular.size >= 10) popular else rated).take(10).map { it.first }
}

/** Rangée « Top 10 » : grand chiffre jaune au contour, l'affiche posée dessus. */
@Composable
fun TopTen(title: String, tiles: List<com.missax.core.universe.Tile>, onTile: (com.missax.core.universe.Tile) -> Unit) {
    androidx.compose.foundation.layout.Column(Modifier.padding(top = 2.dp, bottom = 6.dp)) {
        Text(title, color = XColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = screenPadding(), vertical = 6.dp))
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = screenPadding(), vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(tiles.distinctBy { it.key }, key = { _, t -> t.key }) { i, t ->
                Row(verticalAlignment = Alignment.Top) {
                    val accent = XColors.Accent
                    val stroke = with(androidx.compose.ui.platform.LocalDensity.current) { 2.5.dp.toPx() }
                    Box(Modifier.height(POSTER * 1.5f), contentAlignment = Alignment.BottomEnd) {
                        Text(
                            "${i + 1}", fontSize = 116.sp, lineHeight = 116.sp, fontWeight = FontWeight.Black, letterSpacing = (-10).sp, maxLines = 1, softWrap = false,
                            style = androidx.compose.ui.text.TextStyle(color = accent, drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(stroke,
                                join = androidx.compose.ui.graphics.StrokeJoin.Round)),
                        )
                    }
                    Box(Modifier.graphicsLayer { translationX = -8.dp.toPx() }) { PosterCard(t.item, false, tile = t) { onTile(t) } }
                }
            }
        }
    }
}

/** Résumé d'une source, débarrassé de ses balises (« <br> », « &amp; »…). */
fun plainText(s: String): String =
    if ('<' !in s && '&' !in s) s
    else androidx.core.text.HtmlCompat.fromHtml(s, androidx.core.text.HtmlCompat.FROM_HTML_MODE_COMPACT).toString().replace(Regex("\n{2,}"), "\n").trim()

/**
 * Logo d'une radio : le logo déclaré, puis les logos de secours (icône du site), et si aucune image
 * ne s'affiche, une vignette aux couleurs de la station avec ses initiales (demande du propriétaire :
 * plusieurs radios n'avaient pas de logo).
 */
@Composable
fun StationLogo(item: com.missax.core.catalog.XItem, modifier: Modifier = Modifier, corner: Dp = 13.dp, initialsSize: androidx.compose.ui.unit.TextUnit = 22.sp) {
    val urls = remember(item.url, item.poster) { com.missax.core.audio.Radio.logos(item) }
    var i by remember(item.url, item.poster) { mutableIntStateOf(0) }
    val shape = RoundedCornerShape(corner)
    Box(modifier.clip(shape), contentAlignment = Alignment.Center) {
        if (i >= urls.size) {
            // Vignette de secours : deux teintes tirées du nom, initiales et petite onde radio.
            val h = (item.name.lowercase().hashCode() and 0x7fffffff) % 360
            val a = Color.hsv(h.toFloat(), 0.62f, 0.62f)
            val b = Color.hsv(((h + 40) % 360).toFloat(), 0.70f, 0.32f)
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
                Text(initialsOf(item.name), color = Color.White, fontSize = initialsSize, fontWeight = FontWeight.Black, maxLines = 1)
                Text("((·))", color = Color(0xB3FFFFFF), fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
            }
        } else {
            // Fond clair discret une fois le logo arrivé (les logos sombres restent lisibles) ;
            // pendant le chargement, les initiales sur fond sombre plutôt qu'une case blanche vide.
            var loaded by remember(urls[i]) { mutableStateOf(false) }
            Box(Modifier.fillMaxSize().background(if (loaded) Color(0xFFF1F5F9) else XColors.SurfaceHigh), contentAlignment = Alignment.Center) {
                if (!loaded) Text(initialsOf(item.name), color = XColors.TextDim, fontSize = initialsSize, fontWeight = FontWeight.Black, maxLines = 1)
            }
            AsyncImage(
                model = urls[i], contentDescription = item.name,
                modifier = Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit,
                onError = { i++ }, onSuccess = { loaded = true },
            )
        }
    }
}

/** Initiales d'un nom de radio : « Radio Nova » -> « RN », « NRJ » -> « NRJ ». */
private fun initialsOf(name: String): String {
    val words = name.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return "♪"
    if (words.size == 1) return words[0].take(3).uppercase()
    return words.take(3).joinToString("") { it.take(1) }.uppercase()
}
