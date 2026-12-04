package com.missax.ui

import android.content.pm.PackageManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.XApp
import com.missax.core.catalog.XItem
import com.missax.core.live.Channel
import com.missax.core.live.Channels
import com.missax.core.live.Epg
import com.missax.core.live.LiveTv
import com.missax.core.player.Links.toSource
import com.missax.core.player.XPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.Locale

/** Ouvre le lecteur sur [channel] ; [list] sert au zapping (chaîne suivante / précédente). */
fun playChannel(channel: Channel, list: List<Channel>) {
    LiveZap.setList(list)
    Nav.open(Screen.Player(zap = list))
    // L'aperçu joue déjà cette chaîne : on rend le son au lieu de la relancer.
    if (LiveZap.previewing && LiveZap.current?.url == channel.url && !XPlayer.state.value.failed) {
        LiveZap.unmute()
        Channels.watched(channel)
    } else LiveZap.tune(channel)
}

/** Chaîne en cours et liste de zapping. */
object LiveZap {
    var list: List<Channel> = emptyList()
        private set
    var current by mutableStateOf<Channel?>(null)
        private set
    /** Aperçu sans le son (TV, chaîne focalisée). */
    var previewing = false
        private set
    lateinit var appContext: android.content.Context
    private var reported = true
    private var hooked = false
    /** Début du dernier zap (mesure « zap < 2 s », docs/PERF_MESURES.md). */
    private var tunedAt = 0L

    fun setList(channels: List<Channel>) { list = channels }

    fun tune(channel: Channel, preview: Boolean = false) {
        hook()
        current = channel
        previewing = preview
        reported = false
        tunedAt = android.os.SystemClock.elapsedRealtime()
        XPlayer.play(appContext, channel.name, listOf(channel.toSource()))
        XPlayer.player(appContext).volume = if (preview) 0f else 1f
        if (!preview) Channels.watched(channel)
    }

    fun unmute() {
        previewing = false
        XPlayer.player(appContext).volume = 1f
    }

    fun stopPreview() {
        if (!previewing) return
        previewing = false
        XPlayer.stop()
        XPlayer.player(appContext).volume = 1f
    }

    /** « Souvent indisponible » : chaque essai compte une réussite ou un échec. */
    private fun hook() {
        if (hooked) return
        hooked = true
        XPlayer.player(appContext).addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (tunedAt == 0L) return
                // Nom de la chaîne seulement : jamais d'adresse de flux dans le journal.
                android.util.Log.i("MissaXZap", "${current?.name} : ${android.os.SystemClock.elapsedRealtime() - tunedAt} ms")
                tunedAt = 0L
            }

            override fun onPlaybackStateChanged(state: Int) {
                val ch = current ?: return
                if (state == Player.STATE_READY && !reported && XPlayer.state.value.title == ch.name) {
                    reported = true
                    Channels.result(ch, true)
                }
            }
        })
        XApp.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            XPlayer.state.collect { s ->
                val ch = current
                if (s.failed && !reported && ch != null && s.title == ch.name) {
                    reported = true
                    Channels.result(ch, false)
                }
            }
        }
    }

    /** +1 : chaîne suivante, -1 : précédente (en boucle). */
    fun step(delta: Int) {
        val l = list.ifEmpty { return }
        val i = l.indexOfFirst { it.number == current?.number }.coerceAtLeast(0)
        tune(l[(i + delta).mod(l.size)])
    }

    /** Saut direct au numéro de chaîne tapé sur la télécommande. */
    fun jump(number: Int): Boolean {
        val ch = LiveTv.state.value.channels.getOrNull(number - 1) ?: return false
        tune(ch)
        return true
    }
}

private enum class LiveTab(val label: Int) {
    ALL(R.string.chip_all), FAVORITES(R.string.favorites), RECENT(R.string.tv_recent),
    CATEGORIES(R.string.tv_categories), COUNTRIES(R.string.radio_countries)
}

/** Cameroun puis Afrique francophone en premier (5.7). */
private val FIRST_COUNTRIES = listOf("CM", "CI", "SN", "CD", "CG", "GA", "BJ", "TG", "BF", "ML", "NE", "GN", "TD", "CF",
    "MG", "RW", "BI", "DJ", "KM", "MR", "MA", "DZ", "TN", "HT", "FR", "BE", "CH", "CA")

fun countryLabel(code: String) = Locale("", code).getDisplayCountry(Locale.getDefault()).ifBlank { code }

/** Univers TV Direct (5.7). */
@OptIn(UnstableApi::class)
@Composable
fun LiveScreen() {
    val context = LocalContext.current
    val tv = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val state by LiveTv.state.collectAsState()
    remember { Channels.ensure() }
    val favorites by Channels.favorites
    val recent by Channels.recent
    val last by Channels.last
    val unreliable by Channels.unreliable
    var tab by rememberSaveable { mutableStateOf(LiveTab.ALL) }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf<Channel?>(null) }

    val byUrl = remember(state.channels) { state.channels.associateBy { it.url } }
    val countries = remember(state.channels) {
        val counts = state.channels.mapNotNull { it.country?.substringBefore(';') }.groupingBy { it }.eachCount()
        FIRST_COUNTRIES.filter { it in counts } + counts.entries.filter { it.key !in FIRST_COUNTRIES }
            .sortedByDescending { it.value }.map { it.key }
    }
    val channels = remember(state.channels, tab, group, country, query, favorites, recent) {
        val base = when (tab) {
            LiveTab.ALL -> state.channels
            LiveTab.FAVORITES -> state.channels.filter { it.url in favorites }
            LiveTab.RECENT -> recent.mapNotNull { byUrl[it] }
            LiveTab.CATEGORIES -> group?.let { g -> state.channels.filter { it.group == g } } ?: state.channels
            LiveTab.COUNTRIES -> country?.let { c -> state.channels.filter { it.country?.split(';')?.contains(c) == true } } ?: state.channels
        }
        val q = XItem.normalize(query)
        if (q.isBlank()) base else base.filter { ch ->
            XItem.normalize(ch.name).contains(q) || XItem.normalize(ch.group).contains(q) ||
                ch.country?.let { XItem.normalize(countryLabel(it.substringBefore(';'))).contains(q) } == true
        }
    }

    // Aperçu (TV) : la chaîne focalisée se lance sans le son après 1 s.
    if (tv) LaunchedEffect(focused) {
        val ch = focused ?: return@LaunchedEffect
        delay(1_000)
        if (XPlayer.state.value.audio == null && (LiveZap.current?.url != ch.url || !LiveZap.previewing)) LiveZap.tune(ch, preview = true)
    }
    DisposableEffect(Unit) {
        onDispose { if (Nav.current !is Screen.Player) LiveZap.stopPreview() }
    }

    if (state.channels.isEmpty()) {
        Message(stringResource(R.string.loading))
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InputField(query, { query = it }, stringResource(R.string.tv_search_hint), Modifier.weight(1f), search = true)
                    XButton(stringResource(if (LiveTv.updating) R.string.tv_updating else R.string.tv_update), primary = false) { LiveTv.refresh(context) }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LiveTab.entries) { t -> Pill(stringResource(t.label), t == tab) { tab = t } }
                    last?.let { byUrl[it] }?.let { ch ->
                        item { Pill("▶ " + stringResource(R.string.tv_resume_last, ch.name), false) { playChannel(ch, channels.ifEmpty { listOf(ch) }) } }
                    }
                }
            }
            if (tv) PreviewFrame(focused)
        }
        Row(Modifier.fillMaxSize()) {
            if (tab == LiveTab.CATEGORIES || tab == LiveTab.COUNTRIES) {
                LazyColumn(
                    Modifier.width(220.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 24.dp, end = 8.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (tab == LiveTab.CATEGORIES) {
                        item { GroupItem(stringResource(R.string.all_channels), state.channels.size, group == null) { group = null } }
                        items(state.groups) { g -> GroupItem(g, null, group == g) { group = g } }
                    } else {
                        item { GroupItem(stringResource(R.string.all_channels), state.channels.size, country == null) { country = null } }
                        items(countries) { c -> GroupItem(countryLabel(c), null, country == c) { country = c } }
                    }
                }
            }
            Column(Modifier.fillMaxSize()) {
                Text(
                    stringResource(R.string.channel_count, channels.size),
                    color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 24.dp, top = 8.dp),
                )
                if (channels.isEmpty()) {
                    EmptyState(stringResource(if (tab == LiveTab.FAVORITES) R.string.tv_no_favorites else R.string.tv_none), null)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(start = if (tab == LiveTab.CATEGORIES || tab == LiveTab.COUNTRIES) 8.dp else 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(channels, key = { it.number }) { ch ->
                        ChannelCard(
                            ch, ch.url in favorites, ch.url in unreliable,
                            Modifier.onFocusChanged { if (it.isFocused) focused = ch },
                            onLongClick = { Channels.toggleFavorite(ch) },
                        ) { playChannel(ch, channels) }
                    }
                }
            }
        }
    }
}

/** Cadre d'aperçu (son coupé) de la chaîne focalisée, avec son programme en cours. */
@OptIn(UnstableApi::class)
@Composable
private fun PreviewFrame(focused: Channel?) {
    val context = LocalContext.current
    val guide by Epg.guide.collectAsState()
    Column(Modifier.width(240.dp)) {
        Box(Modifier.size(240.dp, 135.dp).background(XColors.Surface, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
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
            if (focused == null) Text(stringResource(R.string.tv_preview_hint), color = XColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
        }
        guide.hashCode()
        val (now, _) = Epg.nowNext(focused)
        Text(
            focused?.let { (it.name + (now?.let { p -> " · " + p.title } ?: "")) }.orEmpty(),
            color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun GroupItem(name: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        if (count != null) "$name ($count)" else name,
        color = if (selected) XColors.OnAccent else XColors.TextDim,
        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .focusCard(shape, onClick = onClick)
            .background(if (selected) XColors.Accent else XColors.Surface, shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

@Composable
private fun ChannelCard(ch: Channel, favorite: Boolean, unreliable: Boolean, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit) {
    Column(
        modifier.focusCard(onLongClick = onLongClick, onClick = onClick).background(XColors.Surface).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
            if (ch.logo != null) {
                AsyncImage(ch.logo, ch.name, contentScale = ContentScale.Fit, modifier = Modifier.size(110.dp, 60.dp))
            } else {
                Text(ch.name.take(3).uppercase(), color = XColors.TextDim, fontSize = 22.sp)
            }
            Text("CH ${ch.number}", color = XColors.TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart))
            if (favorite) Text("♥", color = XColors.Accent, fontSize = 13.sp, modifier = Modifier.align(Alignment.TopEnd))
        }
        Text(
            ch.name, color = XColors.Text, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
        if (unreliable) Text(stringResource(R.string.tv_unreliable), color = XColors.Live, fontSize = 10.sp, maxLines = 1)
    }
}
