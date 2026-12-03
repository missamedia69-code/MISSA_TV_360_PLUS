package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.core.catalog.XItem
import com.missax.core.live.Channel
import com.missax.core.live.LiveTv
import com.missax.core.search.Search
import com.missax.core.sports.Sports
import com.missax.core.universe.Universes
import com.missax.core.universe.XUniverse
import kotlinx.coroutines.delay
import java.util.Calendar

private enum class SportsTab(val label: Int) { SCHEDULE(R.string.sports_schedule), LIVE(R.string.sports_live) }

/** Univers Sports (5.8) : Programme (ESPN) et Directs (extensions + chaînes sport). */
@Composable
fun SportsScreen() {
    var tab by rememberSaveable { mutableStateOf(SportsTab.SCHEDULE) }
    Column(Modifier.fillMaxSize()) {
        LazyRow(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SportsTab.entries) { t -> Pill(stringResource(t.label), t == tab) { tab = t } }
        }
        when (tab) {
            SportsTab.SCHEDULE -> Schedule()
            SportsTab.LIVE -> SportsLive()
        }
    }
}

@Composable
private fun Schedule() {
    var matches by remember { mutableStateOf(Sports.cached()) }
    var loaded by remember { mutableStateOf(matches.isNotEmpty()) }
    var day by rememberSaveable { mutableStateOf(0) }
    var sport by rememberSaveable { mutableStateOf<Sports.Sport?>(null) }
    var picked by remember { mutableStateOf<Sports.Match?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            matches = Sports.load()
            loaded = true
            delay(if (matches.any { it.state == Sports.State.LIVE }) 120_000 else 900_000)
        }
    }
    val shown = remember(matches, day, sport) {
        val start = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, day); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        matches.filter { (sport == null || it.sport == sport) && (it.startMs in start until start + 86_400_000L || (day == 0 && it.state == Sports.State.LIVE)) }
            .sortedWith(compareBy<Sports.Match> { it.state != Sports.State.LIVE }.thenBy { it.competitionRank }.thenBy { it.startMs })
            .groupBy { it.competition }
    }
    LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(-1 to R.string.day_yesterday, 0 to R.string.day_today, 1 to R.string.day_tomorrow, 2 to R.string.day_after)) { (d, l) ->
                    Pill(stringResource(l), d == day) { day = d }
                }
                item { Box(Modifier.width(16.dp)) }
                item { Pill(stringResource(R.string.chip_all), sport == null) { sport = null } }
                items(listOf(Sports.Sport.FOOTBALL to R.string.sport_football, Sports.Sport.BASKET to R.string.sport_basket,
                    Sports.Sport.COMBAT to R.string.sport_combat, Sports.Sport.MOTORS to R.string.sport_f1)) { (s, l) ->
                    Pill(stringResource(l), s == sport) { sport = s }
                }
            }
        }
        if (!loaded) item { Message(stringResource(R.string.loading), Modifier.height(160.dp)) }
        else if (shown.isEmpty()) item { Message(stringResource(R.string.sports_none), Modifier.height(160.dp)) }
        shown.forEach { (competition, list) ->
            item(key = "c|$competition") {
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    list.first().competitionLogo?.let { AsyncImage(it, null, Modifier.size(24.dp).padding(end = 6.dp)) }
                    Text(competition, color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
            items(list, key = { it.id }) { m -> MatchCard(m) { picked = m } }
        }
    }
    picked?.let { MatchSources(it) { picked = null } }
}

@Composable
private fun MatchCard(m: Sports.Match, onClick: () -> Unit) {
    val live = m.state == Sports.State.LIVE
    Row(
        Modifier.fillMaxWidth().focusCard(RoundedCornerShape(10.dp), onClick = onClick)
            .background(XColors.Surface).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(76.dp)) {
            if (live) Badge(m.clock ?: stringResource(R.string.badge_live), XColors.Live)
            else Text(clock(m.startMs), color = if (m.state == Sports.State.FINISHED) XColors.TextDim else XColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            if (m.state == Sports.State.FINISHED) Text(stringResource(R.string.sports_finished), color = XColors.TextDim, fontSize = 11.sp)
        }
        if (m.isTeamMatch) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TeamLine(m.home!!)
                TeamLine(m.away!!)
            }
        } else {
            Text(m.title ?: m.competition, color = XColors.Text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text("▶", color = XColors.TextDim, fontSize = 14.sp)
    }
}

@Composable
private fun TeamLine(s: Sports.Side) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(4.dp, 22.dp).background(s.color?.let { Color(it) } ?: XColors.SurfaceHigh))
        Box(Modifier.padding(horizontal = 8.dp).size(24.dp)) { s.logo?.let { AsyncImage(it, null, Modifier.fillMaxSize()) } }
        Text(s.name, color = XColors.Text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        s.score?.let { Text(it, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black) }
    }
}

private sealed interface Found {
    data class Tv(val ch: Channel) : Found
    data class Ext(val item: XItem) : Found
}

/** Où regarder ce match : chaînes et extensions trouvées (« Source 1 sur N »). */
@Composable
private fun MatchSources(m: Sports.Match, onClose: () -> Unit) {
    val context = LocalContext.current
    val query = if (m.isTeamMatch) m.home!!.name else m.searchText
    val results by remember(m.id) { Search.search(query) }.collectAsState(Search.Results(pending = 1))
    val more by remember(m.id) { if (m.isTeamMatch) Search.search(m.away!!.name) else kotlinx.coroutines.flow.flowOf(Search.Results()) }
        .collectAsState(Search.Results())
    val sportChannels = remember { LiveTv.state.value.channels.filter { it.group.contains("Sport") }.take(12) }
    val found: List<Found> = (results.channels + more.channels + sportChannels).distinctBy { it.url }.map { Found.Tv(it) } +
        (results.bySource + more.bySource).flatMap { it.second }.distinctBy { it.apiName + it.url }.map { Found.Ext(it) }
    TvDialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).background(XColors.Surface, RoundedCornerShape(16.dp)).padding(18.dp)) {
            Text(if (m.isTeamMatch) "${m.home!!.name} – ${m.away!!.name}" else (m.title ?: m.competition),
                color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.sports_where) + if (results.pending > 0) "  " + stringResource(R.string.loading) else "",
                color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(found) { i, f ->
                    val label = when (f) {
                        is Found.Tv -> "📡 ${f.ch.name}"
                        is Found.Ext -> "${f.item.name} · ${f.item.apiName}"
                    }
                    Pill(stringResource(R.string.source_n_of, i + 1, found.size) + "  " + label, false, Modifier.fillMaxWidth()) {
                        onClose()
                        when (f) {
                            is Found.Tv -> playChannel(f.ch, sportChannels.ifEmpty { listOf(f.ch) })
                            is Found.Ext -> Play.open(context, f.item)
                        }
                    }
                }
            }
        }
    }
}

/** Directs : chaînes sport de la liste TV et rangées sport des extensions. */
@Composable
private fun SportsLive() {
    val context = LocalContext.current
    val tv by LiveTv.state.collectAsState()
    val universes by Universes.state.collectAsState()
    val channels = remember(tv.channels) { tv.channels.filter { it.group.contains("Sport") } }
    val rows = universes[XUniverse.SPORTS.id]?.rows.orEmpty()
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        if (channels.isNotEmpty()) item {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(stringResource(R.string.sports_channels, channels.size), color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 24.dp, bottom = 6.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(channels.take(200), key = { it.number }) { ch ->
                        Column(
                            Modifier.width(150.dp).focusCard { playChannel(ch, channels) }.background(XColors.Surface).padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.Center) {
                                if (ch.logo != null) AsyncImage(ch.logo, null, Modifier.size(110.dp, 56.dp))
                                else Text(ch.name.take(3).uppercase(), color = XColors.TextDim, fontSize = 20.sp)
                            }
                            Text(ch.name, color = XColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
        items(rows, key = { it.id }) { row ->
            RowSection(row, onSeeAll = { Nav.open(Screen.Grid(XUniverse.SPORTS, row.id)) }) { Play.open(context, it, row.tiles) }
        }
        if (rows.isEmpty() && channels.isEmpty()) item { Message(stringResource(R.string.loading), Modifier.height(160.dp)) }
    }
}
