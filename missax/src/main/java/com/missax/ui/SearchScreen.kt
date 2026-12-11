package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.missax.R
import com.missax.core.search.Search
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.remember
import com.missax.core.audio.Audio
import com.missax.core.player.AudioInfo
import com.missax.core.audio.Radio
import com.missax.core.catalog.XItem
import com.missax.core.universe.XUniverse
import com.missax.games.Games
import kotlinx.coroutines.delay

/**
 * Recherche avec choix de l'univers (« Rechercher dans », demande du propriétaire) : Tout, ou
 * un univers précis (Films, Séries, TV Direct…). Par défaut, l'univers d'où l'on vient.
 */
@Composable
fun SearchScreen() {
    var query by rememberSaveable { mutableStateOf(Nav.searchQuery ?: "") }
    var universeId by rememberSaveable { mutableStateOf(Nav.universe.takeIf { it != XUniverse.HOME }?.id ?: "") }
    val universe = XUniverse.byId(universeId)
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Nav.searchQuery = null }
    val context = androidx.compose.ui.platform.LocalContext.current
    var results by remember { mutableStateOf(Search.Results()) }
    val games = remember(query, universeId) {
        val needle = XItem.normalize(query.trim())
        if (universe != XUniverse.GAMES || needle.length < 2) emptyList()
        else Games.cachedCatalogue(context)?.games.orEmpty().filter { XItem.normalize(it.title).contains(needle) }
    }

    LaunchedEffect(query, universeId) {
        delay(450) // on attend la fin de la frappe
        Search.search(query, universe).collect { results = it }
    }
    val universeName = universe?.let { stringResource(it.title) }

    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize()) {
        GridSelect(
            stringResource(R.string.search_in), universeName ?: stringResource(R.string.chip_all),
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp), active = universe != null,
        ) { choosing = true }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = {
                Text(if (universeName == null) stringResource(R.string.search_hint) else stringResource(R.string.search_in_hint, universeName))
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            // « Rechercher » du clavier : on ferme le clavier et on descend vers les résultats.
            keyboardActions = KeyboardActions(onSearch = {
                keyboard?.hide()
                focus.moveFocus(FocusDirection.Down)
            }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
                // Télécommande : bas / haut quittent le champ (sinon le focus y reste bloqué).
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionDown -> { keyboard?.hide(); focus.moveFocus(FocusDirection.Down) }
                        Key.DirectionUp -> focus.moveFocus(FocusDirection.Up)
                        else -> false
                    }
                },
        )
        if (results.pending > 0) {
            Text(
                stringResource(R.string.search_pending, results.pending),
                color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 28.dp),
            )
        }
        if (choosing) UniverseChooser(universe, onClose = { choosing = false }) { universeId = it?.id ?: ""; choosing = false }
        val empty = results.channels.isEmpty() && results.bySource.isEmpty() && games.isEmpty()
        if (query.length >= 2 && empty && results.pending == 0) {
            Message(stringResource(R.string.search_none))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (results.channels.isNotEmpty()) item {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(
                        stringResource(R.string.channels), color = XColors.Text, fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 24.dp, bottom = 8.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(results.channels, key = { it.number }) { ch ->
                            Text(
                                "${ch.number}  ${ch.name}", color = XColors.Text, fontSize = 15.sp,
                                modifier = Modifier
                                    .focusCard(RoundedCornerShape(8.dp)) { playChannel(ch, results.channels) }
                                    .background(XColors.SurfaceHigh)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
            if (games.isNotEmpty()) item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(games, key = { it.id }) { g ->
                        Text(
                            g.title, color = XColors.Text, fontSize = 15.sp,
                            modifier = Modifier
                                .focusCard(RoundedCornerShape(8.dp)) { Nav.go(XUniverse.GAMES) }
                                .background(XColors.SurfaceHigh)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
            items(results.bySource, key = { it.first }) { (source, items) ->
                val title = when {
                    source != Search.LOCAL -> source
                    universeName == null -> stringResource(R.string.search_already_home)
                    else -> stringResource(R.string.search_already_in, universeName)
                }
                ItemRow(title, items) { item ->
                    if (item.apiName == Radio.API_NAME) { Audio.play(context, items, items.indexOf(item).coerceAtLeast(0), AudioInfo.Kind.RADIO); openPlayerOnTv(context) }
                    else Play.open(context, item, items)
                }
            }
        }
    }
}

/** Choix de l'univers de recherche : grille de 3 colonnes, utilisable à la télécommande. */
@Composable
private fun UniverseChooser(selected: XUniverse?, onClose: () -> Unit, onPick: (XUniverse?) -> Unit) {
    TvDialog(onDismissRequest = onClose) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .background(XColors.Surface, RoundedCornerShape(20.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.search_choose_universe), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val choices = listOf<XUniverse?>(null) + XUniverse.content
            ControlGrid(choices.map { u ->
                @Composable { m: Modifier ->
                    GridTab(if (u == null) stringResource(R.string.chip_all) else stringResource(u.title), u == selected, m) { onPick(u) }
                }
            })
        }
    }
}
