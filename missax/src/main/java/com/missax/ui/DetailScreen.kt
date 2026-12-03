package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.missax.R
import com.missax.core.catalog.XItem
import com.missax.core.player.Links
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private sealed interface DetailState {
    data object Loading : DetailState
    data object Failed : DetailState
    data class Ready(val api: MainAPI, val data: LoadResponse) : DetailState
}

@Composable
fun DetailScreen(item: XItem) {
    var state by remember(item) { mutableStateOf<DetailState>(DetailState.Loading) }
    val context = LocalContext.current.applicationContext

    LaunchedEffect(item) {
        val api = APIHolder.getApiFromNameNull(item.apiName)
        val data = api?.let {
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(30_000) { runCatching { it.load(item.url) }.getOrNull() }
            }
        }
        state = if (api != null && data != null) DetailState.Ready(api, data) else DetailState.Failed
    }

    fun play(api: MainAPI, dataUrl: String, title: String) {
        Links.loadAndPlay(context, api, dataUrl, title)
        Nav.open(Screen.Player())
    }

    when (val s = state) {
        DetailState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        DetailState.Failed -> Message(stringResource(R.string.load_failed))
        is DetailState.Ready -> DetailContent(s.api, s.data, item) { dataUrl, title -> play(s.api, dataUrl, title) }
    }
}

@Composable
private fun DetailContent(
    api: MainAPI,
    data: LoadResponse,
    item: XItem,
    onPlay: (dataUrl: String, title: String) -> Unit,
) {
    val episodes: List<Episode> = remember(data) {
        when (data) {
            is TvSeriesLoadResponse -> data.episodes
            is AnimeLoadResponse -> data.episodes.values.maxByOrNull { it.size }.orEmpty()
            else -> emptyList()
        }
    }
    // « Lecture » : le tout premier épisode, même si l'extension les donne dans le désordre.
    val firstEpisode = remember(episodes) { episodes.minWithOrNull(compareBy({ it.season ?: 1 }, { it.episode ?: 0 })) }
    val seasons = remember(episodes) { episodes.groupBy { it.season ?: 1 }.toSortedMap() }
    var season by remember(seasons) { mutableStateOf(seasons.keys.firstOrNull() ?: 1) }

    Box(Modifier.fillMaxSize()) {
        val backdrop = data.backgroundPosterUrl ?: data.posterUrl ?: item.poster
        if (backdrop != null) {
            AsyncImage(
                backdrop, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.18f),
            )
        }
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(24.dp)) {
            item {
                Row {
                    AsyncImage(
                        data.posterUrl ?: item.poster, data.name, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(170.dp).aspectRatio(2f / 3f).background(XColors.Surface),
                    )
                    Spacer(Modifier.width(24.dp))
                    Column(Modifier.fillMaxWidth()) {
                        Text(data.name, color = XColors.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        val meta = listOfNotNull(
                            data.year?.toString(),
                            data.duration?.let { "$it min" },
                            data.tags?.take(4)?.joinToString(" · "),
                            api.name,
                        ).joinToString("   ")
                        Text(meta, color = XColors.TextDim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                        data.plot?.let {
                            Text(it, color = XColors.Text, fontSize = 15.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(16.dp))
                        val playData = when (data) {
                            is MovieLoadResponse -> data.dataUrl
                            is LiveStreamLoadResponse -> data.dataUrl
                            else -> firstEpisode?.data
                        }
                        if (playData != null) {
                            // La télécommande arrive directement sur « Lecture ».
                            val playFocus = remember { FocusRequester() }
                            LaunchedEffect(playFocus) { runCatching { playFocus.requestFocus() } }
                            Pill("▶  " + stringResource(R.string.play), true, Modifier.focusRequester(playFocus)) {
                                val first = firstEpisode
                                onPlay(playData, if (first != null) episodeTitle(data.name, first) else data.name)
                            }
                        }
                    }
                }
            }
            if (episodes.isNotEmpty()) {
                if (seasons.size > 1) item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 24.dp),
                    ) {
                        items(seasons.keys.toList()) { n ->
                            Pill(stringResource(R.string.season, n), n == season) { season = n }
                        }
                    }
                }
                item {
                    Text(
                        stringResource(R.string.episodes), color = XColors.Text, fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
                    )
                }
                items(seasons[season].orEmpty(), key = { it.data }) { ep ->
                    EpisodeItem(ep) { onPlay(ep.data, episodeTitle(data.name, ep)) }
                }
            }
            data.recommendations?.takeIf { it.isNotEmpty() }?.let { recs ->
                item {
                    Text(
                        stringResource(R.string.recommendations), color = XColors.Text, fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(recs.map { XItem.from(it) }, key = { it.url }) { rec ->
                            PosterCard(rec, false) { Nav.open(Screen.Detail(rec)) }
                        }
                    }
                }
            }
        }
    }
}

private fun episodeTitle(show: String, ep: Episode): String {
    val number = listOfNotNull(ep.season?.let { "S$it" }, ep.episode?.let { "E$it" }).joinToString("")
    return listOf(show, number, ep.name.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
private fun EpisodeItem(ep: Episode, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .focusCard(shape, onClick = onClick)
            .background(XColors.Surface, shape)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            ep.episode?.toString() ?: "•", color = XColors.Accent, fontSize = 18.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.width(44.dp),
        )
        Column {
            Text(
                ep.name ?: stringResource(R.string.episode_n, ep.episode ?: 0),
                color = XColors.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            ep.description?.let {
                Text(it, color = XColors.TextDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
