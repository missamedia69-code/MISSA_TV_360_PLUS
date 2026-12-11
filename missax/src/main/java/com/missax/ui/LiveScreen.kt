package com.missax.ui

import android.content.pm.PackageManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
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

    /**
     * [preview] : aperçu dans l'écran TV Direct (arrêté en le quittant). Sans le son sur TV
     * (focus), avec le son au doigt (appui sur la chaîne) : [muted].
     */
    fun tune(channel: Channel, preview: Boolean = false, muted: Boolean = preview) {
        hook()
        current = channel
        previewing = preview
        reported = false
        tunedAt = android.os.SystemClock.elapsedRealtime()
        XPlayer.play(appContext, channel.name, listOf(channel.toSource()))
        XPlayer.player(appContext).volume = if (muted) 0f else 1f
        if (!muted) Channels.watched(channel)
    }

    fun unmute() {
        previewing = false
        XPlayer.player(appContext).volume = 1f
    }

    /** Ferme l'aperçu (téléphone) : plus de chaîne en cours à l'écran. */
    fun close() {
        stopPreview()
        if (current != null && !previewing) XPlayer.stop()
        current = null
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
    ALL(R.string.all_channels), FAVORITES(R.string.favorites), RECENT(R.string.tv_recent)
}

/** Pays francophones en premier : application généraliste, contenus d'abord en français. */
private val FIRST_COUNTRIES = listOf("FR", "BE", "CH", "CA", "LU", "MC", "HT", "MA", "DZ", "TN", "CI", "SN", "CM", "CD", "CG",
    "GA", "BJ", "TG", "BF", "ML", "NE", "GN", "TD", "CF", "MG", "RW", "BI", "DJ", "KM", "MR")

/** Nom du pays, gardé en mémoire (≈ 200 codes pour 11 600 chaînes : la recherche démarre vite). */
private val countryNames = java.util.concurrent.ConcurrentHashMap<String, String>()
fun countryLabel(code: String): String = countryNames.getOrPut(code + "|" + Locale.getDefault().language) {
    Locale("", code).getDisplayCountry(Locale.getDefault()).ifBlank { code }
}

/** Au-delà, les groupes s'ouvrent fermés (sauf le premier) : 11 600 chaînes à la télécommande. */
private const val OPEN_LIMIT = 300

/** Ligne de la liste : en-tête de groupe repliable ou chaîne. */
private sealed interface LiveLine {
    data class Header(val name: String, val count: Int, val open: Boolean) : LiveLine
    data class Item(val ch: Channel) : LiveLine
}

/**
 * Univers TV Direct (5.7, consigne « pastilles » section 5) : liste des chaînes à gauche (lignes
 * groupées, en-têtes repliables), aperçu à droite avec le programme en cours. TV : le focus lance
 * l'aperçu sans le son après 1 s, OK = plein écran. Au doigt : appui = aperçu, double appui ou
 * « Plein écran » = plein écran ; la liste se replie sous le lecteur.
 */
@OptIn(UnstableApi::class)
@Composable
fun LiveScreen() {
    val context = LocalContext.current
    val tv = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val wide = tv || LocalConfiguration.current.screenWidthDp >= 600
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
    var countryOpen by remember { mutableStateOf(false) }
    var groupOpen by remember { mutableStateOf(false) }
    var listOpen by rememberSaveable { mutableStateOf(true) }
    var tabOpen by remember { mutableStateOf(false) }

    val byUrl = remember(state.channels) { state.channels.associateBy { it.url } }
    val countries = remember(state.channels) {
        val counts = state.channels.mapNotNull { it.country?.substringBefore(';') }.groupingBy { it }.eachCount()
        FIRST_COUNTRIES.filter { it in counts } + counts.entries.filter { it.key !in FIRST_COUNTRIES }
            .sortedByDescending { it.value }.map { it.key }
    }
    // Recherche fluide (demande du propriétaire) : texte de chaque chaîne normalisé une seule
    // fois, en arrière-plan ; le filtre attend 250 ms après la dernière lettre et tourne hors du
    // fil de l'interface (11 600 chaînes).
    val index by produceState<Map<String, String>>(emptyMap(), state.channels) {
        value = withContext(Dispatchers.Default) {
            state.channels.associate { ch ->
                ch.url to (XItem.normalize(ch.name) + " " + XItem.normalize(ch.group) + " " +
                    (ch.country?.let { XItem.normalize(countryLabel(it.substringBefore(';'))) } ?: ""))
            }
        }
    }
    var typed by remember { mutableStateOf(query) }
    LaunchedEffect(query) { if (query.isNotBlank()) delay(250); typed = query }
    val channels by produceState(state.channels, state.channels, tab, group, country, typed, favorites, recent, index) {
        value = withContext(Dispatchers.Default) {
            var base = when (tab) {
                LiveTab.ALL -> state.channels
                LiveTab.FAVORITES -> state.channels.filter { it.url in favorites }
                LiveTab.RECENT -> recent.mapNotNull { byUrl[it] }
            }
            group?.let { g -> base = base.filter { it.group == g } }
            country?.let { c -> base = base.filter { it.country?.split(';')?.contains(c) == true } }
            val q = XItem.normalize(typed)
            if (q.isBlank()) base else base.filter { ch -> (index[ch.url] ?: XItem.normalize(ch.name)).contains(q) }
        }
    }
    // Groupes : par catégorie, ou par pays quand une catégorie est choisie. Favoris, récentes
    // et recherche : liste simple.
    val international = stringResource(R.string.tv_international)
    val grouped = tab == LiveTab.ALL && typed.isBlank()
    val groups = remember(channels, grouped, group) {
        if (!grouped) emptyList()
        else channels.groupBy { ch ->
            if (group != null) ch.country?.substringBefore(';')?.let(::countryLabel) ?: international else ch.group
        }.toList()
    }
    var toggled by remember(groups) { mutableStateOf(emptySet<String>()) }
    val lines: List<LiveLine> = remember(channels, groups, toggled) {
        if (!grouped) channels.map<Channel, LiveLine> { LiveLine.Item(it) }
        else {
            val small = channels.size <= OPEN_LIMIT
            buildList<LiveLine> {
                groups.forEachIndexed { i, (name, list) ->
                    val open = (small || i == 0) != (name in toggled)
                    add(LiveLine.Header(name, list.size, open))
                    if (open) list.forEach { add(LiveLine.Item(it)) }
                }
            }
        }
    }

    // Aperçu (TV) : la chaîne focalisée se lance sans le son après 1 s.
    if (tv) LaunchedEffect(focused) {
        val ch = focused ?: return@LaunchedEffect
        delay(1_000)
        if (XPlayer.state.value.audio == null && (LiveZap.current?.url != ch.url || !LiveZap.previewing)) LiveZap.tune(ch, preview = true)
    }
    DisposableEffect(Unit) {
        onDispose {
            if (Nav.current !is Screen.Player) { if (wide) LiveZap.stopPreview() else LiveZap.close() }
        }
    }
    // Retour du plein écran (téléphone) : la chaîne reprend dans l'aperçu fixe.
    if (!wide) LaunchedEffect(Unit) {
        val ch = LiveZap.current ?: return@LaunchedEffect
        if (XPlayer.state.value.sources.isEmpty()) LiveZap.tune(ch, preview = true, muted = false)
    }

    // Retour (demande du propriétaire) : efface d'abord la recherche et les filtres, au lieu de
    // quitter TV Direct pour l'Accueil.
    androidx.activity.compose.BackHandler(enabled = query.isNotEmpty() || country != null || group != null || tab != LiveTab.ALL) {
        query = ""; typed = ""; country = null; group = null; tab = LiveTab.ALL
    }

    if (state.channels.isEmpty()) {
        Message(stringResource(R.string.loading))
        return
    }
    val shown = if (tv) focused ?: LiveZap.current else LiveZap.current
    val preview: (Channel) -> Unit = { ch ->
        if (LiveZap.current?.url != ch.url || XPlayer.state.value.failed) LiveZap.tune(ch, preview = true, muted = false)
    }
    val full: (Channel) -> Unit = { ch -> playChannel(ch, channels.ifEmpty { listOf(ch) }) }

    val controls: @Composable () -> Unit = {
        InputField(query, { query = it }, stringResource(R.string.tv_search_hint), Modifier.fillMaxWidth(), search = true)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectLink(stringResource(R.string.tv_country), country?.let(::countryLabel) ?: stringResource(R.string.all_m)) { countryOpen = true }
            SelectLink(stringResource(R.string.tv_category), group ?: stringResource(R.string.all_channels)) { groupOpen = true }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveTab.entries.forEach { t -> Box(Modifier.padding(end = 6.dp)) { ChoiceChip(stringResource(t.label), t == tab) { tab = t } } }
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.channel_count, channels.size), color = XColors.TextDim, fontSize = 12.sp, maxLines = 1)
        }
        if (channels.isEmpty()) {
            EmptyState(stringResource(if (tab == LiveTab.FAVORITES) R.string.tv_no_favorites else R.string.tv_none), null)
        }
    }
    val rows: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
        items(lines, key = { l -> if (l is LiveLine.Header) "h_" + l.name else "c_" + (l as LiveLine.Item).ch.number }) { l ->
            when (l) {
                is LiveLine.Header -> GroupHeader(l) { toggled = if (l.name in toggled) toggled - l.name else toggled + l.name }
                is LiveLine.Item -> ChannelRow(
                    l.ch, l.ch.url in favorites, l.ch.url in unreliable, l.ch.url == LiveZap.current?.url,
                    Modifier.onFocusChanged { if (it.isFocused) focused = l.ch },
                    onFavorite = { Channels.toggleFavorite(l.ch) },
                    onDoubleClick = if (tv) null else ({ full(l.ch) }),
                ) { if (tv) full(l.ch) else preview(l.ch) }
            }
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.width(340.dp).fillMaxSize()) {
                controls()
                LazyColumn(Modifier.fillMaxWidth().weight(1f), state = rememberLazyListState(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) { rows() }
            }
            PreviewPane(shown, shown?.url in favorites, byUrl[last], Modifier.weight(1f), onFull = full, onResume = full)
        }
    } else {
        // Téléphone (demande du propriétaire) : pas d'aperçu au départ. Une chaîne touchée
        // apparaît dans l'aperçu, qui reste fixe en haut avec son nom et ses actions ; la
        // recherche et les filtres restent fixes dessous ; seule la liste des chaînes défile.
        Column(Modifier.fillMaxSize()) {
            val resumeCh = byUrl[last]
            if (shown != null) PhonePreview(shown, shown.url in favorites, onFull = full)
            Column(Modifier.padding(horizontal = 16.dp)) {
                InputField(query, { query = it }, stringResource(R.string.tv_search_hint), Modifier.fillMaxWidth().padding(top = 6.dp), search = true)
                val tabLabel = stringResource(tab.label)
                ControlGrid(listOf(
                    { m -> GridSelect(stringResource(R.string.tv_country), country?.let(::countryLabel) ?: stringResource(R.string.all_m), m,
                        active = country != null) { countryOpen = true } },
                    { m -> GridSelect(stringResource(R.string.tv_category), group ?: stringResource(R.string.all_channels), m,
                        active = group != null) { groupOpen = true } },
                    { m -> GridSelect(stringResource(R.string.channel_count, channels.size), tabLabel, m,
                        active = tab != LiveTab.ALL) { tabOpen = true } },
                ), Modifier.padding(top = 6.dp, bottom = 4.dp))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                if (shown == null && resumeCh != null) item(key = "resume") {
                    ActionLink(stringResource(R.string.tv_resume_last, resumeCh.name), icon = "▶") { preview(resumeCh) }
                }
                if (channels.isEmpty()) item(key = "empty") {
                    EmptyState(stringResource(if (tab == LiveTab.FAVORITES) R.string.tv_no_favorites else R.string.tv_none), null)
                }
                rows()
            }
        }
    }
    if (tabOpen) {
        val labels = LiveTab.entries.associate { it.name to stringResource(it.label) }
        PickDialog(
            stringResource(R.string.tv_display), labels.getValue(LiveTab.ALL.name), listOf(LiveTab.FAVORITES.name, LiveTab.RECENT.name),
            tab.name.takeIf { tab != LiveTab.ALL }, { labels.getValue(it) }, onClose = { tabOpen = false },
        ) { tab = it?.let { n -> LiveTab.valueOf(n) } ?: LiveTab.ALL }
    }

    if (countryOpen) PickDialog(
        stringResource(R.string.tv_country), stringResource(R.string.all_m), countries, country, ::countryLabel,
        onClose = { countryOpen = false },
    ) { country = it }
    if (groupOpen) PickDialog(
        stringResource(R.string.tv_category), stringResource(R.string.all_channels), state.groups, group, { it },
        onClose = { groupOpen = false },
    ) { group = it }
}

/** Aperçu de la chaîne (son coupé sur TV) avec nom, catégorie, pays et programme en cours. */
@OptIn(UnstableApi::class)
@Composable
private fun PreviewPane(
    ch: Channel?, favorite: Boolean, last: Channel?, modifier: Modifier,
    onFull: (Channel) -> Unit, onResume: (Channel) -> Unit,
) {
    val context = LocalContext.current
    val guide by Epg.guide.collectAsState()
    // Aperçu aussi grand que possible (demande du propriétaire : plus d'espace vide à droite) :
    // toute la largeur, sans dépasser la hauteur disponible (place gardée pour les infos dessous).
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
    val videoW = minOf(maxWidth, (maxHeight - 150.dp) * (16f / 9f)).coerceAtLeast(200.dp)
    Column(Modifier.width(videoW)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(XColors.Surface, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (ch != null) AndroidView(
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
            if (ch == null) Column(
                Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF3B0D18))), RoundedCornerShape(14.dp)),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                XIcon(R.drawable.ic_univers_live_tv, Color(0x99FFFFFF), size = 56)
                Text(stringResource(R.string.tv_preview_hint), color = XColors.TextDim, fontSize = 14.sp, modifier = Modifier.padding(12.dp))
            }
        }
        if (ch != null) {
            Text(ch.name, color = XColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
            Text(
                listOfNotNull(ch.group.ifBlank { null }, ch.country?.split(';')?.joinToString(", ") { countryLabel(it) }).joinToString(" · "),
                color = XColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            guide.hashCode()
            val (now, next) = Epg.nowNext(ch)
            now?.let {
                Text(stringResource(R.string.epg_now, clock(it.start), clock(it.end), it.title), color = XColors.Text, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                ProgressLine(it.fraction(), Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            next?.let {
                Text(stringResource(R.string.epg_next, clock(it.start), it.title), color = XColors.TextDim, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 6.dp)) {
            if (ch != null) {
                ActionLink(stringResource(R.string.tv_fullscreen), icon = "⛶") { onFull(ch) }
                ActionLink(stringResource(if (favorite) R.string.tv_favorite_remove else R.string.tv_favorite_add), icon = if (favorite) "★" else "☆") {
                    Channels.toggleFavorite(ch)
                }
            }
            val context2 = LocalContext.current
            ActionLink(stringResource(if (LiveTv.updating) R.string.tv_updating else R.string.tv_update), icon = "↻", dim = true) {
                LiveTv.refresh(context2)
            }
        }
        if (last != null && last.url != ch?.url) {
            ActionLink(stringResource(R.string.tv_resume_last, last.name), icon = "▶", dim = true) { onResume(last) }
        }
    }
    }
}

/**
 * Aperçu fixe du téléphone : la chaîne joue avec le son ; plein écran et fermeture sur l'image,
 * nom, programme en cours et favori juste dessous (toujours visibles).
 */
@OptIn(UnstableApi::class)
@Composable
private fun PhonePreview(ch: Channel, favorite: Boolean, onFull: (Channel) -> Unit) {
    val context = LocalContext.current
    val guide by Epg.guide.collectAsState()
    val state by XPlayer.state.collectAsState()
    // Chargement visible (demande du propriétaire) : dès l'appui, l'aperçu s'ouvre avec le nom
    // de la chaîne et un indicateur, jusqu'à la première image.
    var ready by remember(ch.url) { mutableStateOf(false) }
    DisposableEffect(ch.url) {
        val p = XPlayer.player(context)
        if (p.playbackState == Player.STATE_READY && LiveZap.current?.url == ch.url && p.videoSize.width > 0) ready = true
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { ready = true }
        }
        p.addListener(l)
        onDispose { p.removeListener(l) }
    }
    Column(Modifier.fillMaxWidth().background(XColors.Surface)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        player = XPlayer.player(context)
                    }
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize().focusCard(RoundedCornerShape(0.dp), onDoubleClick = { onFull(ch) }) { onFull(ch) },
            )
            if (state.failed) Text(stringResource(R.string.tv_unreliable), color = XColors.Error, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.Center))
            else if (!ready) Column(
                Modifier.fillMaxSize().background(Color.Black), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                ch.logo?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.size(72.dp, 40.dp)) }
                androidx.compose.material3.CircularProgressIndicator(color = XColors.Accent, strokeWidth = 3.dp,
                    modifier = Modifier.padding(top = 10.dp).size(30.dp))
                Text(stringResource(R.string.tv_tuning, ch.name), color = XColors.TextDim, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp))
            }
            Row(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                StageButton("⛶", stringResource(R.string.tv_fullscreen)) { onFull(ch) }
                StageButton("✕", stringResource(R.string.close)) { LiveZap.close() }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ch.name, color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                guide.hashCode()
                val now = Epg.nowNext(ch).first
                Text(
                    now?.let { stringResource(R.string.epg_now, clock(it.start), clock(it.end), it.title) }
                        ?: listOfNotNull(ch.group.ifBlank { null }, ch.country?.substringBefore(';')?.let(::countryLabel)).joinToString(" · "),
                    color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconAction(
                if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline,
                stringResource(if (favorite) R.string.tv_favorite_remove else R.string.tv_favorite_add),
                selected = favorite,
            ) { Channels.toggleFavorite(ch) }
        }
    }
}

@Composable
private fun GroupHeader(h: LiveLine.Header, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).focusCard(RoundedCornerShape(8.dp), onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (h.open) "▾" else "▸", color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.width(18.dp))
        Text(h.name, color = XColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(h.count.toString(), color = XColors.TextDim, fontSize = 12.sp)
    }
}

/** Ligne de chaîne : logo, nom, pays/catégorie, favori. Chaîne en cours : liseré d'accent à gauche. */
@Composable
private fun ChannelRow(
    ch: Channel, favorite: Boolean, unreliable: Boolean, current: Boolean, modifier: Modifier,
    onFavorite: () -> Unit, onDoubleClick: (() -> Unit)?, onClick: () -> Unit,
) {
    val accent = XColors.Accent
    val guide by Epg.guide.collectAsState()
    val now = remember(ch, guide) { Epg.nowNext(ch).first }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier.weight(1f)
                .focusCard(RoundedCornerShape(8.dp), onLongClick = onFavorite, onDoubleClick = onDoubleClick, onClick = onClick)
                .background(if (current) accent.copy(alpha = 0.14f) else Color.Transparent)
                .drawBehind { if (current) drawRect(accent, size = Size(3.dp.toPx(), size.height)) }
                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChannelLogo(ch, Modifier.size(62.dp, 38.dp))
            Column(Modifier.weight(1f)) {
                Text(ch.name, color = XColors.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                val detail = listOfNotNull(ch.country?.substringBefore(';')?.let(::countryLabel), ch.group.ifBlank { null }).joinToString(" · ")
                if (unreliable) Text(stringResource(R.string.tv_unreliable), color = XColors.Error, fontSize = 11.sp, maxLines = 1)
                else if (now != null) {
                    // Ce qui passe en ce moment, quand le guide connaît la chaîne.
                    Text(now.title, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.padding(top = 3.dp).width(90.dp)) { ProgressLine(now.fraction(), Modifier.heightIn(max = 3.dp)) }
                } else if (detail.isNotEmpty()) Text(detail, color = XColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(ch.number.toString(), color = XColors.TextDim, fontSize = 11.sp)
        }
        IconAction(
            if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline,
            stringResource(if (favorite) R.string.tv_favorite_remove else R.string.tv_favorite_add),
            selected = favorite, onClick = onFavorite,
        )
    }
}

/** Liste de choix (pays, catégorie) en lignes radio, « Tous » en tête. */
@Composable
private fun PickDialog(
    title: String, allLabel: String, values: List<String>, selected: String?, label: (String) -> String,
    onClose: () -> Unit, onPick: (String?) -> Unit,
) {
    TvDialog(onDismissRequest = onClose) {
        Column(Modifier.widthIn(max = 440.dp).heightIn(max = 560.dp).background(XColors.Surface, RoundedCornerShape(20.dp)).padding(20.dp)) {
            Text(title, color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
            LazyColumn {
                item { ChoiceRow(allLabel, selected == null) { onPick(null); onClose() } }
                items(values) { v -> ChoiceRow(label(v), selected == v) { onPick(v); onClose() } }
            }
        }
    }
}
