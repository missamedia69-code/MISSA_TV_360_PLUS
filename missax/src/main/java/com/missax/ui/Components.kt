package com.missax.ui

import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.catalog.XItem
import com.missax.core.universe.Tile
import com.missax.core.universe.URow

/**
 * Élément cliquable de la télécommande : anneau vert de 3 dp et léger grossissement (1,05)
 * quand il a le focus. Un seul style partout (cahier des charges, section 1).
 */
fun Modifier.focusCard(
    shape: RoundedCornerShape = RoundedCornerShape(10.dp),
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        if (focused) 1.05f else 1f,
        tween(if (Prefs.lightDevice) 0 else 150), label = "focus",
    )
    this
        .scale(scale)
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .border(3.dp, if (focused) XColors.Focus else Color.Transparent, shape)
        .then(
            if (onLongClick != null) Modifier.combinedClickable(onLongClick = onLongClick, onClick = onClick)
            else Modifier.clickable(onClick = onClick)
        )
}

/** Image avec les en-têtes HTTP demandés par la source. */
@Composable
fun posterRequest(url: String, headers: Map<String, String>?): Any {
    if (headers.isNullOrEmpty()) return url
    val context = LocalPlatformContext.current
    return remember(url, headers) {
        ImageRequest.Builder(context)
            .data(url)
            .httpHeaders(NetworkHeaders.Builder().apply { headers.forEach { (k, v) -> set(k, v) } }.build())
            .build()
    }
}

/** Petit badge (« 3 sources », « EN DIRECT »). */
@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier, textColor: Color = Color.White) {
    Text(
        text, color = textColor, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.background(color, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun PosterCard(
    item: XItem,
    horizontal: Boolean,
    sourceCount: Int = 1,
    width: androidx.compose.ui.unit.Dp? = null,
    progress: Float = 0f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val w = width ?: if (horizontal) 220.dp else 128.dp
    Column(Modifier.width(w)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (horizontal) 16f / 9f else 2f / 3f)
                .focusCard(onLongClick = onLongClick, onClick = onClick)
                .background(XColors.Surface),
        ) {
            if (item.poster != null) {
                AsyncImage(
                    model = posterRequest(item.poster, item.posterHeaders),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    item.name, color = XColors.TextDim, fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                )
            }
            Row(Modifier.align(Alignment.TopStart).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (item.live) Badge(stringResource(R.string.badge_live), XColors.Live)
                if (sourceCount > 1) Badge(stringResource(R.string.badge_sources, sourceCount), Color(0xCC000000))
            }
            if (progress > 0f) ProgressLine(progress, Modifier.align(Alignment.BottomStart))
            item.minutes?.takeIf { !item.live && progress == 0f }?.let {
                Badge(
                    if (it >= 60) "${it / 60} h ${"%02d".format(it % 60)}" else "$it min", Color(0xCC000000),
                    Modifier.align(Alignment.BottomEnd).padding(6.dp),
                )
            }
        }
        Text(
            item.name, color = XColors.Text, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp),
        )
        item.subtitle?.let {
            Text(it, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp))
        }
    }
}

@Composable
fun TileCard(tile: Tile, horizontal: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) =
    PosterCard(tile.item, horizontal, tile.sources.size, onLongClick = onLongClick, onClick = onClick)

/** Une rangée d'univers, avec « Voir tout » quand elle est longue. */
@Composable
fun RowSection(
    title: String,
    tiles: List<Tile>,
    horizontal: Boolean,
    onSeeAll: (() -> Unit)?,
    onTile: (Tile) -> Unit,
) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (onSeeAll != null) {
                Text(
                    stringResource(R.string.see_all), color = XColors.Accent, fontSize = 14.sp,
                    modifier = Modifier.focusCard(RoundedCornerShape(50), onClick = onSeeAll).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(tiles, key = { it.key }) { tile -> TileCard(tile, horizontal) { onTile(tile) } }
        }
    }
}

@Composable
fun RowSection(row: URow, onSeeAll: (() -> Unit)?, onTile: (Tile) -> Unit) =
    RowSection(stringResource(row.titleRes), row.tiles, row.horizontal, onSeeAll, onTile)

/** Rangée simple de XItem (recherche, titres similaires). */
@Composable
fun ItemRow(title: String, items: List<XItem>, onItem: (XItem) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(title, color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 24.dp, bottom = 8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(items, key = { it.apiName + it.url }) { item -> PosterCard(item, false) { onItem(item) } }
        }
    }
}

/** Pastille : jaune quand elle est choisie. */
@Composable
fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .focusCard(shape, onClick = onClick)
            .background(if (selected) XColors.Accent else XColors.SurfaceHigh, shape)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(
            text, color = if (selected) XColors.OnAccent else Color.White, fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** Bouton principal (jaune) ou secondaire. */
@Composable
fun XButton(text: String, primary: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .focusCard(shape, onClick = onClick)
            .background(if (primary) XColors.Accent else XColors.SurfaceHigh, shape)
            .padding(horizontal = 20.dp, vertical = 11.dp),
    ) {
        Text(text, color = if (primary) XColors.OnAccent else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Message(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = XColors.TextDim, fontSize = 17.sp, modifier = Modifier.padding(32.dp))
    }
}

/** État vide avec son bouton d'action (cahier des charges, section 4). */
@Composable
fun EmptyState(title: String, action: String?, modifier: Modifier = Modifier, onAction: () -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(title, color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        if (action != null) XButton(action, onClick = onAction)
    }
}

/** Squelette gris animé (jamais d'écran blanc pendant un chargement). */
@Composable
fun ShimmerRows(rows: Int = 3, horizontal: Boolean = false) {
    val alpha = if (Prefs.lightDevice) 0.6f else {
        val t = rememberInfiniteTransition(label = "shimmer")
        t.animateFloat(0.35f, 0.85f, infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Reverse), label = "a").value
    }
    Column(Modifier.alpha(alpha)) {
        repeat(rows) {
            Box(Modifier.padding(start = 24.dp, top = 16.dp, bottom = 10.dp).width(180.dp).height(18.dp)
                .background(XColors.Shimmer, RoundedCornerShape(4.dp)))
            Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(7) {
                    Box(Modifier.width(if (horizontal) 220.dp else 128.dp)
                        .aspectRatio(if (horizontal) 16f / 9f else 2f / 3f)
                        .background(XColors.Shimmer, RoundedCornerShape(10.dp)))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Barre de progression d'une vignette (reprise, épisode commencé). */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).background(XColors.Accent))
    }
}

/**
 * Champ de saisie adapté à la télécommande : le focus seul n'ouvre pas le clavier, il faut
 * appuyer sur OK (ou toucher le champ). Le clavier se ferme sur « OK / Rechercher ».
 */
@Composable
fun InputField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    search: Boolean = false,
    onSubmit: () -> Unit = {},
) {
    var editing by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    if (!editing) {
        Box(modifier.focusCard(shape) { editing = true }.background(XColors.SurfaceHigh, shape).padding(horizontal = 14.dp, vertical = 11.dp)) {
            Text(value.ifEmpty { hint }, color = if (value.isEmpty()) XColors.TextDim else XColors.Text, fontSize = 15.sp, maxLines = 1)
        }
        return
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var had by remember { mutableStateOf(false) }
    val done = { keyboard?.hide(); editing = false; onSubmit() }
    androidx.compose.foundation.text.BasicTextField(
        value, onChange, singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(color = XColors.Text, fontSize = 15.sp),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(XColors.Accent),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            imeAction = if (search) androidx.compose.ui.text.input.ImeAction.Search else androidx.compose.ui.text.input.ImeAction.Done,
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { done() }, onDone = { done() }),
        modifier = modifier.focusRequester(focus)
            .onFocusChanged { if (it.isFocused) had = true else if (had) editing = false }
            .border(2.dp, XColors.Focus, shape)
            .background(XColors.SurfaceHigh, shape).padding(horizontal = 14.dp, vertical = 11.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(hint, color = XColors.TextDim, fontSize = 15.sp)
            inner()
        },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() }; keyboard?.show() }
}
