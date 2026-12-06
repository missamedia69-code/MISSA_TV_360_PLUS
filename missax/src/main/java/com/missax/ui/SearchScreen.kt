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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.missax.R
import com.missax.core.search.Search
import kotlinx.coroutines.delay

/** Recherche unique : films, séries (toutes les extensions) et chaînes TV. */
@Composable
fun SearchScreen() {
    var query by rememberSaveable { mutableStateOf(Nav.searchQuery ?: "") }
    LaunchedEffect(Unit) { Nav.searchQuery = null }
    val context = androidx.compose.ui.platform.LocalContext.current
    val viewport = LocalConfiguration.current.screenWidthDp
    val side = if (viewport >= 900) 48.dp else if (viewport >= 600) 32.dp else 20.dp
    var results by androidx.compose.runtime.remember { mutableStateOf(Search.Results()) }

    LaunchedEffect(query) {
        delay(450)
        Search.search(query).collect { results = it }
    }

    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val hasResults = results.channels.isNotEmpty() || results.bySource.isNotEmpty()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "search_header") {
            Column(
                Modifier.fillMaxWidth().padding(start = side, end = side, top = if (viewport >= 600) 30.dp else 18.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.nav_search),
                    color = XColors.Text,
                    fontSize = if (viewport >= 600) 30.sp else 25.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.search_hint),
                    color = XColors.TextDim,
                    fontSize = 14.sp,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        focus.moveFocus(FocusDirection.Down)
                    }),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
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
                        color = XColors.TextDim,
                        fontSize = 13.sp,
                    )
                } else if (query.length >= 2 && hasResults) {
                    Text(
                        "${results.bySource.sumOf { it.second.size }} résultats · ${results.channels.size} chaînes",
                        color = XColors.TextDim,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        if (results.channels.isNotEmpty()) item(key = "channels") {
            Column(Modifier.padding(vertical = 10.dp)) {
                Text(
                    stringResource(R.string.channels),
                    color = XColors.Text,
                    fontSize = if (viewport >= 600) 21.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = side, bottom = 8.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = side, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(results.channels, key = { it.number }) { ch ->
                        Text(
                            "${ch.number}  ${ch.name}",
                            color = XColors.Text,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .focusCard(RoundedCornerShape(10.dp)) { playChannel(ch, results.channels) }
                                .background(XColors.Surface)
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                        )
                    }
                }
            }
        }

        items(results.bySource, key = { it.first }) { (source, items) ->
            ItemRow(source, items) { Play.open(context, it, items) }
        }

        if (query.length >= 2 && !hasResults && results.pending == 0) {
            item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 36.dp)) {
                    Text(
                        stringResource(R.string.search_none),
                        color = XColors.Text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "Essayez un autre titre ou vérifiez l’orthographe.",
                        color = XColors.TextDim,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
