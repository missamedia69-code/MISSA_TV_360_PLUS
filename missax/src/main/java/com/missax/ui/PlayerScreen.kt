package com.missax.ui

import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.XKeys
import com.missax.core.live.Channel
import com.missax.core.player.XPlayer
import kotlinx.coroutines.delay

/**
 * Lecteur plein écran. En TV en direct : zapping haut / bas (ou CH+ / CH-), numéro de chaîne
 * tapé sur la télécommande, bandeau d'info (numéro, logo, nom, catégorie).
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(zap: List<Channel>?) {
    val context = LocalContext.current
    val state by XPlayer.state.collectAsState()
    val live = zap != null
    val channel = if (live) LiveZap.current else null

    var banner by remember { mutableIntStateOf(0) } // incrémenté = bandeau ré-affiché
    var bannerVisible by remember { mutableStateOf(true) }
    var typed by remember { mutableStateOf("") }
    var view by remember { mutableStateOf<PlayerView?>(null) }

    LaunchedEffect(banner, channel) {
        bannerVisible = true
        delay(4_000)
        bannerVisible = false
    }
    // Numéro tapé : la chaîne change 1,5 s après le dernier chiffre.
    LaunchedEffect(typed) {
        if (typed.isEmpty()) return@LaunchedEffect
        delay(1_500)
        typed.toIntOrNull()?.let { LiveZap.jump(it) }
        typed = ""
    }

    DisposableEffect(live) {
        XKeys.handler = handler@{ event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@handler false
            val controllerShown = view?.isControllerFullyVisible == true
            when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP -> if (live) { LiveZap.step(+1); banner++; true } else false
                KeyEvent.KEYCODE_CHANNEL_DOWN -> if (live) { LiveZap.step(-1); banner++; true } else false
                KeyEvent.KEYCODE_DPAD_UP -> if (live && !controllerShown) { LiveZap.step(+1); banner++; true } else false
                KeyEvent.KEYCODE_DPAD_DOWN -> if (live && !controllerShown) { LiveZap.step(-1); banner++; true } else false
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!live && !controllerShown) { XPlayer.seekBy(-10_000); true } else false
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!live && !controllerShown) { XPlayer.seekBy(10_000); true } else false
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (live) {
                    typed = (typed + (event.keyCode - KeyEvent.KEYCODE_0)).takeLast(5); true
                } else false
                KeyEvent.KEYCODE_INFO -> { banner++; true }
                else -> false
            }
        }
        onDispose { XKeys.handler = null }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = XPlayer.player(ctx)
                    keepScreenOn = true
                    setShowSubtitleButton(true)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                        if (v == android.view.View.VISIBLE) banner++
                    })
                    view = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.player = null },
        )

        if (state.sources.isEmpty() && !state.failed) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        if (state.failed) {
            Text(
                stringResource(R.string.all_failed), color = Color.White, fontSize = 18.sp,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0xCC000000), RoundedCornerShape(8.dp)).padding(18.dp),
            )
        }

        if (bannerVisible || typed.isNotEmpty()) {
            if (live && channel != null) {
                ChannelBanner(channel, typed, Modifier.align(Alignment.TopStart))
                Column(
                    Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ZapButton("▲") { LiveZap.step(+1); banner++ }
                    ZapButton("▼") { LiveZap.step(-1); banner++ }
                }
            } else if (!live) {
                Column(
                    Modifier.align(Alignment.TopStart).padding(24.dp)
                        .background(Color(0x99000000), RoundedCornerShape(8.dp)).padding(14.dp),
                ) {
                    Text(state.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    state.notice?.let { Text(it, color = XColors.TextDim, fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun ChannelBanner(ch: Channel, typed: String, modifier: Modifier) {
    Row(
        modifier.padding(24.dp).background(Color(0xCC000000), RoundedCornerShape(10.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            typed.ifEmpty { ch.number.toString() }, color = XColors.Accent,
            fontSize = 30.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(end = 16.dp),
        )
        if (ch.logo != null) {
            AsyncImage(ch.logo, null, modifier = Modifier.size(72.dp, 44.dp).padding(end = 14.dp))
        }
        Column {
            Text(ch.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(ch.group, ch.country).joinToString(" · ") + "   " + stringResource(R.string.zap_hint),
                color = XColors.TextDim, fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun ZapButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.size(56.dp).focusCard(shape, onClick = onClick).background(Color(0x99000000), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 22.sp)
    }
}
