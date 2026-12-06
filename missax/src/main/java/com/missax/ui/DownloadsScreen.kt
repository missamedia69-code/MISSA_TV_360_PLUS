package com.missax.ui

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.offline.Download
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.core.downloads.Downloads
import com.missax.core.player.XPlayer

/**
 * Téléchargements (section 10) : affiche, taille, progression ; file d'attente (pause,
 * reprise, annuler), lecture hors connexion, suppression multiple.
 */
@Composable
fun DownloadsScreen() {
    val context = LocalContext.current
    val items by Downloads.items.collectAsState()
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    androidx.compose.runtime.LaunchedEffect(Unit) { Downloads.start(context) }
    val free = remember(items.size) { Downloads.folders(context).firstOrNull { it.path == Downloads.folder(context).absolutePath }?.free ?: 0L }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(stringResource(R.string.nav_downloads), color = XColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.dl_free, Formatter.formatShortFileSize(context, free)), color = XColors.TextDim, fontSize = 14.sp,
                    modifier = Modifier.padding(start = 12.dp, bottom = 3.dp))
            }
        }
        if (items.isEmpty()) {
            item { Text(stringResource(R.string.dl_empty), color = XColors.TextDim, fontSize = 16.sp, modifier = Modifier.padding(top = 24.dp)) }
            return@LazyColumn
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val active = items.any { !it.done && !it.failed && !it.paused }
                item {
                    ActionLink(stringResource(if (active) R.string.dl_pause_all else R.string.dl_resume_all), icon = if (active) "❚❚" else "▶") {
                        if (active) Downloads.pauseAll(context) else Downloads.resumeAll(context)
                    }
                }
                item {
                    ActionLink(stringResource(if (selecting) R.string.cancel else R.string.dl_select), icon = if (selecting) "✕" else "☐") {
                        selecting = !selecting; selected = emptySet()
                    }
                }
                if (selecting) item {
                    ActionLink(stringResource(R.string.dl_delete_n, selected.size), icon = "🗑") {
                        selected.forEach { Downloads.remove(context, it) }
                        selected = emptySet(); selecting = false
                    }
                }
            }
        }
        items(items, key = { it.id }) { d ->
            DownloadRow(
                d, selecting, d.id in selected,
                onToggle = { selected = if (d.id in selected) selected - d.id else selected + d.id },
                onPlay = {
                    val meta = d.meta
                    XPlayer.loading(d.title, meta)
                    XPlayer.play(context, d.title, listOf(Downloads.source(d)))
                    Nav.open(Screen.Player())
                },
            )
        }
    }
}

@Composable
private fun DownloadRow(d: Downloads.Item, selecting: Boolean, checked: Boolean, onToggle: () -> Unit, onPlay: () -> Unit) {
    val context = LocalContext.current
    val compact = LocalConfiguration.current.screenWidthDp < 600
    val shape = RoundedCornerShape(12.dp)
    val sizeLabel = Formatter.formatShortFileSize(context, d.bytes) +
        (d.total.takeIf { it > 0 }?.let { " / " + Formatter.formatShortFileSize(context, it) } ?: "")
    val stateLabel = when {
        d.done -> stringResource(R.string.dl_done)
        d.failed -> stringResource(R.string.dl_failed)
        d.noSpace -> stringResource(R.string.dl_no_space_state)
        d.paused -> stringResource(R.string.dl_paused)
        d.state == Download.STATE_QUEUED -> stringResource(R.string.dl_waiting)
        else -> "${d.percent.toInt()} %"
    }
    val actionLabel = when {
        d.done -> stringResource(R.string.dl_play)
        d.paused || d.failed -> stringResource(R.string.dl_resume)
        else -> stringResource(R.string.dl_pause)
    }
    val actionIcon = if (d.done || d.paused || d.failed) "▶" else "❚❚"

    // Sur téléphone, les commandes passent sous les informations. Sur TV/tablette,
    // elles restent à droite pour tirer parti de la largeur disponible.
    if (compact) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (selecting) Modifier.focusCard(shape) { onToggle() } else Modifier)
                .background(if (checked) XColors.SurfaceHigh else XColors.Surface, shape)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (selecting) Text(if (checked) "☑" else "☐", color = XColors.Accent, fontSize = 22.sp)
                Box(Modifier.width(64.dp).size(64.dp, 92.dp).clip(RoundedCornerShape(8.dp)).background(XColors.SurfaceHigh)) {
                    d.poster?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(d.title, color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("$stateLabel · $sizeLabel", color = if (d.failed) XColors.Error else XColors.TextDim, fontSize = 12.sp)
                    if (!d.done) ProgressLine(d.percent / 100f, Modifier.fillMaxWidth())
                }
            }
            if (!selecting) FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ActionLink(actionLabel, icon = actionIcon) {
                    when {
                        d.done -> onPlay()
                        d.paused || d.failed -> Downloads.resume(context, d.id)
                        else -> Downloads.pause(context, d.id)
                    }
                }
                ActionLink(stringResource(R.string.remove), icon = "✕", dim = true) { Downloads.remove(context, d.id) }
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth()
                .then(if (selecting) Modifier.focusCard(shape) { onToggle() } else Modifier)
                .background(if (checked) XColors.SurfaceHigh else XColors.Surface, shape).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (selecting) Text(if (checked) "☑" else "☐", color = XColors.Accent, fontSize = 24.sp)
            Box(Modifier.width(72.dp).size(72.dp, 104.dp).clip(RoundedCornerShape(8.dp)).background(XColors.SurfaceHigh)) {
                d.poster?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(d.title, color = XColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("$stateLabel · $sizeLabel", color = if (d.failed) XColors.Error else XColors.TextDim, fontSize = 13.sp)
                if (!d.done) ProgressLine(d.percent / 100f, Modifier.fillMaxWidth())
            }
            if (!selecting) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionLink(actionLabel, icon = actionIcon) {
                    when {
                        d.done -> onPlay()
                        d.paused || d.failed -> Downloads.resume(context, d.id)
                        else -> Downloads.pause(context, d.id)
                    }
                }
                ActionLink(stringResource(R.string.remove), icon = "✕", dim = true) { Downloads.remove(context, d.id) }
            }
        }
    }
}
