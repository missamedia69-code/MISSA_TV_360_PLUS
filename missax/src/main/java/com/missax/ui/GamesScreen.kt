package com.missax.ui

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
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
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun GamesScreen() {
    val context = LocalContext.current
    var catalogue by remember { mutableStateOf(Games.cachedCatalogue(context)) }
    var open by remember { mutableStateOf<Games.Game?>(null) }
    var tick by remember { mutableIntStateOf(0) } // relit l'état installé après un téléchargement
    LaunchedEffect(Unit) { Games.refreshCatalogue(context)?.let { catalogue = it } }

    val games = catalogue?.games.orEmpty()
    val first = remember { FocusRequester() }
    // Tuiles plus petites (demande du propriétaire) : 3 par ligne sur téléphone, 6 à 8 sur TV.
    val compact = isCompact()
    val pad = screenPadding()
    val tv = remember { isTv(context) }
    // TV : le jeu choisi remplit le fond et se présente en haut, comme les films.
    var focused by remember { mutableStateOf<Games.Game?>(null) }
    val shown = focused ?: games.firstOrNull()
    if (tv) {
        LaunchedEffect(shown?.id) {
            kotlinx.coroutines.delay(250)
            Ambient.item = shown?.let { com.missax.core.catalog.XItem(it.title, it.id, "Neo Geo", it.coverUrl, null) }
        }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Ambient.item = null } }
    }
    Column(Modifier.fillMaxSize()) {
    if (tv && shown != null) GameHero(shown, games.size, remember(shown.id, tick) { Games.isGameFilePresent(context, shown) })
    // TV : la ligne choisie se cale en haut de la grille, jamais coupée.
    val normal = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.toPx() }
    val spec = remember(tv, edge) {
        if (!tv) normal else object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - edge
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
    LazyVerticalGrid(
        GridCells.Adaptive(if (compact) 100.dp else 132.dp),
        Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(start = pad, end = pad, top = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 16.dp),
    ) {
        if (!tv || games.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmulatorBanner(games, compact) }
        if (games.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(if (catalogue == null) R.string.games_unavailable else R.string.games_empty),
                color = XColors.TextDim, fontSize = 16.sp, modifier = Modifier.padding(top = 24.dp),
            )
        }
        items(games, key = { it.id }) { g ->
            val installed = remember(g.id, tick) { Games.isGameFilePresent(context, g) }
            GameCard(g, installed, (if (g == games.first()) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.hasFocus) focused = g }) { open = g }
        }
        // TV : la présentation de l'émulateur, après les jeux.
        if (tv && games.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmulatorBanner(games, compact) }
    }
    }
    }
    LaunchedEffect(games.isNotEmpty()) { if (games.isNotEmpty()) runCatching { first.requestFocus() } }

    val g = open
    val c = catalogue
    if (g != null && c != null) GameSheet(c, g, onClose = { open = null; tick++ })
}

/** Le jeu choisi, en haut de l'écran (TV). */
@Composable
private fun GameHero(g: Games.Game, count: Int, installed: Boolean) {
    Column(Modifier.fillMaxWidth(0.62f).height(150.dp).padding(start = screenPadding()), verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.games_emulator_kicker) + "  ·  " + stringResource(R.string.games_count, count), color = XColors.Accent, fontSize = 11.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1)
        Text(g.title, color = XColors.Text, fontSize = if (g.title.length > 26) 22.sp else 30.sp, lineHeight = if (g.title.length > 26) 26.sp else 36.sp,
            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 6.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (installed) InfoChip("✓ " + stringResource(R.string.games_play), accent = true)
            g.genre.takeIf { it.isNotBlank() }?.let { InfoChip(it) }
            g.players.takeIf { it.isNotBlank() }?.let { InfoChip("$it j.") }
        }
        if (g.description.isNotBlank()) Text(g.description, color = Color(0xFFCBD5E1), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GameCard(game: Games.Game, installed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).focusCard(shape, onClick = onClick).background(XColors.SurfaceHigh)) {
            game.coverUrl?.let { AsyncImage(it, game.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (installed) Text(
                "✓", color = XColors.OnAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .background(XColors.Accent, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
        Text(game.title, color = XColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp))
        game.genre.takeIf { it.isNotBlank() }?.let {
            Text(it, color = XColors.TextDim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

/** Fiche d'un jeu : jouer, télécharger (avec progression et annulation), retirer. */
@Composable
private fun GameSheet(catalogue: Games.Catalogue, game: Games.Game, onClose: () -> Unit) {
    val context = LocalContext.current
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

    val compact = isCompact()
    TvDialog(onDismissRequest = { job?.cancel(); onClose() }) {
        // Fiche compacte (demande du propriétaire) : en-tête petite affiche + titre, description
        // courte qui défile, une seule rangée de boutons ; la taille n'est donnée qu'une fois.
        Column(
            Modifier.fillMaxWidth().widthIn(max = 560.dp).heightIn(max = if (compact) 520.dp else 480.dp)
                .background(XColors.Surface, RoundedCornerShape(16.dp)).padding(if (compact) 16.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.width(if (compact) 76.dp else 104.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(8.dp)).background(XColors.SurfaceHigh)) {
                    game.coverUrl?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(game.title, color = XColors.Text, fontSize = if (compact) 17.sp else 19.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(game.genre, game.author, game.players.takeIf { it.isNotBlank() }?.let { "$it j." } ?: "", "Neo Geo")
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        color = XColors.TextDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (installed) stringResource(R.string.games_size, Formatter.formatShortFileSize(context, game.pkg.bytes))
                        else stringResource(R.string.games_download_size, Formatter.formatShortFileSize(context, plan.bytes(game))),
                        color = XColors.TextDim, fontSize = 12.sp,
                    )
                }
            }
            if (game.description.isNotBlank()) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(game.description, color = XColors.Text, fontSize = 13.sp, lineHeight = 18.sp)
            }
            val p = progress
            when {
                engine == null -> Text(stringResource(R.string.neogeo_unsupported_device), color = XColors.TextDim, fontSize = 13.sp)
                bios == null -> Text(stringResource(R.string.neogeo_bios_missing), color = XColors.TextDim, fontSize = 13.sp)
                p != null -> {
                    Text(
                        stringResource(if (p.step == Games.Step.GAME) R.string.games_step_game else R.string.games_step_engine, p.percent),
                        color = XColors.Text, fontSize = 13.sp,
                    )
                    ProgressLine(p.percent / 100f)
                    XButton(stringResource(R.string.games_cancel), primary = false) { job?.cancel(); job = null; progress = null }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val label = if (installed) stringResource(R.string.games_play) else stringResource(R.string.games_get)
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
                    if (Games.isGameFilePresent(context, game)) ActionLink(stringResource(R.string.remove), dim = true) {
                        Games.deleteGame(context, game)
                        installed = false
                        Toast.makeText(context, R.string.games_removed, Toast.LENGTH_SHORT).show()
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    ActionLink(stringResource(R.string.close), dim = true) { job?.cancel(); onClose() }
                }
            }
        }
    }
}

/**
 * Bannière de l'univers Jeux (demande du propriétaire) : présente l'émulateur intégré. Le texte
 * à gauche sur le fond sombre, la photo des consoles portables à droite dans sa propre case
 * (fond blanc de la photo) : rien n'est écrit par-dessus l'image.
 */
@Composable
private fun EmulatorBanner(games: List<Games.Game>, compact: Boolean) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(16.dp)
    val h = if (compact) 150.dp else 190.dp
    Row(
        Modifier.fillMaxWidth().height(h)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF1E1B4B), Color(0xFF4C1D95), Color(0xFF0F172A))), shape)
            .clip(shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).padding(start = 16.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(stringResource(R.string.games_emulator_kicker), color = XColors.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp, maxLines = 1)
            Text(stringResource(R.string.games_emulator_title), color = Color.White, fontSize = if (compact) 16.sp else 20.sp,
                fontWeight = FontWeight.Bold, lineHeight = if (compact) 19.sp else 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(if (isTv(context)) R.string.games_intro_tv else R.string.games_emulator_text),
                color = Color(0xFFCBD5E1), fontSize = if (compact) 11.sp else 13.sp, lineHeight = if (compact) 14.sp else 17.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            if (games.isNotEmpty()) Text(stringResource(R.string.games_count, games.size), color = XColors.Accent, fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        }
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(R.drawable.games_banner_consoles), null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxHeight().aspectRatio(1f).background(Color.White),
        )
    }
}
