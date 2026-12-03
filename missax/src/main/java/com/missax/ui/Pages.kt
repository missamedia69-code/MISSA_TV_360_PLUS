package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.universe.Universes
import com.missax.core.universe.XUniverse

/** « Voir tout » : toute une catégorie d'un univers en grille. */
@Composable
fun GridScreen(u: XUniverse, rowId: String) {
    val context = LocalContext.current
    val all by Universes.state.collectAsState()
    val content = all[u.id]
    val f = remember(u) { UFilter.of(u) }
    val row = content?.rows?.firstOrNull { it.id == rowId }
    val tiles = remember(content, rowId, f.excluded, f.sort) {
        f.apply(content?.tiles.orEmpty().filter { rowId in it.categories })
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val horizontal = row?.horizontal == true
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
            item {
                Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                    Text(
                        row?.let { stringResource(it.titleRes) } ?: stringResource(u.title),
                        color = XColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.grid_count, tiles.size), color = XColors.TextDim, fontSize = 14.sp,
                        modifier = Modifier.padding(start = 12.dp, bottom = 3.dp),
                    )
                }
            }
            tileGrid(tiles, gridColumns(maxWidth, horizontal), horizontal) { Play.open(context, it, tiles) }
        }
    }
}

/** Écrans prévus aux étapes suivantes. */
@Composable
fun ComingSoon(title: String, extra: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(title, color = XColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.coming_soon), color = XColors.TextDim, fontSize = 16.sp)
        extra()
    }
}

@Composable
fun SettingsPage() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.nav_settings), color = XColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        item { Toggle(stringResource(R.string.settings_data_saver), Prefs.dataSaver) { Prefs.dataSaver = it } }
        item { Toggle(stringResource(R.string.settings_amoled), Prefs.amoled) { Prefs.amoled = it } }
    }
}

@Composable
fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().focusCard(shape) { onChange(!value) }
            .background(XColors.Surface, shape).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = XColors.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = value, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedThumbColor = XColors.OnAccent, checkedTrackColor = XColors.Accent),
        )
    }
}

@Composable
fun ProfilePage() = ComingSoon(stringResource(R.string.nav_profile)) {
    Box { XButton(stringResource(R.string.nav_settings)) { Nav.go(Page.SETTINGS) } }
}
