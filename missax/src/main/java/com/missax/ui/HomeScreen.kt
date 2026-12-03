package com.missax.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.missax.R
import com.missax.core.catalog.Catalog
import com.missax.core.catalog.Universe
import com.missax.core.plugins.Extensions

@Composable
fun HomeScreen() {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar()
        when (Nav.tab) {
            Tab.HOME -> CatalogTab(null)
            Tab.MOVIES -> CatalogTab(Universe.MOVIES)
            Tab.SERIES -> CatalogTab(Universe.SERIES)
            Tab.LIVE -> LiveScreen()
            Tab.SEARCH -> SearchScreen()
        }
    }
}

@Composable
private fun TopBar() {
    val tabs = listOf(
        Tab.HOME to R.string.tab_home,
        Tab.MOVIES to R.string.tab_movies,
        Tab.SERIES to R.string.tab_series,
        Tab.LIVE to R.string.tab_live,
        Tab.SEARCH to R.string.tab_search,
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("MISSA", color = XColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text(" X", color = XColors.Accent, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(28.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(tabs) { (tab, label) ->
                Pill(stringResource(label), Nav.tab == tab) { Nav.tab = tab }
            }
        }
    }
}

@Composable
private fun CatalogTab(universe: Universe?) {
    val catalog by Catalog.state.collectAsState()
    val ext by Extensions.state.collectAsState()
    val rows = remember(catalog.rows, universe) {
        if (universe == null) catalog.rows else catalog.rows.filter { it.universe == universe }
    }
    Column(Modifier.fillMaxSize()) {
        if (catalog.refreshing || ext.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp))
        }
        if (rows.isEmpty()) {
            Message(
                stringResource(
                    if (ext.providers.isEmpty()) R.string.loading_extensions
                    else if (catalog.refreshing) R.string.loading else R.string.no_content
                )
            )
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { it.source + "/" + it.title + "/" + it.items.first().url }) { row ->
                    RowSection(row) { Nav.open(Screen.Detail(it)) }
                }
                item { Spacer(Modifier.padding(24.dp)) }
            }
        }
    }
}
