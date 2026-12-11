package com.missax.ui

import android.graphics.Color as AColor
import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.width
import com.missax.core.player.XSource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.player.Links
import com.missax.core.player.XPlayer
import java.util.Locale

/** Réglages du lecteur gardés d'une lecture à l'autre (format, sous-titres, vitesse). */
@OptIn(UnstableApi::class)
object PlayerPrefs {
    var resizeMode: Int
        get() = Prefs.getString("player_resize")?.toIntOrNull() ?: AspectRatioFrameLayout.RESIZE_MODE_FIT
        set(v) = Prefs.putString("player_resize", v.toString())

    /** Taille du texte (fraction de la hauteur de l'image). */
    var subSize: Float
        get() = Prefs.getString("sub_size")?.toFloatOrNull() ?: 0.0533f
        set(v) = Prefs.putString("sub_size", v.toString())

    /** outline, box, yellow */
    var subStyle: String
        get() = Prefs.getString("sub_style") ?: "outline"
        set(v) = Prefs.putString("sub_style", v)

    var subBottom: Float
        get() = Prefs.getString("sub_bottom")?.toFloatOrNull() ?: 0.08f
        set(v) = Prefs.putString("sub_bottom", v.toString())

    /** Qualité préférée : hauteur maximale de l'image (0 = automatique). */
    var maxHeight: Int
        get() = Prefs.getString("pl_max_height")?.toIntOrNull() ?: 0
        set(v) = Prefs.putString("pl_max_height", v.toString())

    /** Langues préférées (code ISO : fr, en... ; vide = celle de la source). */
    var audioLang: String
        get() = Prefs.getString("pl_audio_lang") ?: ""
        set(v) = Prefs.putString("pl_audio_lang", v)

    var subLang: String
        get() = Prefs.getString("pl_sub_lang") ?: ""
        set(v) = Prefs.putString("pl_sub_lang", v)

    /** Durée de saut (gauche / droite, double appui). */
    var seekMs: Long
        get() = Prefs.getString("pl_seek_ms")?.toLongOrNull() ?: 10_000L
        set(v) = Prefs.putString("pl_seek_ms", v.toString())

    /** Lecture automatique de l'épisode suivant. */
    var autoNext: Boolean
        get() = Prefs.getBoolean("pl_auto_next", true)
        set(v) = Prefs.putBoolean("pl_auto_next", v)

    /** Lecteur externe (VLC, MX Player...) pour les films et séries. */
    var external: Boolean
        get() = Prefs.getBoolean("pl_external", false)
        set(v) = Prefs.putBoolean("pl_external", v)

    fun applySubtitles(view: PlayerView) {
        val sv = view.subtitleView ?: return
        sv.setApplyEmbeddedStyles(false)
        sv.setFractionalTextSize(subSize)
        sv.setBottomPaddingFraction(subBottom)
        sv.setStyle(
            when (subStyle) {
                "box" -> CaptionStyleCompat(AColor.WHITE, 0xCC000000.toInt(), AColor.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_NONE, AColor.BLACK, Typeface.DEFAULT_BOLD)
                "yellow" -> CaptionStyleCompat(0xFFFFE14D.toInt(), AColor.TRANSPARENT, AColor.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, AColor.BLACK, Typeface.DEFAULT_BOLD)
                else -> CaptionStyleCompat(AColor.WHITE, AColor.TRANSPARENT, AColor.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, AColor.BLACK, Typeface.DEFAULT_BOLD)
            }
        )
    }
}

private enum class Tab(val label: Int) {
    SOURCES(R.string.menu_sources), QUALITY(R.string.menu_quality), AUDIO(R.string.menu_audio),
    SUBTITLES(R.string.menu_subtitles), SPEED(R.string.menu_speed), FORMAT(R.string.menu_format)
}

private data class Choice(val label: String, val selected: Boolean, val action: () -> Unit)

/** Menu du lecteur : Sources, Qualité, Pistes audio, Sous-titres, Vitesse, Format. */
@OptIn(UnstableApi::class)
@Composable
fun PlayerMenu(live: Boolean, view: PlayerView?, start: Int = 0, onClose: () -> Unit) {
    val context = LocalContext.current
    val player = remember { XPlayer.player(context) }
    val state by XPlayer.state.collectAsState()
    val tabs = if (live) listOf(Tab.SOURCES, Tab.QUALITY, Tab.AUDIO, Tab.FORMAT) else Tab.entries
    var tab by remember { mutableStateOf(tabs.getOrElse(start) { tabs.first() }) }
    val startTab = remember { tab }
    var refresh by remember { mutableIntStateOf(0) } // relit les pistes après un choix

    fun trackChoices(type: Int, label: (Format, Int) -> String, auto: String?): List<Choice> {
        refresh.hashCode()
        val params = player.trackSelectionParameters
        val disabled = type in params.disabledTrackTypes
        val out = ArrayList<Choice>()
        if (auto != null) out += Choice(auto, params.overrides.keys.none { it.type == type } && !disabled) {
            player.trackSelectionParameters = params.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type, auto == context.getString(R.string.off)).build()
        }
        var n = 0
        player.currentTracks.groups.filter { it.type == type }.forEach { group ->
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                n++
                val f = group.getTrackFormat(i)
                val selected = !disabled && group.isTrackSelected(i) && params.overrides.keys.any { it.type == type }
                out += Choice(label(f, n), selected) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(type, false)
                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                        .build()
                }
            }
        }
        return out
    }

    fun langOf(f: Format, n: Int) = listOfNotNull(
        f.label ?: f.language?.let { Locale(it).displayLanguage.replaceFirstChar { c -> c.uppercase() } },
        f.channelCount.takeIf { it > 0 }?.let { if (it >= 6) "5.1" else if (it == 2) "Stéréo" else null },
    ).joinToString(" · ").ifBlank { context.getString(R.string.default_track, n) }

    val choices: List<Choice> = when (tab) {
        Tab.SOURCES -> emptyList() // lignes groupées par hébergeur, plus bas
        Tab.QUALITY -> trackChoices(C.TRACK_TYPE_VIDEO, { f, n -> if (f.height > 0) "${f.height}p" + (f.bitrate.takeIf { it > 0 }?.let { " · ${it / 1000} kb/s" } ?: "") else context.getString(R.string.default_track, n) }, stringResource(R.string.auto))
        Tab.AUDIO -> trackChoices(C.TRACK_TYPE_AUDIO, ::langOf, null)
        Tab.SUBTITLES -> trackChoices(C.TRACK_TYPE_TEXT, ::langOf, stringResource(R.string.off))
        Tab.SPEED -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { v ->
            Choice(if (v == 1f) "1×" else "${v}×".replace(".0×", "×"), player.playbackParameters.speed == v) { player.setPlaybackSpeed(v) }
        }
        Tab.FORMAT -> listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to R.string.format_fit,
            AspectRatioFrameLayout.RESIZE_MODE_FILL to R.string.format_fill,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to R.string.format_zoom,
        ).map { (mode, label) ->
            Choice(stringResource(label), PlayerPrefs.resizeMode == mode) { PlayerPrefs.resizeMode = mode; view?.resizeMode = mode }
        }
    }
    // Sources : une ligne par hébergeur (doublons regroupés, « N liens ») ; les liens du
    // groupe en cours sont listés dessous.
    val hosts = remember(state.sources) {
        state.sources.withIndex().groupBy { (_, s) -> sourceName(s) + "|" + hostOf(s.url) }.values.toList()
    }
    val wide = Device.wide(androidx.compose.ui.platform.LocalContext.current)

    TvDialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        val content: @Composable (Modifier) -> Unit = { modifier ->
            LazyColumn(modifier) {
                if (tab == Tab.SOURCES) {
                    item {
                        androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) {
                            state.meta?.takeIf { !live && !com.missax.core.Profiles.kidsMode && com.missax.core.downloads.Downloads.canDownload(it, state.current) }?.let { m ->
                                val have = com.missax.core.downloads.Downloads.items.value.any { it.id == com.missax.core.downloads.Downloads.idFor(m) }
                                ActionLink(stringResource(if (have) R.string.dl_added else R.string.dl_download), icon = if (have) "✓" else "⬇") {
                                    val src = state.current
                                    if (!have && src != null) {
                                        com.missax.core.downloads.Downloads.add(context, m, src)
                                        android.widget.Toast.makeText(context, context.getString(R.string.dl_queued, m.title), android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    onClose()
                                }
                            }
                            if (state.meta != null) ActionLink(stringResource(R.string.reload_links), icon = "↻") { Links.reload(context) }
                        }
                    }
                    if (state.sources.isEmpty() && !state.failed) item {
                        Text(stringResource(R.string.links_searching), color = XColors.TextDim, fontSize = 15.sp, modifier = Modifier.padding(12.dp))
                    }
                    hosts.forEach { group ->
                        val active = group.any { it.index == state.index }
                        val best = group.firstOrNull { it.index == state.index } ?: group.first()
                        item(key = "g" + group.first().index) {
                            ChoiceRow(
                                sourceName(best.value), active,
                                detail = listOfNotNull(hostOf(best.value.url).ifBlank { null }, best.value.quality.takeIf { it > 0 }?.let { "${it}p" }).joinToString(" · "),
                                trailing = if (group.size > 1) stringResource(R.string.links_count, group.size) else null,
                            ) { if (!active) XPlayer.selectSource(context, best.index) }
                        }
                        if (active && group.size > 1) group.forEach { (i, s) ->
                            item(key = "s$i") {
                                ChoiceRow(
                                    stringResource(R.string.link_n, group.indexOfFirst { it.index == i } + 1), i == state.index,
                                    Modifier.padding(start = 28.dp),
                                    detail = s.quality.takeIf { it > 0 }?.let { "${it}p" },
                                ) { XPlayer.selectSource(context, i) }
                            }
                        }
                    }
                } else {
                    if (tab == Tab.SUBTITLES) item { SubtitleStyle(view) }
                    if (choices.isEmpty()) item {
                        Text(stringResource(R.string.no_tracks), color = XColors.TextDim, fontSize = 15.sp, modifier = Modifier.padding(8.dp))
                    }
                    items(choices) { c -> ChoiceRow(c.label, c.selected) { c.action(); refresh++ } }
                }
            }
        }
        val panel = Modifier.fillMaxWidth(if (wide) 0.72f else 0.94f).heightIn(max = 560.dp).background(XColors.Surface, RoundedCornerShape(20.dp)).padding(18.dp)
        if (wide) {
            Row(panel) {
                // Onglets verticaux : onglet actif = liseré d'accent de 2 dp, sans fond.
                Column(Modifier.width(190.dp).padding(end = 12.dp)) {
                    tabs.forEach { t -> SideTab(stringResource(t.label), t == tab, if (t == startTab) Modifier.focusRequester(first) else Modifier) { tab = t } }
                }
                content(Modifier.weight(1f))
            }
        } else {
            Column(panel) {
                LazyRow {
                    items(tabs) { t -> TextTab(stringResource(t.label), t == tab, if (t == startTab) Modifier.focusRequester(first) else Modifier) { tab = t } }
                }
                content(Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** Onglet vertical du menu du lecteur. */
@Composable
private fun SideTab(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = XColors.Accent
    Text(
        text, color = if (selected) XColors.Text else XColors.TextDim, fontSize = 15.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
        modifier = modifier.fillMaxWidth().focusCard(RoundedCornerShape(8.dp), onClick = onClick)
            .drawBehind { if (selected) drawRect(accent, size = Size(2.dp.toPx(), size.height)) }
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
    )
}

/** Nom de la source sans la qualité (« VidCloud · 1080p » → « VidCloud »). */
private fun sourceName(s: XSource) = s.label.substringBefore(" · ").ifBlank { s.label }

/** Hébergeur du lien, sans « www. ». */
private fun hostOf(url: String) = runCatching { android.net.Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

@OptIn(UnstableApi::class)
@Composable
fun SubtitleStyle(view: PlayerView?) {
    var size by remember { mutableStateOf(PlayerPrefs.subSize) }
    var style by remember { mutableStateOf(PlayerPrefs.subStyle) }
    var bottom by remember { mutableStateOf(PlayerPrefs.subBottom) }
    fun apply() { view?.let { PlayerPrefs.applySubtitles(it) } }
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.sub_size), color = XColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 10.dp))
            listOf(0.045f to "A", 0.0533f to "A+", 0.065f to "A++", 0.08f to "A+++").forEach { (v, l) ->
                TextTab(l, size == v) { size = v; PlayerPrefs.subSize = v; apply() }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(stringResource(R.string.sub_style), color = XColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 10.dp))
            }
            items(listOf("outline" to R.string.sub_style_outline, "box" to R.string.sub_style_background, "yellow" to R.string.sub_style_yellow)) { (v, l) ->
                TextTab(stringResource(l), style == v) { style = v; PlayerPrefs.subStyle = v; apply() }
            }
            item {
                Text(stringResource(R.string.sub_position), color = XColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp, top = 10.dp))
            }
            items(listOf(0.08f to "▁", 0.18f to "▃")) { (v, l) ->
                TextTab(l, bottom == v) { bottom = v; PlayerPrefs.subBottom = v; apply() }
            }
        }
    }
}
