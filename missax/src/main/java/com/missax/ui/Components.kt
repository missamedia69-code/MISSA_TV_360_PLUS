package com.missax.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import com.missax.core.catalog.XItem
import com.missax.core.catalog.XRow

/** Élément cliquable qui grossit et s'entoure de rouge quand il a le focus (télécommande). */
fun Modifier.focusCard(
    shape: RoundedCornerShape = RoundedCornerShape(10.dp),
    ring: Color = XColors.Accent,
    onClick: () -> Unit,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "focus")
    this
        .scale(scale)
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .border(if (focused) 3.dp else 0.dp, if (focused) ring else Color.Transparent, shape)
        .clickable(onClick = onClick)
}

/** Image avec les en-têtes HTTP demandés par la source. */
@Composable
fun posterRequest(url: String, headers: Map<String, String>?): Any {
    if (headers.isNullOrEmpty()) return url
    val context = LocalPlatformContext.current
    return remember(url, headers) {
        ImageRequest.Builder(context)
            .data(url)
            .httpHeaders(NetworkHeaders.Builder().apply { headers.forEach { (k, v) -> set(k, v) } }.build())
            .build()
    }
}

@Composable
fun PosterCard(item: XItem, horizontal: Boolean, onClick: () -> Unit) {
    val width = if (horizontal) 220.dp else 128.dp
    Column(Modifier.width(width)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (horizontal) 16f / 9f else 2f / 3f)
                .focusCard(onClick = onClick)
                .background(XColors.Surface),
        ) {
            if (item.poster != null) {
                AsyncImage(
                    model = posterRequest(item.poster, item.posterHeaders),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    item.name, color = XColors.TextDim, fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                )
            }
        }
        Text(
            item.name, color = XColors.Text, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp),
        )
    }
}

@Composable
fun RowSection(row: XRow, onItem: (XItem) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            buildString { append(row.title); append("  ·  "); append(row.source) },
            color = XColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 24.dp, bottom = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(row.items, key = { it.apiName + it.url }) { item ->
                PosterCard(item, row.horizontal) { onItem(item) }
            }
        }
    }
}

@Composable
fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            // Contour blanc sur une pastille rouge, sinon le focus ne se voit pas.
            .focusCard(shape, if (selected) Color.White else XColors.Accent, onClick)
            .background(if (selected) XColors.Accent else XColors.SurfaceHigh, shape)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(text, color = Color.White, fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
fun Message(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = XColors.TextDim, fontSize = 17.sp, modifier = Modifier.padding(32.dp))
    }
}
