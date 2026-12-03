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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.core.live.Channel
import com.missax.core.live.LiveTv
import com.missax.core.player.Links.toSource
import com.missax.core.player.XPlayer

/** Ouvre le lecteur sur [channel] ; [list] sert au zapping (chaîne suivante / précédente). */
fun playChannel(channel: Channel, list: List<Channel>) {
    LiveZap.setList(list)
    Nav.open(Screen.Player(zap = list))
    LiveZap.tune(channel)
}

/** Chaîne en cours et liste de zapping. */
object LiveZap {
    var list: List<Channel> = emptyList()
        private set
    var current by mutableStateOf<Channel?>(null)
        private set
    lateinit var appContext: android.content.Context

    fun setList(channels: List<Channel>) { list = channels }

    fun tune(channel: Channel) {
        current = channel
        XPlayer.play(appContext, channel.name, listOf(channel.toSource()))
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

@Composable
fun LiveScreen() {
    val state by LiveTv.state.collectAsState()
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val channels = remember(state.channels, group) {
        if (group == null) state.channels else state.channels.filter { it.group == group }
    }
    if (state.channels.isEmpty()) {
        Message(stringResource(R.string.loading))
        return
    }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.width(220.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, end = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                GroupItem(stringResource(R.string.all_channels), state.channels.size, group == null) { group = null }
            }
            items(state.groups) { g ->
                GroupItem(g, null, group == g) { group = g }
            }
        }
        Column(Modifier.fillMaxSize()) {
            Text(
                stringResource(R.string.channel_count, channels.size),
                color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(channels, key = { it.number }) { ch ->
                    ChannelCard(ch) { playChannel(ch, channels) }
                }
            }
        }
    }
}

@Composable
private fun GroupItem(name: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        if (count != null) "$name ($count)" else name,
        color = if (selected) XColors.Text else XColors.TextDim,
        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .focusCard(shape, onClick = onClick)
            .background(if (selected) XColors.Accent else XColors.Surface, shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

@Composable
private fun ChannelCard(ch: Channel, onClick: () -> Unit) {
    Column(
        Modifier.focusCard(onClick = onClick).background(XColors.Surface).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
            if (ch.logo != null) {
                AsyncImage(ch.logo, ch.name, contentScale = ContentScale.Fit, modifier = Modifier.size(110.dp, 60.dp))
            } else {
                Text(ch.name.take(3).uppercase(), color = XColors.TextDim, fontSize = 22.sp)
            }
        }
        Text(
            "${ch.number}  ${ch.name}", color = XColors.Text, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
    }
}
