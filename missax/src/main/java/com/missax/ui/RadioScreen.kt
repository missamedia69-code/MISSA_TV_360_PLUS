package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.core.audio.Audio
import com.missax.core.audio.Radio
import com.missax.core.catalog.XItem
import com.missax.core.db.Library
import com.missax.core.player.AudioInfo
import com.missax.core.universe.Universes
import java.util.Locale

private enum class RadioTab(val label: Int) {
    FEATURED(R.string.radio_featured), FAVORITES(R.string.favorites), COUNTRIES(R.string.radio_countries),
    THEMES(R.string.radio_themes), SEARCH(R.string.nav_search)
}

/** Univers Radio (5.11) : À la une, Favoris, Pays, Thèmes, Rechercher. */
@Composable
fun RadioScreen() {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(RadioTab.FEATURED) }
    var country by rememberSaveable { mutableStateOf("FR") }
    var theme by rememberSaveable { mutableStateOf("news") }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val favorites by Library.favorites.collectAsState()
    val favKeys by Library.favoriteKeys.collectAsState()
    val universes by Universes.state.collectAsState()
    val selection = remember { Radio.selection(context) }

    var top by remember { mutableStateOf<List<XItem>?>(null) }
    var list by remember { mutableStateOf<List<XItem>?>(null) }
    LaunchedEffect(Unit) { top = Radio.top() }
    LaunchedEffect(tab, country, theme, submitted) {
        list = null
        list = when (tab) {
            RadioTab.COUNTRIES -> Radio.byCountry(country)
            RadioTab.THEMES -> Radio.byTag(theme)
            RadioTab.SEARCH -> if (submitted.isBlank()) emptyList() else Radio.search(submitted)
            else -> emptyList()
        }
    }
    val ps by com.missax.core.player.XPlayer.state.collectAsState()
    val listening = Stage.listensIn(com.missax.core.universe.XUniverse.RADIO, ps.audio?.kind)
    val favRadios = favorites.filter { it.universe == "radio" }.mapNotNull { it.xItem }
    val fromExtensions = universes["radio"]?.tiles.orEmpty().map { it.item }

    fun play(item: XItem, queue: List<XItem>) {
        if (item.apiName != Radio.API_NAME) return Play.open(context, item, queue)
        Audio.play(context, queue, queue.indexOf(item).coerceAtLeast(0), AudioInfo.Kind.RADIO)
    }
    val fav: (XItem) -> Unit = { Library.toggleFavorite(it, "radio") }

    // Tuiles plus petites (demande du propriétaire) : 5 à 6 par ligne sur téléphone.
    val compact = isCompact()
    val pad = screenPadding()
    val tv = remember { context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    // Bannière-lecteur fixe (demande du propriétaire) : la station écoutée reste en haut,
    // les stations défilent dessous ; sur TV elle défile avec la grille.
    val fixed = !tv && Stage.roomy(context)
    Column(Modifier.fillMaxSize()) {
    val hero: @Composable () -> Unit = { selection.firstOrNull()?.let { s -> RadioHero(s, Library.keyOf(s) in favKeys, tv, { fav(s) }) { play(s, selection) } } }
    if (fixed) StageBanner(com.missax.core.universe.XUniverse.RADIO, wide) {}
    LazyVerticalGrid(
        GridCells.Adaptive(if (compact) 76.dp else 96.dp),
        Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(start = pad, end = pad, bottom = 24.dp, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 14.dp),
    ) {
        if (!fixed) full { StageBanner(com.missax.core.universe.XUniverse.RADIO, wide) { if (tab == RadioTab.FEATURED) hero() } }
        else if (tab == RadioTab.FEATURED && !listening) full { hero() }
        full {
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RadioTab.entries.forEach { t -> ChoiceChip(stringResource(t.label), t == tab) { tab = t } }
                ChoiceChip("+ " + stringResource(R.string.radio_add), false) { adding = true }
            }
        }
        when (tab) {
            RadioTab.FEATURED -> {
                section(R.string.radio_selection)
                stations(selection, favKeys, fav) { play(it, selection) }
                section(R.string.radio_top)
                val t = top
                if (t == null) full { Message(stringResource(R.string.loading), Modifier.padding(16.dp)) }
                else stations(t, favKeys, fav) { play(it, t) }
                if (fromExtensions.isNotEmpty()) {
                    section(R.string.radio_extensions)
                    stations(fromExtensions, favKeys, fav) { play(it, fromExtensions) }
                }
            }
            RadioTab.FAVORITES -> {
                if (favRadios.isEmpty()) full { EmptyState(stringResource(R.string.radio_no_favorites), stringResource(R.string.radio_add)) { adding = true } }
                else stations(favRadios, favKeys, fav) { play(it, favRadios) }
            }
            RadioTab.COUNTRIES -> {
                Radio.countries.forEach { (continent, codes) ->
                    full {
                        Column {
                            Text(stringResource(continentLabel(continent)), color = XColors.TextDim, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(codes) { c -> Pill(countryName(c), c == country) { country = c } }
                            }
                        }
                    }
                }
                results(list, favKeys, fav, ::play)
            }
            RadioTab.THEMES -> {
                full {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(Radio.themes) { (label, tag) -> Pill(label, tag == theme) { theme = tag } }
                    }
                }
                results(list, favKeys, fav, ::play)
            }
            RadioTab.SEARCH -> {
                full {
                    SearchField(query, { query = it }) { submitted = query.trim() }
                }
                if (submitted.isNotBlank()) results(list, favKeys, fav, ::play)
            }
        }
    }
    }
    if (adding) AddRadioDialog(onDismiss = { adding = false }) { name, url ->
        Library.toggleFavorite(Radio.station(name, url, null, null), "radio")
        adding = false
        tab = RadioTab.FAVORITES
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.full(content: @Composable () -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }) { content() }

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.section(title: Int) = full {
    Text(stringResource(title), color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.results(
    list: List<XItem>?, favKeys: Set<String>, fav: (XItem) -> Unit, play: (XItem, List<XItem>) -> Unit,
) {
    when {
        list == null -> full { Message(stringResource(R.string.loading), Modifier.padding(16.dp)) }
        list.isEmpty() -> full { Message(stringResource(R.string.radio_none), Modifier.padding(16.dp)) }
        else -> stations(list, favKeys, fav) { play(it, list) }
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.stations(
    list: List<XItem>, favKeys: Set<String>, fav: (XItem) -> Unit, onClick: (XItem) -> Unit,
) = items(list, key = { it.apiName + "|" + it.url + "|" + it.name }) { s ->
    StationTile(s, Library.keyOf(s) in favKeys, { fav(s) }) { onClick(s) }
}

/** Station mise en avant : grand logo, nom, thème et « Écouter ». */
@Composable
private fun RadioHero(s: XItem, favorite: Boolean, tv: Boolean, onFavorite: () -> Unit, onPlay: () -> Unit) {
    val compact = isCompact()
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.horizontalGradient(
            listOf(Color(0xFF0F766E), Color(0xFF3730A3), Color(0xFF1E1B4B))), shape).padding(if (compact) 14.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 22.dp),
    ) {
        Box(Modifier.size(if (compact) 104.dp else 128.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x33000000)), contentAlignment = Alignment.Center) {
            Text(s.name.take(2).uppercase(), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
            s.poster?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Equalizer(size = 14.dp)
                Text(stringResource(R.string.badge_live), color = XColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }
            Text(s.name, color = Color.White, fontSize = if (compact) 21.sp else 28.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            s.subtitle?.let { Text(it, color = Color(0xFFCBD5E1), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("▶   " + stringResource(R.string.listen)) { onPlay() }
                RoundAction(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline, stringResource(R.string.favorite), favorite, onFavorite)
            }
        }
    }
}

/**
 * Tuile logo + nom ; appui long = favori. La station en cours d'écoute a un liseré d'accent et
 * la mention « En écoute » (le mini-lecteur en bas reprend son nom et ses commandes).
 */
@Composable
private fun StationTile(item: XItem, favorite: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) {
    val q by Audio.state.collectAsState()
    val ps by com.missax.core.player.XPlayer.state.collectAsState()
    val playing = ps.audio != null && q.current?.let { it.url == item.url && it.apiName == item.apiName } == true
    val shape = RoundedCornerShape(18.dp)
    Column {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f)
                .focusCard(shape, onLongClick = onLongClick, onClick = onClick)
                .background(XColors.Surface, shape)
                .then(if (playing) Modifier.border(2.dp, XColors.Accent, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(item.name.take(2).uppercase(), color = XColors.TextDim, fontSize = 16.sp, fontWeight = FontWeight.Black)
            item.poster?.let {
                AsyncImage(it, null, Modifier.fillMaxSize().padding(6.dp).clip(RoundedCornerShape(13.dp)), contentScale = ContentScale.Fit)
            }
            if (favorite) Text("♥", color = XColors.Accent, fontSize = 13.sp, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp))
            // La station écoutée : liseré et petites barres qui bougent.
            if (playing) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC000000), RoundedCornerShape(8.dp)).padding(5.dp)) { Equalizer(size = 14.dp) }
        }
        Text(item.name, color = if (playing) XColors.Accent else XColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 3.dp))
        item.subtitle?.let {
            Text(it.substringBefore(" •"), color = XColors.TextDim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, onSubmit: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        InputField(value, onChange, stringResource(R.string.radio_search_hint), Modifier.weight(1f), search = true, onSubmit = onSubmit)
        XButton(stringResource(R.string.nav_search)) { onSubmit() }
    }
}

@Composable
private fun AddRadioDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    TvDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(XColors.Surface, RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.radio_add), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Field(name, { name = it }, stringResource(R.string.radio_name))
            Field(url, { url = it }, stringResource(R.string.radio_url))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                XButton(stringResource(R.string.add)) {
                    val u = url.trim()
                    if (name.isNotBlank() && (u.startsWith("http://") || u.startsWith("https://"))) onAdd(name.trim(), u)
                }
                XButton(stringResource(R.string.cancel), primary = false, onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String) {
    InputField(value, onChange, hint, Modifier.fillMaxWidth())
}

private fun continentLabel(c: String) = when (c) {
    "africa" -> R.string.continent_africa
    "europe" -> R.string.continent_europe
    "america" -> R.string.continent_america
    "asia" -> R.string.continent_asia
    else -> R.string.continent_oceania
}

private fun countryName(code: String) = Locale("", code).getDisplayCountry(Locale.getDefault()).ifBlank { code }

