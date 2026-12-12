package com.missax.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.catalog.XItem
import com.missax.core.live.Channel
import com.missax.core.live.Channels
import com.missax.core.live.LiveTv
import com.missax.core.player.XPlayer
import com.missax.core.search.Search
import com.missax.core.sports.Sports
import com.missax.core.sports.SportsFavorites
import com.missax.core.sports.SportsLinks
import com.missax.core.sports.SportsReminders
import com.missax.core.universe.Tile
import com.missax.core.universe.Universes
import com.missax.core.universe.XUniverse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private enum class SportsTab { MATCHES, STREAMS }

private enum class Status(val label: Int) {
    ALL(R.string.sports_f_all), LIVE(R.string.sports_f_live), UPCOMING(R.string.sports_f_upcoming),
    STREAMS(R.string.sports_f_streams), FINISHED(R.string.sports_f_finished),
}

private val sportTabs = listOf(
    null to R.string.sports_all_sports, Sports.Sport.FOOTBALL to R.string.sport_football,
    Sports.Sport.BASKET to R.string.sport_basket, Sports.Sport.COMBAT to R.string.sport_combat,
    Sports.Sport.MOTORS to R.string.sport_other,
)

/**
 * Univers Sports (section 18) : deux onglets toujours visibles, « Matchs en direct (N) » et
 * « Toutes les diffusions ». Le dernier onglet choisi est retenu.
 */
@Composable
fun SportsScreen() {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var tab by remember { mutableStateOf(if (Prefs.getString("sports_tab") == SportsTab.STREAMS.name) SportsTab.STREAMS else SportsTab.MATCHES) }
    var streamsSport by remember { mutableStateOf<Sports.Sport?>(null) }
    var matches by remember { mutableStateOf(Sports.cached()) }
    var loaded by remember { mutableStateOf(matches.isNotEmpty()) }
    val scope = rememberCoroutineScope()
    // Scores rafraîchis toutes les 60 s tant que l'écran est affiché (rien en arrière-plan).
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            matches = Sports.load(); loaded = true
            while (true) {
                delay(60_000)
                matches = Sports.refreshToday()
            }
        }
    }
    fun select(t: SportsTab) { tab = t; Prefs.putString("sports_tab", t.name) }
    val liveCount = matches.count { it.state == Sports.State.LIVE }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = (screenPadding() - 10.dp).coerceAtLeast(6.dp), vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextTab(stringResource(R.string.sports_tab_matches, liveCount), tab == SportsTab.MATCHES, fontSize = if (isCompact()) 15 else 17) { select(SportsTab.MATCHES) }
            TextTab(stringResource(R.string.sports_tab_streams), tab == SportsTab.STREAMS, fontSize = if (isCompact()) 15 else 17) { streamsSport = null; select(SportsTab.STREAMS) }
        }
        when (tab) {
            SportsTab.MATCHES -> Matches(
                matches, loaded,
                onRefresh = { scope.launch { matches = Sports.load(force = true) } },
                onSeeStreams = { s -> streamsSport = s; select(SportsTab.STREAMS) },
            )
            SportsTab.STREAMS -> Streams(streamsSport) { streamsSport = null }
        }
    }
}

/** Titres des extensions classés Sports et TV Direct (pour relier les matchs à leurs diffusions). */
@Composable
private fun sportItems(): List<XItem> {
    val universes by Universes.state.collectAsState()
    return remember(universes) {
        listOf(XUniverse.SPORTS.id, XUniverse.LIVE.id).flatMap { universes[it]?.tiles.orEmpty() }
            .flatMap { it.sources.ifEmpty { listOf(it.item) } }.distinctBy { it.apiName + it.url }
    }
}

// ---------------------------------------------------------------------------------- Matchs

@Composable
private fun Matches(matches: List<Sports.Match>, loaded: Boolean, onRefresh: () -> Unit, onSeeStreams: (Sports.Sport?) -> Unit) {
    var day by rememberSaveable { mutableStateOf(0) }
    var sport by rememberSaveable { mutableStateOf<Sports.Sport?>(null) }
    var status by rememberSaveable { mutableStateOf(Status.ALL) }
    var dayOpen by remember { mutableStateOf(false) }
    var sportOpen by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Sports.Match?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }

    // Lien match ↔ diffusions des extensions, calculé en arrière-plan.
    // Les liens précédents restent affichés pendant le recalcul : remis à vide à chaque
    // rafraîchissement des scores (60 s), un clic tombait sur « aucune diffusion » et sur des
    // chaînes au hasard au lieu du direct du match.
    val items = sportItems()
    var links by remember { mutableStateOf(emptyMap<String, List<XItem>>()) }
    LaunchedEffect(matches, items) {
        val fresh = withContext(Dispatchers.Default) {
            val index = SportsLinks.index(items)
            // S'arrête dès qu'on quitte la rubrique ou que les listes changent.
            matches.associate { ensureActive(); it.id to SportsLinks.linked(it, index) }.filterValues { it.isNotEmpty() }
        }
        // Catalogue pas encore relu (liste vide) : on garde ce qu'on avait.
        if (items.isNotEmpty() || links.isEmpty()) links = fresh
    }
    val teams = SportsFavorites.teams()
    val comps = SportsFavorites.competitions()

    val ofDay = remember(matches, day, sport) {
        val start = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, day); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        matches.filter { (sport == null || it.sport == sport) && (it.startMs in start until start + 86_400_000L || (day == 0 && it.state == Sports.State.LIVE)) }
    }
    val counts = mapOf(
        Status.ALL to ofDay.size,
        Status.LIVE to ofDay.count { it.state == Sports.State.LIVE },
        Status.UPCOMING to ofDay.count { it.state == Sports.State.UPCOMING },
        Status.STREAMS to ofDay.count { it.id in links },
        Status.FINISHED to ofDay.count { it.state == Sports.State.FINISHED },
    )
    val shown = remember(ofDay, status, links, teams, comps) {
        ofDay.filter {
            when (status) {
                Status.ALL -> true
                Status.LIVE -> it.state == Sports.State.LIVE
                Status.UPCOMING -> it.state == Sports.State.UPCOMING
                Status.STREAMS -> it.id in links
                Status.FINISHED -> it.state == Sports.State.FINISHED
            }
        }.sortedWith(compareBy<Sports.Match> { it.state.ordinal.let { o -> if (o == Sports.State.LIVE.ordinal) 0 else if (o == Sports.State.UPCOMING.ordinal) 1 else 2 } }
            .thenBy { it.startMs })
    }
    val mine = shown.filter { SportsFavorites.isFavorite(it) }
    val groups = remember(shown, comps) {
        shown.groupBy { it.competition }.toList()
            .sortedWith(compareBy({ it.first !in comps }, { it.second.first().competitionRank }))
    }
    val featured = if (day == 0) matches.filter { it.state == Sports.State.LIVE && (sport == null || it.sport == sport) }
        .sortedWith(compareBy({ !SportsFavorites.isFavorite(it) }, { it.competitionRank })).take(8) else emptyList()

    val compact = isCompact()
    val columns = if (compact) 1 else if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 1100) 3 else 2
    val side = screenPadding()
    LazyColumn(contentPadding = PaddingValues(start = side, end = side, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            // Le statut en pastilles, toujours visibles ; la date et le sport en listes à côté.
            val sportLabel = sportTabs.firstOrNull { it.first == sport }?.second ?: sportTabs.first().second
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically) {
                listOf(Status.ALL, Status.LIVE, Status.UPCOMING, Status.FINISHED, Status.STREAMS).forEach { st ->
                    ChoiceChip(stringResource(st.label, counts.getValue(st)), st == status) { status = st }
                }
                SelectLink(stringResource(R.string.sports_date), dayLabel(day), active = day != 0) { dayOpen = true }
                SelectLink(stringResource(R.string.sports_sport), stringResource(sportLabel), active = sport != null) { sportOpen = true }
                IconAction(R.drawable.ic_refresh, stringResource(R.string.sports_refresh), onClick = onRefresh)
            }
        }
        if (featured.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.sports_featured)) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(featured, key = { "f" + it.id }) { m -> MatchCard(m, m.id in links, now, big = true, Modifier.width(if (compact) 300.dp else 340.dp)) { picked = m } }
                }
            }
        }
        if (!loaded) item { Message(stringResource(R.string.loading), Modifier.height(160.dp)) }
        else if (shown.isEmpty()) item { Message(stringResource(R.string.sports_none), Modifier.height(160.dp)) }
        if (mine.isNotEmpty()) {
            item { SectionTitle("★ " + stringResource(R.string.sports_mine)) }
            matchLines(mine, columns, "m", links, now) { picked = it }
        }
        groups.forEach { (competition, list) ->
            item(key = "c|$competition") {
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    list.first().competitionLogo?.let { AsyncImage(it, null, Modifier.size(24.dp).padding(end = 6.dp)) }
                    Text((if (competition in comps) "★ " else "") + competition, color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
            matchLines(list, columns, "", links, now) { picked = it }
        }
    }

    if (dayOpen) XDialog({ dayOpen = false }, width = 420.dp) {
        DialogTitle(stringResource(R.string.sports_date))
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            (-1..6).forEach { d -> ChoiceRow(dayLabel(d), d == day) { day = d; dayOpen = false } }
        }
    }
    if (sportOpen) XDialog({ sportOpen = false }, width = 420.dp) {
        DialogTitle(stringResource(R.string.sports_sport))
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            sportTabs.forEach { (s, l) -> ChoiceRow(stringResource(l), s == sport) { sport = s; sportOpen = false } }
        }
    }
    picked?.let { m ->
        WhereToWatch(matches.firstOrNull { it.id == m.id } ?: m, links[m.id].orEmpty(), onClose = { picked = null }) {
            picked = null; onSeeStreams(m.sport)
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))

@Composable
private fun dayLabel(d: Int): String = when (d) {
    -1 -> stringResource(R.string.day_yesterday)
    0 -> stringResource(R.string.day_today)
    1 -> stringResource(R.string.day_tomorrow)
    else -> {
        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, d) }
        SimpleDateFormat("EEE d", Locale.getDefault()).format(c.time).replaceFirstChar { it.uppercase() }
    }
}

/** Les matchs d'un groupe, en une à trois colonnes selon l'écran. */
private fun androidx.compose.foundation.lazy.LazyListScope.matchLines(
    list: List<Sports.Match>, columns: Int, prefix: String, links: Map<String, List<XItem>>, now: Long, onPick: (Sports.Match) -> Unit,
) = items(list.chunked(columns), key = { prefix + it.first().id }) { line ->
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        line.forEach { m -> MatchCard(m, m.id in links, now, big = false, Modifier.weight(1f)) { onPick(m) } }
        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
    }
}

/**
 * Carte de match façon tableau d'affichage : les deux logos face à face, le score (ou l'heure) en
 * grand au milieu, fond aux couleurs des deux équipes. [big] : match en direct mis en avant.
 */
@Composable
private fun MatchCard(m: Sports.Match, hasStream: Boolean, now: Long, big: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val live = m.state == Sports.State.LIVE
    val surface = XColors.Surface
    val bg = remember(m.home?.color, m.away?.color, surface, big) {
        val home = m.home?.color?.let { Color(it) }
        val away = m.away?.color?.let { Color(it) }
        val a = if (big) 0.75f else 0.42f
        if (home == null && away == null) Brush.horizontalGradient(listOf(surface, XColors.SurfaceHigh))
        else Brush.horizontalGradient(0f to (home ?: surface).copy(alpha = a).compositeOver(surface), 0.5f to surface,
            1f to (away ?: surface).copy(alpha = a).compositeOver(surface))
    }
    val shape = RoundedCornerShape(if (big) 20.dp else 14.dp)
    Column(
        modifier.focusCard(shape, onClick = onClick).background(bg).padding(horizontal = if (big) 18.dp else 14.dp, vertical = if (big) 14.dp else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Ligne du haut : direct et minute, ou l'état ; compétition ; diffusion et rappel.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (live) Row(Modifier.background(XColors.Live, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveDot(Color.White)
                Text(listOfNotNull(stringResource(R.string.badge_live), m.clock).joinToString("  "), color = Color.White, fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 5.dp))
            } else {
                val min = ((m.startMs - now) / 60_000).toInt()
                val text = if (m.state == Sports.State.FINISHED) stringResource(R.string.sports_finished)
                else if (min in 0..59) stringResource(R.string.sports_in_min, min.coerceAtLeast(1)) else ""
                if (text.isNotEmpty()) Text(text, color = if (m.state == Sports.State.FINISHED) XColors.TextDim else XColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(if (big) m.competition else "", color = Color(0xFFCBD5E1), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f).padding(start = 8.dp))
            if (hasStream) Text("📺", fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
            if (SportsReminders.isSet(m)) Text("🔔", fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
        if (m.isTeamMatch) Row(Modifier.fillMaxWidth().padding(top = if (big) 10.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TeamSide(m.home!!, big, Modifier.weight(1f))
            val score = m.home.score != null && m.away?.score != null && m.state != Sports.State.UPCOMING
            Text(
                if (score) "${m.home.score} - ${m.away?.score}" else clock(m.startMs),
                color = if (score) Color.White else XColors.Accent, fontSize = if (big) 32.sp else if (score) 24.sp else 20.sp,
                fontWeight = FontWeight.Black, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp),
            )
            TeamSide(m.away!!, big, Modifier.weight(1f))
        } else Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(clock(m.startMs), color = if (m.state == Sports.State.UPCOMING) XColors.Accent else XColors.TextDim, fontSize = 18.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.padding(end = 12.dp))
            Text(m.title ?: m.competition, color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LiveDot(color: Color = XColors.Live) {
    val still = com.missax.core.Prefs.lightDevice
    val a = if (still) null else rememberInfiniteTransition(label = "live").animateFloat(1f, 0.2f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot")
    Box(Modifier.size(7.dp).graphicsLayer { alpha = a?.value ?: 1f }.background(color, CircleShape))
}

/** Une équipe : logo (ou initiales sur sa couleur) et nom dessous. */
@Composable
private fun TeamSide(s: Sports.Side, big: Boolean, modifier: Modifier) {
    val fav = s.name in SportsFavorites.teams()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(if (big) 56.dp else 38.dp), contentAlignment = Alignment.Center) {
            var failed by remember(s.logo) { mutableStateOf(false) }
            if (s.logo != null && !failed) AsyncImage(s.logo, null, Modifier.fillMaxSize(), onError = { failed = true })
            else Box(Modifier.fillMaxSize().background(s.color?.let { Color(it) } ?: XColors.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                Text(s.shortName.take(3).uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text((if (fav) "★ " else "") + s.name, color = XColors.Text, fontSize = if (big) 14.sp else 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
    }
}

private sealed interface Found {
    data class Tv(val ch: Channel) : Found
    data class Ext(val item: XItem) : Found
}

/**
 * « Où regarder » : d'abord les diffusions de CE match (titres d'extensions qui citent les deux
 * équipes, ou l'épreuve) ; « Regarder » les essaie dans l'ordre jusqu'à la première qui marche.
 * Les chaînes qui détiennent habituellement la compétition viennent à part, annoncées comme
 * « sans garantie » : elles ne sont jamais lancées à la place du match. Étoiles et rappel.
 */
@Composable
private fun WhereToWatch(m: Sports.Match, linked: List<XItem>, onClose: () -> Unit, onSeeStreams: () -> Unit) {
    val context = LocalContext.current
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val tv by LiveTv.state.collectAsState()
    val unreliable by Channels.unreliable
    val sportChannels = remember(tv.channels) { tv.channels.filter { it.group.contains("Sport", true) } }
    val held = remember(m.id, sportChannels, unreliable) {
        SportsLinks.channels(m, sportChannels, unreliable).filter { it.url !in unreliable }.distinctBy { it.url }
    }
    val query = if (m.isTeamMatch) m.home!!.name else m.searchText
    val results by remember(m.id) { Search.search(query) }.collectAsState(Search.Results(pending = 1))
    // Résultats de recherche : seulement ceux qui citent ce match (jamais « les 8 premiers »).
    val searched = remember(results, m.id) { SportsLinks.items(m, results.bySource.flatMap { it.second }) }
    val streams = remember(linked, searched) { (linked + searched).distinctBy { it.apiName + it.url } }
    val title = if (m.isTeamMatch) "${m.home!!.name} – ${m.away!!.name}" else (m.title ?: m.competition)
    val finished = m.state == Sports.State.FINISHED

    XDialog(onClose, width = 760.dp) {
        DialogTitle(title)
        Text(
            listOfNotNull(m.competition, if (m.state == Sports.State.LIVE) m.clock else clock(m.startMs),
                m.home?.score?.let { "${it} – ${m.away?.score.orEmpty()}" }).joinToString(" · "),
            color = XColors.TextDim, fontSize = 14.sp,
        )
        FlowRow {
            m.home?.let { h -> ActionLink((if (h.name in SportsFavorites.teams()) "★ " else "☆ ") + h.name, dim = true) { SportsFavorites.toggleTeam(h.name) } }
            m.away?.let { a -> ActionLink((if (a.name in SportsFavorites.teams()) "★ " else "☆ ") + a.name, dim = true) { SportsFavorites.toggleTeam(a.name) } }
            ActionLink((if (m.competition in SportsFavorites.competitions()) "★ " else "☆ ") + m.competition, dim = true) {
                SportsFavorites.toggleCompetition(m.competition)
            }
            if (m.state == Sports.State.UPCOMING) {
                ActionLink(stringResource(if (SportsReminders.isSet(m)) R.string.sports_reminded else R.string.sports_remind), icon = "🔔") {
                    // Android 13+ : sans cette autorisation, la notification serait ignorée.
                    if (!SportsReminders.isSet(m) && Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    SportsReminders.toggle(context, m, title)
                }
            }
        }
        if (streams.isNotEmpty()) XButton("▶  " + stringResource(R.string.sports_watch)) {
            onClose(); Play.firstWorking(context, streams, title)
        }
        if (results.pending > 0) DialogText(stringResource(R.string.sports_searching), dim = true)
        else if (streams.isEmpty()) {
            DialogText(stringResource(if (finished) R.string.sports_no_replay else R.string.sports_no_stream))
            ActionLink(stringResource(R.string.sports_see_streams), icon = "›", onClick = onSeeStreams)
        }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (streams.isNotEmpty()) item {
                Text(stringResource(R.string.sports_match_streams, streams.size), color = XColors.Text, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
            }
            itemsIndexed(streams, key = { _, it -> "e" + it.apiName + it.url }) { i, item ->
                // Choisie à la main : celle-ci d'abord, les suivantes en secours.
                ChoiceRow(item.name, false, detail = stringResource(R.string.sports_ext, item.apiName),
                    trailing = stringResource(R.string.source_n_of, i + 1, streams.size), radio = false) {
                    onClose(); Play.firstWorking(context, listOf(item) + streams.drop(i + 1), title)
                }
            }
            if (held.isNotEmpty() && !finished) {
                item {
                    Text(stringResource(R.string.sports_maybe_channels, m.competition), color = XColors.Text, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                    Text(stringResource(R.string.sports_maybe_channels_hint), color = XColors.TextDim, fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 2.dp))
                }
                items(held, key = { "c" + it.url }) { ch ->
                    ChoiceRow(ch.name, false, detail = stringResource(R.string.sports_channel, ch.group), radio = false) {
                        onClose(); playChannel(ch, sportChannels.ifEmpty { listOf(ch) })
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------- Diffusions

private val otherSports = Regex("tennis|rugby|atp|wta|top 14|f1|formula|moto")

/** Rangée d'une tuile : selon ses catégories et son titre. */
private fun streamRow(t: Tile): Int {
    val c = t.categories
    val n = t.item.name.lowercase()
    return when {
        "sports_football" in c -> R.string.sports_row_football
        "sports_basket" in c -> R.string.sports_row_basket
        "sports_combat" in c -> R.string.sports_row_combat
        "sports_motors" in c || otherSports.containsMatchIn(n) -> R.string.sports_row_other
        t.item.live -> R.string.sports_row_events
        else -> R.string.sports_row_replays
    }
}

private val rowSport = mapOf(
    Sports.Sport.FOOTBALL to R.string.sports_row_football, Sports.Sport.BASKET to R.string.sports_row_basket,
    Sports.Sport.COMBAT to R.string.sports_row_combat, Sports.Sport.MOTORS to R.string.sports_row_other,
)

@Composable
private fun Streams(sportFilter: Sports.Sport?, onClearSport: () -> Unit) {
    val context = LocalContext.current
    val tv = remember { isTv(context) }
    val live by LiveTv.state.collectAsState()
    val universes by Universes.state.collectAsState()
    val unreliable by Channels.unreliable
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var sourceOpen by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf<Channel?>(null) }
    val content = universes[XUniverse.SPORTS.id]
    val q = SportsLinks.normalize(query)

    // Chaînes sportives : pays francophones d'abord, puis par pays ; « Souvent indisponible » à la fin.
    val channels = remember(live.channels, unreliable, q) {
        live.channels.filter { it.group.contains("Sport", true) && (q.isEmpty() || SportsLinks.normalize(it.name).contains(q)) }
            .sortedWith(compareBy({ it.url in unreliable }, { ch -> LiveTv.frenchRank(ch.country) }, { it.country ?: "~" }, { it.name }))
    }
    val tiles = remember(content, source, q) {
        content?.tiles.orEmpty().filter { t ->
            (source == null || t.sources.any { it.apiName == source } || t.item.apiName == source) &&
                (q.isEmpty() || SportsLinks.normalize(t.item.name).contains(q))
        }
    }
    val rows = remember(tiles) { tiles.groupBy(::streamRow) }
    val order = listOf(R.string.sports_row_football, R.string.sports_row_basket, R.string.sports_row_combat, R.string.sports_row_other,
        R.string.sports_row_events, R.string.sports_row_replays)
    val shownRows = order.filter { r -> sportFilter == null || rowSport[sportFilter] == r }.mapNotNull { r -> rows[r]?.let { r to it } }
    val liveNow = remember(tiles, channels) {
        tiles.filter { it.item.live }.map { Found.Ext(it.item) } + channels.filter { it.url !in unreliable }.take(30).map { Found.Tv(it) }
    }

    // Aperçu (TV) : la chaîne focalisée se lance sans le son après 1 s ; OK = plein écran.
    if (tv) LaunchedEffect(focused) {
        val ch = focused ?: return@LaunchedEffect
        delay(1_000)
        if (XPlayer.state.value.audio == null && (LiveZap.current?.url != ch.url || !LiveZap.previewing)) LiveZap.tune(ch, preview = true)
    }
    DisposableEffect(Unit) { onDispose { if (Nav.current !is Screen.Player) LiveZap.stopPreview() } }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InputField(query, { query = it }, stringResource(R.string.sports_search_hint), Modifier.weight(1f), search = true)
                sportFilter?.let { s -> ActiveFilter(stringResource(rowSport.getValue(s)), onRemove = onClearSport) }
                SelectLink(stringResource(R.string.sports_source), source ?: stringResource(R.string.sports_all_sources)) { sourceOpen = true }
            }
        }
        if (liveNow.isNotEmpty()) item {
            Column(Modifier.padding(vertical = 6.dp)) {
                Row(Modifier.padding(start = 24.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LiveDot()
                    Text(stringResource(R.string.sports_live_now), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 8.dp))
                }
                Row(Modifier.padding(start = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (tv) StreamPreview(Modifier.width(300.dp).padding(end = 12.dp))
                    LazyRow(contentPadding = PaddingValues(end = 24.dp, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(liveNow, key = { f -> if (f is Found.Tv) "c" + f.ch.url else "e" + (f as Found.Ext).item.let { it.apiName + it.url } }) { f ->
                            when (f) {
                                is Found.Tv -> ChannelCard(f.ch, false, Modifier.onFocusChanged { if (it.isFocused) focused = f.ch }) { playChannel(f.ch, channels) }
                                is Found.Ext -> PosterCard(f.item, horizontal = false) { Play.firstWorking(context, listOf(f.item)) }
                            }
                        }
                    }
                }
            }
        }
        items(shownRows, key = { it.first }) { (r, list) ->
            // Une tuile peut réunir plusieurs extensions pour le même titre : la sienne d'abord, les autres en secours.
            RowSection(stringResource(r), list, horizontal = false, onSeeAll = null) { t ->
                Play.firstWorking(context, listOf(t.item) + t.sources.filter { it.apiName != t.item.apiName || it.url != t.item.url })
            }
        }
        if (channels.isNotEmpty()) item {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(stringResource(R.string.sports_row_channels, channels.size), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 24.dp, bottom = 6.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(channels.take(300), key = { it.url }) { ch ->
                        ChannelCard(ch, ch.url in unreliable, Modifier.onFocusChanged { if (it.isFocused) focused = ch }) { playChannel(ch, channels) }
                    }
                }
            }
        }
        if (content == null && live.channels.isEmpty()) item { Message(stringResource(R.string.loading), Modifier.height(160.dp)) }
    }

    if (sourceOpen) XDialog({ sourceOpen = false }, width = 460.dp) {
        DialogTitle(stringResource(R.string.sports_source))
        LazyColumn(Modifier.weight(1f, fill = false)) {
            item { ChoiceRow(stringResource(R.string.sports_all_sources), source == null) { source = null; sourceOpen = false } }
            items(content?.sources.orEmpty().toList().sortedByDescending { it.second }) { (s, n) ->
                ChoiceRow(s, s == source, trailing = n.toString()) { source = s; sourceOpen = false }
            }
        }
    }
}

/** Chaîne sportive : logo ou initiales, nom, « Souvent indisponible ». */
@Composable
private fun ChannelCard(ch: Channel, unreliable: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.width(150.dp).focusCard(RoundedCornerShape(14.dp), onClick = onClick).background(XColors.Surface).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ChannelLogo(ch, Modifier.fillMaxWidth().height(64.dp), padding = 8.dp)
        Text(ch.name, color = XColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (unreliable) Text(stringResource(R.string.tv_unreliable), color = XColors.Error, fontSize = 11.sp, maxLines = 1)
    }
}

/** Petit aperçu vidéo de la chaîne focalisée (TV). */
@OptIn(UnstableApi::class)
@Composable
private fun StreamPreview(modifier: Modifier) {
    val context = LocalContext.current
    Box(modifier.aspectRatio(16f / 9f).background(XColors.Surface, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    player = XPlayer.player(context)
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        if (LiveZap.current == null || !LiveZap.previewing) Text(stringResource(R.string.tv_preview_hint), color = XColors.TextDim, fontSize = 12.sp,
            modifier = Modifier.padding(10.dp))
    }
}
