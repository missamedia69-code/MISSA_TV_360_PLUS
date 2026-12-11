package com.missax.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.missax.R
import com.missax.core.player.XPlayer
import kotlinx.coroutines.delay

/**
 * Barre du lecteur sur TV (films et séries), affichée par OK : nom, source, heure, avancement,
 * temps restant et boutons. [buttons] faux = simple rappel (début de lecture, avance rapide).
 * [onTab] ouvre le menu du lecteur sur l'onglet demandé (0 sources, 1 qualité, 2 audio, 3 sous-titres).
 */
@Composable
fun TvPlayerBar(title: String, detail: String?, buttons: Boolean, onNext: (() -> Unit)?, onDownload: (() -> Unit)?, onTab: (Int) -> Unit) {
    val context = LocalContext.current
    var position by remember { mutableLongStateOf(XPlayer.position()) }
    var duration by remember { mutableLongStateOf(XPlayer.duration()) }
    var playing by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            position = XPlayer.position(); duration = XPlayer.duration(); playing = XPlayer.player(context).playWhenReady
            delay(300)
        }
    }
    val left = (duration - position).coerceAtLeast(0)
    val clock = android.text.format.DateFormat.getTimeFormat(context)
    Box(Modifier.fillMaxSize()) {
        if (buttons) Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .padding(horizontal = 48.dp).padding(top = 28.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.End,
        ) { Text(clock.format(position.let { java.util.Date() }), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000), Color(0xF2000000))))
                .padding(horizontal = 48.dp).padding(top = 70.dp, bottom = 28.dp),
        ) {
            Text(title, color = Color.White, fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, color = Color(0xFFB0B8C4), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            if (duration > 0) {
                SeekLine(position.toFloat() / duration, focusable = buttons, Modifier.padding(top = 12.dp))
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(formatTime(position) + " / " + formatTime(duration), color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(
                        stringResource(R.string.time_remaining, formatTime(left)) + "  ·  " +
                            stringResource(R.string.ends_at, clock.format(java.util.Date(System.currentTimeMillis() + left))),
                        color = Color(0xFFB0B8C4), fontSize = 14.sp,
                    )
                }
            }
            if (buttons) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BarButton(R.drawable.ic_rewind, null) { XPlayer.seekBy(-PlayerPrefs.seekMs) }
                    BarButton(if (playing) R.drawable.ic_pause else R.drawable.ic_play, null, Modifier.focusRequester(focus), primary = true) { XPlayer.toggle() }
                    BarButton(R.drawable.ic_forward, null) { XPlayer.seekBy(PlayerPrefs.seekMs) }
                    if (onNext != null) BarButton(R.drawable.ic_skip_next, stringResource(R.string.next_episode_short), onClick = onNext)
                    Spacer(Modifier.weight(1f))
                    BarButton(null, stringResource(R.string.menu_audio)) { onTab(2) }
                    BarButton(null, stringResource(R.string.menu_subtitles)) { onTab(3) }
                    BarButton(null, stringResource(R.string.menu_quality)) { onTab(1) }
                    BarButton(null, stringResource(R.string.menu_sources)) { onTab(0) }
                    if (onDownload != null) BarButton(R.drawable.ic_download, null, onClick = onDownload)
                }
            }
        }
    }
}

/** Avancement ; avec le focus, gauche et droite avancent de plus en plus vite. */
@Composable
private fun SeekLine(fraction: Float, focusable: Boolean, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxWidth().height(18.dp).then(
            if (!focusable) Modifier else Modifier.onFocusChanged { focused = it.isFocused }.onKeyEvent { e ->
                val way = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onKeyEvent false }
                if (e.type == KeyEventType.KeyDown) {
                    val times = 1 + (e.nativeKeyEvent.repeatCount / 6).coerceAtMost(5)
                    XPlayer.seekBy(way * times * PlayerPrefs.seekMs)
                }
                true
            }.focusable(),
        ),
        contentAlignment = Alignment.CenterStart,
    ) {
        val f = fraction.coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().height(if (focused) 8.dp else 5.dp).clip(CircleShape).background(Color(0x4DFFFFFF))) {
            Box(Modifier.fillMaxWidth(f).height(8.dp).background(XColors.Accent))
        }
        if (focused) Row(Modifier.fillMaxWidth(f.coerceAtLeast(0.012f)), horizontalArrangement = Arrangement.End) {
            Box(Modifier.size(18.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
private fun BarButton(icon: Int?, label: String?, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val tint = if (primary) XColors.OnAccent else Color.White
    Row(
        modifier.height(44.dp).focusCard(shape, onClick = onClick)
            .background(if (primary) XColors.Accent else Color(0x26FFFFFF)).border(1.dp, Color(0x1FFFFFFF), shape)
            .padding(horizontal = if (label != null) 16.dp else if (primary) 22.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) XIcon(icon, tint, size = 22)
        if (label != null) Text(label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
