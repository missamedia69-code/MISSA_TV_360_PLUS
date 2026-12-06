package com.missax.ui

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.games.Games
import com.missax.games.NeoGeoActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Univers Jeux (5.12) : affiches des jeux Neo Geo du catalogue ; un jeu se télécharge une
 * fois (moteur, BIOS, jeu, vérifiés par SHA-256) puis se lance hors connexion.
 */
@Composable
fun GamesScreen() {
    val context = LocalContext.current
    var catalogue by remember { mutableStateOf(Games.cachedCatalogue(context)) }
    var open by remember { mutableStateOf<Games.Game?>(null) }
    var tick by remember { mutableIntStateOf(0) } // relit l'état installé après un téléchargement
    LaunchedEffect(Unit) { Games.refreshCatalogue(context)?.let { catalogue = it } }

    val games = catalogue?.games.orEmpty()
    val viewport = LocalConfiguration.current.screenWidthDp
    val minCardWidth = when {
        viewport >= 1200 -> 220.dp
        viewport >= 600 -> 180.dp
        else -> 142.dp
    }
    val sidePadding = if (viewport >= 600) 32.dp else 20.dp
    val gap = if (viewport >= 600) 20.dp else 12.dp
    val first = remember { FocusRequester() }
    LazyVerticalGrid(
        GridCells.Adaptive(minCardWidth),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 20.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.universe_games_title), color = XColors.Text, fontSize = if (viewport >= 600) 28.sp else 25.sp, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(if (isTv(context)) R.string.games_intro_tv else R.string.games_intro),
                    color = XColors.TextDim, fontSize = 14.sp,
                )
            }
        }
        if (games.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(if (catalogue == null) R.string.games_unavailable else R.string.games_empty),
                color = XColors.TextDim, fontSize = 16.sp, modifier = Modifier.padding(top = 24.dp),
            )
        }
        items(games, key = { it.id }) { g ->
            val installed = remember(g.id, tick) { Games.isGameFilePresent(context, g) }
            GameCard(g, installed, if (g == games.first()) Modifier.focusRequester(first) else Modifier) { open = g }
        }
    }
    LaunchedEffect(games.isNotEmpty()) { if (games.isNotEmpty()) runCatching { first.requestFocus() } }

    val g = open
    val c = catalogue
    if (g != null && c != null) GameSheet(c, g, onClose = { open = null; tick++ })
}

@Composable
private fun GameCard(game: Games.Game, installed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.focusCard(shape, onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(shape).background(XColors.SurfaceHigh)) {
            game.coverUrl?.let { AsyncImage(it, game.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (installed) Text(
                "✓", color = XColors.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                    .background(XColors.Accent, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Text(game.title, color = XColors.Text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
    }
}

/** Fiche d'un jeu : jouer, télécharger (avec progression et annulation), retirer. */
@Composable
private fun GameSheet(catalogue: Games.Catalogue, game: Games.Game, onClose: () -> Unit) {
    val context = LocalContext.current
    val compact = LocalConfiguration.current.screenWidthDp < 600
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(Games.isGameInstalled(context, catalogue, game)) }
    var progress by remember { mutableStateOf<Games.Progress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val plan = remember(installed) { Games.planInstall(context, catalogue, game) }
    val engine = catalogue.engineForDevice()
    val bios = catalogue.requiredBios

    fun play() {
        context.startActivity(NeoGeoActivity.intent(context, game))
        onClose()
    }

    TvDialog(onDismissRequest = { job?.cancel(); onClose() }) {
        Row(
            Modifier.fillMaxWidth().heightIn(max = if (compact) 620.dp else 560.dp)
                .background(XColors.Surface, RoundedCornerShape(18.dp))
                .padding(if (compact) 14.dp else 20.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 18.dp),
        ) {
            Box(Modifier.width(if (compact) 96.dp else 150.dp).aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(10.dp)).background(XColors.SurfaceHigh)) {
                game.coverUrl?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(game.title, color = XColors.Text, fontSize = if (compact) 17.sp else 21.sp, fontWeight = FontWeight.Bold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(game.genre, game.author, game.players.takeIf { it.isNotBlank() }?.let { "$it j." } ?: "", "Neo Geo")
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    color = XColors.TextDim, fontSize = if (compact) 11.sp else 13.sp,
                )
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(game.description, color = XColors.Text, fontSize = 14.sp)
                }
                val p = progress
                when {
                    engine == null -> Text(stringResource(R.string.neogeo_unsupported_device), color = XColors.TextDim, fontSize = 14.sp)
                    bios == null -> Text(stringResource(R.string.neogeo_bios_missing), color = XColors.TextDim, fontSize = 14.sp)
                    p != null -> {
                        Text(
                            stringResource(if (p.step == Games.Step.GAME) R.string.games_step_game else R.string.games_step_engine, p.percent),
                            color = XColors.Text, fontSize = 14.sp,
                        )
                        ProgressLine(p.percent / 100f)
                        XButton(stringResource(R.string.games_cancel), primary = false) { job?.cancel(); job = null; progress = null }
                    }
                    else -> FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val label = if (installed) stringResource(R.string.games_play)
                        else stringResource(R.string.games_download, Formatter.formatShortFileSize(context, plan.bytes(game)))
                        val focus = remember { FocusRequester() }
                        XButton("▶  $label", modifier = Modifier.focusRequester(focus)) {
                            if (installed) { play(); return@XButton }
                            job = scope.launch {
                                progress = Games.Progress(0, plan.bytes(game), Games.Step.ENGINE)
                                val ok = runCatching { Games.install(context, catalogue, game) { progress = it } }.isSuccess
                                progress = null
                                job = null
                                installed = Games.isGameInstalled(context, catalogue, game)
                                if (ok && installed) {
                                    Toast.makeText(context, context.getString(R.string.games_ready, game.title), Toast.LENGTH_SHORT).show()
                                    play()
                                } else if (!ok) {
                                    Toast.makeText(context, R.string.games_download_error, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                        if (Games.isGameFilePresent(context, game)) XButton(stringResource(R.string.remove), primary = false) {
                            Games.deleteGame(context, game)
                            installed = false
                            Toast.makeText(context, R.string.games_removed, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                Text(
                    stringResource(R.string.games_size, Formatter.formatShortFileSize(context, game.pkg.bytes)),
                    color = XColors.TextDim, fontSize = 12.sp, textAlign = TextAlign.Start,
                )
            }
        }
    }
}
