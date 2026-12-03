package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
    var country by rememberSaveable { mutableStateOf("CM") }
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
    val favRadios = favorites.filter { it.universe == "radio" }.mapNotNull { it.xItem }
    val fromExtensions = universes["radio"]?.tiles.orEmpty().map { it.item }

    fun play(item: XItem, queue: List<XItem>) {
        if (item.apiName != Radio.API_NAME) return Play.open(context, item, queue)
        Audio.play(context, queue, queue.indexOf(item).coerceAtLeast(0), AudioInfo.Kind.RADIO)
    }
    val fav: (XItem) -> Unit = { Library.toggleFavorite(it, "radio") }

    LazyVerticalGrid(
        GridCells.Adaptive(132.dp),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        full {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(RadioTab.entries) { t -> Pill(stringResource(t.label), t == tab) { tab = t } }
                item { Pill("+ " + stringResource(R.string.radio_add), false) { adding = true } }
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
    if (adding) AddRadioDialog(onDismiss = { adding = false }) { name, url ->
        Library.toggleFavorite(Radio.station(name, url, null, null), "radio")
        adding = false
        tab = RadioTab.FAVORITES
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.full(content: @Composable () -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }) { content() }

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.section(title: Int) = full {
    Text(stringResource(title), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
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

/** Tuile logo + nom ; appui long = favori. */
@Composable
private fun StationTile(item: XItem, favorite: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) {
    Column {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f)
                .focusCard(RoundedCornerShape(12.dp), onLongClick = onLongClick, onClick = onClick)
                .background(XColors.Surface, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(item.name.take(2).uppercase(), color = XColors.TextDim, fontSize = 28.sp, fontWeight = FontWeight.Black)
            item.poster?.let {
                AsyncImage(it, null, Modifier.fillMaxSize().padding(14.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Fit)
            }
            if (favorite) Text("♥", color = XColors.Accent, fontSize = 16.sp, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Text(item.name, color = XColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        item.subtitle?.let {
            Text(it, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, onSubmit: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(color = XColors.Text, fontSize = 16.sp),
            cursorBrush = SolidColor(XColors.Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            modifier = Modifier.weight(1f).background(XColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(14.dp),
            decorationBox = { inner ->
                if (value.isEmpty()) Text(stringResource(R.string.radio_search_hint), color = XColors.TextDim, fontSize = 16.sp)
                inner()
            },
        )
        XButton(stringResource(R.string.nav_search)) { onSubmit() }
    }
}

@Composable
private fun AddRadioDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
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
    BasicTextField(
        value, onChange, singleLine = true,
        textStyle = TextStyle(color = XColors.Text, fontSize = 15.sp),
        cursorBrush = SolidColor(XColors.Accent),
        modifier = Modifier.fillMaxWidth().background(XColors.SurfaceHigh, RoundedCornerShape(8.dp)).padding(12.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(hint, color = XColors.TextDim, fontSize = 15.sp)
            inner()
        },
    )
}

private fun continentLabel(c: String) = when (c) {
    "africa" -> R.string.continent_africa
    "europe" -> R.string.continent_europe
    "america" -> R.string.continent_america
    "asia" -> R.string.continent_asia
    else -> R.string.continent_oceania
}

private fun countryName(code: String) = Locale("", code).getDisplayCountry(Locale.getDefault()).ifBlank { code }

