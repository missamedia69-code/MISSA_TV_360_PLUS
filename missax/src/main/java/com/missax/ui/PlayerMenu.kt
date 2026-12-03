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
fun PlayerMenu(live: Boolean, view: PlayerView?, onClose: () -> Unit) {
    val context = LocalContext.current
    val player = remember { XPlayer.player(context) }
    val state by XPlayer.state.collectAsState()
    val tabs = if (live) listOf(Tab.SOURCES, Tab.QUALITY, Tab.AUDIO, Tab.FORMAT) else Tab.entries
    var tab by remember { mutableStateOf(tabs.first()) }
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
        Tab.SOURCES -> listOfNotNull(
                // Télécharger en tête du menu : seul chemin sûr à la télécommande sur TV.
                state.meta?.takeIf { !live && !com.missax.core.Profiles.kidsMode && com.missax.core.downloads.Downloads.canDownload(it, state.current) }?.let { m ->
                    val have = com.missax.core.downloads.Downloads.items.value.any { it.id == com.missax.core.downloads.Downloads.idFor(m) }
                    Choice(if (have) "✓  " + stringResource(R.string.dl_added) else "⬇  " + stringResource(R.string.dl_download), have) {
                        val src = state.current
                        if (!have && src != null) {
                            com.missax.core.downloads.Downloads.add(context, m, src)
                            android.widget.Toast.makeText(context, context.getString(R.string.dl_queued, m.title), android.widget.Toast.LENGTH_SHORT).show()
                        }
                        onClose()
                    }
                },
            ) + state.sources.mapIndexed { i, s -> Choice(s.label, i == state.index) { XPlayer.selectSource(context, i) } } +
            listOfNotNull(if (state.meta != null) Choice("↻  " + stringResource(R.string.reload_links), false) { Links.reload(context); onClose() } else null)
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

    TvDialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp)
                .background(XColors.Surface, RoundedCornerShape(16.dp)).padding(18.dp),
        ) {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tabs) { t ->
                    Pill(stringResource(t.label), t == tab, if (t == tabs.first()) Modifier.focusRequester(first) else Modifier) { tab = t }
                }
            }
            if (tab == Tab.SUBTITLES) SubtitleStyle(view)
            LazyColumn(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (choices.isEmpty()) item {
                    Text(stringResource(R.string.no_tracks), color = XColors.TextDim, fontSize = 15.sp, modifier = Modifier.padding(8.dp))
                }
                items(choices) { c ->
                    Pill((if (c.selected) "✓  " else "") + c.label, c.selected, Modifier.fillMaxWidth()) {
                        c.action()
                        refresh++
                    }
                }
            }
        }
    }
}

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
                Pill(l, size == v) { size = v; PlayerPrefs.subSize = v; apply() }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(stringResource(R.string.sub_style), color = XColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 10.dp))
            }
            items(listOf("outline" to R.string.sub_style_outline, "box" to R.string.sub_style_background, "yellow" to R.string.sub_style_yellow)) { (v, l) ->
                Pill(stringResource(l), style == v) { style = v; PlayerPrefs.subStyle = v; apply() }
            }
            item {
                Text(stringResource(R.string.sub_position), color = XColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp, top = 10.dp))
            }
            items(listOf(0.08f to "▁", 0.18f to "▃")) { (v, l) ->
                Pill(l, bottom == v) { bottom = v; PlayerPrefs.subBottom = v; apply() }
            }
        }
    }
}
