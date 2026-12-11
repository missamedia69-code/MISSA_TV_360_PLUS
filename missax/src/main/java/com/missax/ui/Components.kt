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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import com.missax.core.universe.XUniverse

/**
 * Élément cliquable de la télécommande. Au repos : ni bordure ni fond. Avec le focus : léger
 * agrandissement (1,05) et contour fin clair (2 dp, blanc à 80 %), visible de loin sur une TV
 * (consigne « pastilles », section 11). Un seul style partout.
 */
fun Modifier.focusCard(
    shape: RoundedCornerShape = RoundedCornerShape(10.dp),
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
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
        .border(2.dp, if (focused) XColors.Focus else Color.Transparent, shape)
        .then(
            if (onLongClick != null || onDoubleClick != null)
                Modifier.combinedClickable(onLongClick = onLongClick, onDoubleClick = onDoubleClick, onClick = onClick)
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
    tile: Tile? = null,
    onClick: () -> Unit,
) {
    // TV : la vignette choisie se présente dans la bannière, et une affiche s'élargit.
    val onTileFocus = LocalTileFocus.current
    var picked by remember { mutableStateOf(false) }
    val intoView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    // 12 % plus petites qu'avant (consigne « pastilles »), ratio conservé.
    // Podcasts : pochettes carrées entières ; Enfants : coins très ronds.
    val universe = LocalUniverse.current
    val square = !horizontal && universe == XUniverse.PODCASTS
    val corner = if (universe == XUniverse.KIDS) 22.dp else 10.dp
    val w = width ?: if (horizontal) POSTER_WIDE else if (square) POSTER * 1.15f else POSTER
    val expands = onTileFocus != null && !horizontal && !square && width == null
    val shownWidth = if (expands && picked) w * 2.2f else w
    val cardWidth = if (!expands || Prefs.lightDevice) shownWidth
    else androidx.compose.animation.core.animateDpAsState(shownWidth, tween(180), label = "carte").value
    if (expands && picked) LaunchedEffect(Unit) { kotlinx.coroutines.delay(if (Prefs.lightDevice) 30 else 200); runCatching { intoView.bringIntoView() } }
    Column(
        Modifier.width(cardWidth).bringIntoViewRequester(intoView).onFocusChanged {
            picked = it.hasFocus
            if (picked) onTileFocus?.invoke(tile ?: Tile(item, listOf(item), emptyList()))
        },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (expands) Modifier.height(w * 1.5f) else Modifier.aspectRatio(if (horizontal) 16f / 9f else if (square) 1f else 2f / 3f))
                .focusCard(RoundedCornerShape(corner), onLongClick = onLongClick, onClick = onClick)
                // Fond discret sous l'image : la place de l'affiche reste visible pendant le
                // chargement (sans cadre ni bordure).
                .background(XColors.Surface),
        ) {
            // Affiche introuvable (même via le relais) : le titre à la place d'une case vide.
            // Même chose pendant le chargement : la carte porte son titre au lieu d'être vide.
            var failed by remember(item.poster) { mutableStateOf(false) }
            var shown by remember(item.poster) { mutableStateOf(false) }
            if (item.poster != null && !failed) {
                AsyncImage(
                    model = posterRequest(item.poster, item.posterHeaders),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    alignment = if (expands && picked) androidx.compose.ui.BiasAlignment(0f, -0.6f) else Alignment.Center,
                    onSuccess = { shown = true },
                    onError = { failed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!shown) {
                Text(
                    item.name, color = XColors.TextDim, fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                )
            }
            // Seuls badges gardés : « EN DIRECT » et la progression de reprise (le nombre de
            // sources est dans la fiche, la durée sous le titre).
            if (item.live) Badge(stringResource(R.string.badge_live), XColors.Live, Modifier.align(Alignment.TopStart).padding(6.dp))
            if (progress > 0f) ProgressLine(progress, Modifier.align(Alignment.BottomStart))
        }
        Text(
            item.name, color = XColors.Text, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 2.dp),
        )
        val duration = item.minutes?.takeIf { !item.live }?.let { if (it >= 60) "${it / 60} h ${"%02d".format(it % 60)}" else "$it min" }
        (item.subtitle ?: duration)?.let {
            Text(it, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp))
        }
    }
}

@Composable
fun TileCard(tile: Tile, horizontal: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) =
    PosterCard(tile.item, horizontal, tile.sources.size, onLongClick = onLongClick, tile = tile, onClick = onClick)

/** Une rangée d'univers, avec « Voir tout » quand elle est longue. */
@Composable
fun RowSection(
    title: String,
    tiles: List<Tile>,
    horizontal: Boolean,
    onSeeAll: (() -> Unit)?,
    onTile: (Tile) -> Unit,
) {
    Column(Modifier.padding(top = 2.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = screenPadding(), end = screenPadding() - 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = XColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (onSeeAll != null) {
                ActionLink(stringResource(R.string.see_all) + "  ›", onClick = onSeeAll)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = screenPadding(), vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Doublons (deux extensions « Arte » avec la même adresse) : la clé en double faisait planter l'appli.
            items(tiles.distinctBy { it.key }, key = { it.key }) { tile -> TileCard(tile, horizontal) { onTile(tile) } }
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
            items(items.distinctBy { it.apiName + it.url }, key = { it.apiName + it.url }) { item -> PosterCard(item, false) { onItem(item) } }
        }
    }
}

/** Largeur des affiches (2:3) et des vignettes (16:9). */
val POSTER = 112.dp
val POSTER_WIDE = 194.dp

/**
 * Onglet texte (consigne « pastilles ») : texte seul ; l'onglet actif est souligné de 2 dp
 * de la couleur d'accent, sans fond. Remplace les anciennes pastilles de choix.
 */
@Composable
fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    TextTab(text, selected, modifier, onClick = onClick)

@Composable
fun TextTab(text: String, selected: Boolean, modifier: Modifier = Modifier, fontSize: Int = 15, onClick: () -> Unit) {
    val accent = XColors.Accent
    Box(modifier.focusCard(RoundedCornerShape(8.dp), onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp)) {
        Text(
            text, color = if (selected) XColors.Text else XColors.TextDim, fontSize = fontSize.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
            modifier = Modifier.drawBehind {
                if (selected) {
                    val h = 2.dp.toPx()
                    drawRect(accent, topLeft = Offset(0f, size.height + 3.dp.toPx()), size = Size(size.width, h))
                }
            }.padding(bottom = 2.dp),
        )
    }
}

/**
 * Ligne de choix (sources, options, réglages) : bouton radio, texte, détail ; le choix actif a
 * un liseré d'accent à gauche et un radio rempli, sans grande boîte colorée.
 */
@Composable
fun ChoiceRow(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    detail: String? = null,
    trailing: String? = null,
    radio: Boolean = true,
    onClick: () -> Unit,
) {
    val accent = XColors.Accent
    Row(
        modifier.fillMaxWidth().focusCard(RoundedCornerShape(10.dp), onClick = onClick)
            .drawBehind { if (selected) drawRect(accent, size = Size(3.dp.toPx(), size.height)) }
            .padding(start = 14.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (radio) RadioDot(selected)
        Column(Modifier.weight(1f)) {
            Text(text, color = XColors.Text, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        trailing?.let { Text(it, color = XColors.TextDim, fontSize = 13.sp) }
    }
}

@Composable
fun RadioDot(selected: Boolean) {
    Box(
        Modifier.size(18.dp).border(2.dp, if (selected) XColors.Accent else XColors.TextDim, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(8.dp).background(XColors.Accent, CircleShape))
    }
}

/**
 * Lien texte (avec icône facultative) : « Plus d'infos », « Voir tout », « Mettre à jour la
 * liste », « Recharger les liens »… Pas de fond, pas de cadre ; contour au focus seulement.
 */
@Composable
fun ActionLink(text: String, modifier: Modifier = Modifier, icon: String? = null, dim: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.focusCard(RoundedCornerShape(8.dp), onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon?.let { Text(it, color = XColors.TextDim, fontSize = 15.sp) }
        Text(text, color = if (dim) XColors.TextDim else XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Liste discrète « Source : Toutes ▾ » : libellé gris, valeur blanche (accent si un filtre est appliqué), sans cadre. */
@Composable
fun SelectLink(label: String, value: String, modifier: Modifier = Modifier, active: Boolean = false, short: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.focusCard(RoundedCornerShape(8.dp), onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // [short] (téléphone) : le nom au repos, la valeur seule quand le filtre est appliqué.
        if (!short) Text("$label : ", color = XColors.TextDim, fontSize = 13.sp, maxLines = 1)
        Text(if (short && !active) label else value, color = if (active) XColors.Accent else XColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Text("  ▾", color = XColors.TextDim, fontSize = 12.sp)
    }
}

/** Seule pastille admise dans une barre de filtres : le filtre appliqué, supprimable (✕). */
@Composable
fun ActiveFilter(text: String, modifier: Modifier = Modifier, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.focusCard(shape, onClick = onRemove).background(XColors.Accent, shape)
            .padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, color = XColors.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text("✕", color = XColors.OnAccent, fontSize = 12.sp)
    }
}

/**
 * Bouton : plein (couleur d'accent) pour l'action principale, une seule par zone ; sinon
 * discret (transparent, filet fin).
 */
@Composable
fun XButton(text: String, primary: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .focusCard(shape, onClick = onClick)
            .then(if (primary) Modifier.background(XColors.Accent, shape) else Modifier.border(1.dp, XColors.Divider, shape))
            .padding(horizontal = 20.dp, vertical = 11.dp),
    ) {
        // Jamais de texte vertical ni coupé en plein mot (demande du propriétaire) : une ligne.
        Text(text, color = if (primary) XColors.OnAccent else XColors.Text, fontSize = 15.sp,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center))
    }
}

/**
 * Action d'une grille (fiche d'un titre, téléphone) : icône au-dessus d'un libellé court, sur
 * une case de largeur égale ; rien ne défile de côté.
 */
@Composable
fun GridAction(icon: String, text: String, modifier: Modifier = Modifier, dim: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.heightIn(min = 52.dp).border(1.dp, XColors.Divider, shape).focusCard(shape, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(icon, color = if (dim) XColors.TextDim else XColors.Text, fontSize = 15.sp, maxLines = 1)
        Text(text, color = if (dim) XColors.TextDim else XColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    Box(Modifier.width(if (horizontal) POSTER_WIDE else POSTER)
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
    // Sortie de la saisie : le focus revient sur le champ (jamais perdu ailleurs sur la TV).
    val boxFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var refocus by remember { mutableStateOf(false) }
    if (!editing) {
        Box(modifier.focusRequester(boxFocus).focusCard(shape) { editing = true }.background(XColors.SurfaceHigh, shape).padding(horizontal = 14.dp, vertical = 11.dp)) {
            Text(value.ifEmpty { hint }, color = if (value.isEmpty()) XColors.TextDim else XColors.Text, fontSize = 15.sp, maxLines = 1)
        }
        LaunchedEffect(refocus) { if (refocus) { runCatching { boxFocus.requestFocus() }; refocus = false } }
        return
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var had by remember { mutableStateOf(false) }
    val done = { keyboard?.hide(); editing = false; refocus = true; onSubmit() }
    // Retour pendant la saisie (télécommande) : ferme seulement le clavier, sans quitter l'écran.
    androidx.activity.compose.BackHandler { keyboard?.hide(); editing = false; refocus = true }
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
            .border(2.dp, XColors.Accent, shape)
            .background(XColors.SurfaceHigh, shape).padding(horizontal = 14.dp, vertical = 11.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(hint, color = XColors.TextDim, fontSize = 15.sp)
            inner()
        },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() }; keyboard?.show() }
}

/**
 * Téléphone (pas TV, moins de 600 dp de large) : mises en page plus serrées, tuiles plus
 * petites (demande du propriétaire : l'appli doit être aussi bien rangée sur téléphone que sur TV).
 */
@Composable
fun isCompact(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tv = remember { isTv(context) }
    return !tv && !Device.wide(androidx.compose.ui.platform.LocalContext.current)
}

/** Marge latérale des écrans : 16 dp sur téléphone, 24 dp ailleurs. */
@Composable
fun screenPadding() = if (isCompact()) 16.dp else 24.dp

/** Icône monochrome (res/drawable, blanche) teintée. */
@Composable
fun XIcon(res: Int, tint: Color, modifier: Modifier = Modifier, size: Int = 24, description: String? = null) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(res), description,
        modifier.size(size.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint),
    )
}

/** Utilitaire en icône seule (Recherche, Téléchargements, Paramètres, Profil) : accent si actif. */
@Composable
fun IconAction(res: Int, description: String, selected: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.focusCard(CircleShape, onClick = onClick).padding(9.dp)) {
        XIcon(res, if (selected) XColors.Accent else XColors.Text, size = 22, description = description)
    }
}

/**
 * Grille de contrôles (demande du propriétaire) : filtres, tri et listes rangés par 3 sur des
 * lignes de largeur égale, au lieu d'une barre qui défile de côté. Chaque cellule reçoit le
 * Modifier de sa colonne.
 */
@Composable
fun ControlGrid(cells: List<@Composable (Modifier) -> Unit>, modifier: Modifier = Modifier, columns: Int = 3) {
    // TV et grands écrans (demande du propriétaire) : toutes les listes ont la même taille,
    // quel que soit l'écran (Films, Séries, Accueil…), rangées à gauche au lieu de s'étirer.
    val context = androidx.compose.ui.platform.LocalContext.current
    val tv = remember { isTv(context) }
    if (tv || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            cells.forEach { cell -> cell(Modifier.width(240.dp)) }
        }
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        cells.chunked(columns).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { cell -> cell(Modifier.weight(1f)) }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Cellule de [ControlGrid] : libellé gris au-dessus, valeur blanche, flèche ▾ ; filet fin,
 * liseré d'accent quand un filtre est appliqué. Compacte (≈ 44 dp de haut).
 */
@Composable
fun GridSelect(label: String, value: String, modifier: Modifier = Modifier, active: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.heightIn(min = 44.dp)
            .border(1.dp, if (active) XColors.Accent else XColors.Divider, shape)
            .focusCard(shape, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, color = if (active) XColors.Accent else XColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("▾", color = XColors.TextDim, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp))
    }
}

/** Onglet de [ControlGrid] : texte centré, filet fin ; l'onglet actif en couleur d'accent. */
@Composable
fun GridTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.heightIn(min = 38.dp)
            .then(if (selected) Modifier.background(XColors.Accent, shape) else Modifier.border(1.dp, XColors.Divider, shape))
            .focusCard(shape, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) XColors.OnAccent else XColors.Text, fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
