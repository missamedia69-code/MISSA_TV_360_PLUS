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
import com.missax.core.catalog.XRow
import com.missax.core.catalog.Universe
import com.missax.core.search.Search
import kotlinx.coroutines.delay

/** Recherche unique : films, séries (toutes les extensions) et chaînes TV. */
@Composable
fun SearchScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    var results by androidx.compose.runtime.remember { mutableStateOf(Search.Results()) }

    LaunchedEffect(query) {
        delay(450) // on attend la fin de la frappe
        Search.search(query).collect { results = it }
    }

    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_hint)) },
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
        val empty = results.channels.isEmpty() && results.bySource.isEmpty()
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
            items(results.bySource, key = { it.first }) { (source, items) ->
                RowSection(XRow(stringResource(R.string.results), source, Universe.OTHER, false, items)) {
                    Nav.open(Screen.Detail(it))
                }
            }
        }
    }
}
