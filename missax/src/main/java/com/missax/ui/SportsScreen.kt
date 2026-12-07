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
import androidx.compose.runtime.produceState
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
        Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextTab(stringResource(R.string.sports_tab_matches, liveCount), tab == SportsTab.MATCHES, fontSize = 17) { select(SportsTab.MATCHES) }
            TextTab(stringResource(R.string.sports_tab_streams), tab == SportsTab.STREAMS, fontSize = 17) { streamsSport = null; select(SportsTab.STREAMS) }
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
    var statusOpen by remember { mutableStateOf(false) }
    var dayOpen by remember { mutableStateOf(false) }
    var sportOpen by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Sports.Match?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }

    // Lien match ↔ diffusions des extensions, calculé en arrière-plan.
    val items = sportItems()
    val links by produceState(emptyMap<String, List<XItem>>(), matches, items) {
        value = withContext(Dispatchers.Default) { matches.associate { it.id to SportsLinks.items(it, items) }.filterValues { it.isNotEmpty() } }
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

    LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            // Date et sport en listes déroulantes, à gauche et à droite (demande du
            // propriétaire), puis le statut : une seule ligne, rien de caché.
            val sportLabel = sportTabs.firstOrNull { it.first == sport }?.second ?: sportTabs.first().second
            Row(verticalAlignment = Alignment.CenterVertically) {
                ControlGrid(listOf(
                    { m -> GridSelect(stringResource(R.string.sports_date), dayLabel(day), m, active = day != 0) { dayOpen = true } },
                    { m -> GridSelect(stringResource(R.string.sports_sport), stringResource(sportLabel), m, active = sport != null) { sportOpen = true } },
                    { m -> GridSelect(stringResource(R.string.sports_status), stringResource(status.label, counts.getValue(status)), m,
                        active = status != Status.ALL) { statusOpen = true } },
                ), Modifier.weight(1f).padding(top = 4.dp))
                IconAction(R.drawable.ic_refresh, stringResource(R.string.sports_refresh), onClick = onRefresh)
            }
        }
        if (featured.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.sports_featured)) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(featured, key = { "f" + it.id }) { m -> MatchCard(m, m.id in links, now, Modifier.width(380.dp)) { picked = m } }
                }
            }
        }
        if (!loaded) item { Message(stringResource(R.string.loading), Modifier.height(160.dp)) }
        else if (shown.isEmpty()) item { Message(stringResource(R.string.sports_none), Modifier.height(160.dp)) }
        if (mine.isNotEmpty()) {
            item { SectionTitle("★ " + stringResource(R.string.sports_mine)) }
            items(mine, key = { "m" + it.id }) { m -> MatchCard(m, m.id in links, now) { picked = m } }
        }
        groups.forEach { (competition, list) ->
            item(key = "c|$competition") {
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    list.first().competitionLogo?.let { AsyncImage(it, null, Modifier.size(24.dp).padding(end = 6.dp)) }
                    Text((if (competition in comps) "★ " else "") + competition, color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
            items(list, key = { it.id }) { m -> MatchCard(m, m.id in links, now) { picked = m } }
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
    if (statusOpen) XDialog({ statusOpen = false }, width = 420.dp) {
        DialogTitle(stringResource(R.string.sports_status))
        Status.entries.forEach { s -> ChoiceRow(stringResource(s.label, counts.getValue(s)), s == status) { status = s; statusOpen = false } }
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

/** Carte de match : équipes (logos, couleurs), score, minute avec point rouge clignotant. */
@Composable
private fun MatchCard(m: Sports.Match, hasStream: Boolean, now: Long, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val live = m.state == Sports.State.LIVE
    // Fond nuancé aux couleurs des deux équipes (comme dans l'ancienne appli) : couleur de
    // l'équipe à domicile à gauche, de l'équipe à l'extérieur à droite, fondues dans la surface.
    val surface = XColors.Surface
    val bg = remember(m.home?.color, m.away?.color, surface) {
        val home = m.home?.color?.let { Color(it) }
        val away = m.away?.color?.let { Color(it) }
        if (home == null && away == null) Brush.horizontalGradient(listOf(surface, surface))
        else Brush.horizontalGradient(listOf(
            (home ?: surface).copy(alpha = 0.38f).compositeOver(surface), surface,
            (away ?: surface).copy(alpha = 0.38f).compositeOver(surface),
        ))
    }
    Row(
        modifier.focusCard(RoundedCornerShape(10.dp), onClick = onClick).background(bg, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(84.dp)) {
            when {
                live -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveDot()
                        Text(stringResource(R.string.badge_live), color = XColors.Live, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 5.dp))
                    }
                    m.clock?.let { Text(it, color = XColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                }
                m.state == Sports.State.FINISHED -> {
                    Text(clock(m.startMs), color = XColors.TextDim, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.sports_finished), color = XColors.TextDim, fontSize = 11.sp)
                }
                else -> {
                    Text(clock(m.startMs), color = XColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    val min = ((m.startMs - now) / 60_000).toInt()
                    if (min in 0..59) Text(stringResource(R.string.sports_in_min, min.coerceAtLeast(1)), color = XColors.TextDim, fontSize = 11.sp)
                }
            }
        }
        if (m.isTeamMatch) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TeamLine(m.home!!)
                TeamLine(m.away!!)
            }
        } else {
            Text(m.title ?: m.competition, color = XColors.Text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (hasStream) Text("📺", fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
        if (SportsReminders.isSet(m)) Text("🔔", fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun LiveDot() {
    val pulse = rememberInfiniteTransition(label = "live")
    val a by pulse.animateFloat(1f, 0.2f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot")
    Box(Modifier.size(8.dp).alpha(if (com.missax.core.Prefs.lightDevice) 1f else a).background(XColors.Live, CircleShape))
}

@Composable
private fun TeamLine(s: Sports.Side) {
    val fav = s.name in SportsFavorites.teams()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(4.dp, 22.dp).background(s.color?.let { Color(it) } ?: XColors.SurfaceHigh))
        Box(Modifier.padding(horizontal = 8.dp).size(24.dp)) { s.logo?.let { AsyncImage(it, null, Modifier.fillMaxSize()) } }
        Text((if (fav) "★ " else "") + s.name, color = XColors.Text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        s.score?.let { Text(it, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black) }
    }
}

private sealed interface Found {
    data class Tv(val ch: Channel) : Found
    data class Ext(val item: XItem) : Found
}

/**
 * « Où regarder » : diffusions reliées au match, chaînes qui détiennent la compétition, puis
 * recherche dans les extensions ; « Regarder » lance la première. Étoiles et rappel.
 */
@Composable
private fun WhereToWatch(m: Sports.Match, linked: List<XItem>, onClose: () -> Unit, onSeeStreams: () -> Unit) {
    val context = LocalContext.current
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val tv by LiveTv.state.collectAsState()
    val unreliable by Channels.unreliable
    val sportChannels = remember(tv.channels) { tv.channels.filter { it.group.contains("Sport", true) } }
    val held = remember(m.id, sportChannels, unreliable) { SportsLinks.channels(m, sportChannels, unreliable) }
    val query = if (m.isTeamMatch) m.home!!.name else m.searchText
    val results by remember(m.id) { Search.search(query) }.collectAsState(Search.Results(pending = 1))
    val searched = remember(results) {
        val all = results.bySource.flatMap { it.second }
        if (m.isTeamMatch) SportsLinks.items(m, all) else all.take(8)
    }
    val found: List<Found> = (linked + searched).distinctBy { it.apiName + it.url }.map { Found.Ext(it) } +
        (held + results.channels.filter { it.url !in unreliable }).distinctBy { it.url }.map { Found.Tv(it) }
    val title = if (m.isTeamMatch) "${m.home!!.name} – ${m.away!!.name}" else (m.title ?: m.competition)
    fun play(f: Found) {
        onClose()
        when (f) {
            is Found.Tv -> playChannel(f.ch, sportChannels.ifEmpty { listOf(f.ch) })
            is Found.Ext -> Play.direct(context, f.item)
        }
    }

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
        if (found.isNotEmpty()) XButton("▶  " + stringResource(R.string.sports_watch)) { play(found.first()) }
        if (results.pending > 0) DialogText(stringResource(R.string.sports_searching), dim = true)
        else if (found.isEmpty()) {
            DialogText(stringResource(R.string.sports_no_stream))
            ActionLink(stringResource(R.string.sports_see_streams), icon = "›", onClick = onSeeStreams)
        }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(found) { i, f ->
                val (label, detail) = when (f) {
                    is Found.Tv -> f.ch.name to stringResource(R.string.sports_channel, f.ch.group)
                    is Found.Ext -> f.item.name to stringResource(R.string.sports_ext, f.item.apiName)
                }
                ChoiceRow(label, false, detail = detail, trailing = stringResource(R.string.source_n_of, i + 1, found.size), radio = false) { play(f) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------- Diffusions

/** Pays d'Afrique : leurs chaînes sportives passent en premier. */
private val AFRICA = setOf(
    "CM", "CI", "SN", "GA", "CG", "CD", "BJ", "TG", "BF", "ML", "NE", "TD", "CF", "GN", "MA", "DZ", "TN", "EG",
    "NG", "GH", "ZA", "KE", "MG", "MR", "CV", "KM", "GQ", "RW", "BI", "ET", "UG", "TZ", "AO", "MZ", "ZM", "ZW", "SD", "LY",
)

/** Rangée d'une tuile : selon ses catégories et son titre. */
private fun streamRow(t: Tile): Int {
    val c = t.categories
    val n = t.item.name.lowercase()
    return when {
        "sports_football" in c -> R.string.sports_row_football
        "sports_basket" in c -> R.string.sports_row_basket
        "sports_combat" in c -> R.string.sports_row_combat
        "sports_motors" in c || Regex("tennis|rugby|atp|wta|top 14|f1|formula|moto").containsMatchIn(n) -> R.string.sports_row_other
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

    // Chaînes sportives : Afrique d'abord, puis par pays ; « Souvent indisponible » à la fin.
    val channels = remember(live.channels, unreliable, q) {
        live.channels.filter { it.group.contains("Sport", true) && (q.isEmpty() || SportsLinks.normalize(it.name).contains(q)) }
            .sortedWith(compareBy({ it.url in unreliable }, { ch -> ch.country?.split(';')?.none { it.uppercase() in AFRICA } ?: true }, { it.country ?: "~" }, { it.name }))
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
                                is Found.Ext -> PosterCard(f.item, horizontal = false) { Play.direct(context, f.item) }
                            }
                        }
                    }
                }
            }
        }
        items(shownRows, key = { it.first }) { (r, list) ->
            RowSection(stringResource(r), list, horizontal = false, onSeeAll = null) { Play.direct(context, it.item) }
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
        modifier.width(150.dp).focusCard(onClick = onClick).background(XColors.Surface).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.Center) {
            var failed by remember(ch.logo) { mutableStateOf(false) }
            if (ch.logo != null && !failed) AsyncImage(ch.logo, null, Modifier.size(110.dp, 56.dp), onError = { failed = true })
            else Text(ch.name.take(3).uppercase(), color = XColors.TextDim, fontSize = 20.sp)
        }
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
