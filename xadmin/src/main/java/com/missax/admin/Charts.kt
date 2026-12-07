package com.missax.admin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Une série d'une courbe. */
class Series(val label: String, val color: Color, val values: List<Long>)

/**
 * Courbes sur une période (30 jours, 48 h…). Un doigt posé ou glissé sur la courbe affiche les
 * chiffres du point.
 */
@Composable
fun LineChart(labels: List<String>, series: List<Series>, format: (Long) -> String = Fmt::n) {
    val count = labels.size
    if (count == 0) return
    var sel by remember(count) { mutableIntStateOf(count - 1) }
    val max = (series.flatMap { it.values }.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(labels[sel], color = C.Muted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            series.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dot(s.color)
                    Text("${s.label} : ${format(s.values.getOrElse(sel) { 0 })}", color = C.Text, fontSize = 13.sp)
                }
            }
        }
        val pick: (Float, Float) -> Unit = { x, w -> sel = ((x / w) * (count - 1) + 0.5f).toInt().coerceIn(0, count - 1) }
        Canvas(
            Modifier.fillMaxWidth().height(150.dp)
                .pointerInput(count) { detectTapGestures { pick(it.x, size.width.toFloat()) } }
                .pointerInput(count) { detectDragGestures { c, _ -> pick(c.position.x, size.width.toFloat()) } },
        ) {
            val w = size.width
            val h = size.height
            for (i in 0..3) {
                val y = h * i / 3f
                drawLine(C.Line, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }
            val step = if (count > 1) w / (count - 1) else w
            series.forEach { s ->
                val path = Path()
                s.values.forEachIndexed { i, v ->
                    val x = i * step
                    val y = h - (v.toFloat() / max) * (h - 6f) - 3f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, s.color, style = Stroke(width = 4f))
            }
            val x = sel * step
            drawLine(C.Muted, Offset(x, 0f), Offset(x, h), strokeWidth = 2f)
            series.forEach { s ->
                val v = s.values.getOrElse(sel) { 0 }
                drawCircle(s.color, 7f, Offset(x, h - (v.toFloat() / max) * (h - 6f) - 3f))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(labels.first(), color = C.Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(labels.last(), color = C.Muted, fontSize = 11.sp)
        }
    }
}

/** Histogramme vertical (heures de la journée…). Un doigt posé sur une barre affiche son chiffre. */
@Composable
fun Columns(labels: List<String>, values: List<Long>, color: Color = C.Blue) {
    if (values.isEmpty()) return
    var sel by remember(values.size) { mutableIntStateOf(values.indices.maxByOrNull { values[it] } ?: 0) }
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${labels[sel]} : ${Fmt.n(values[sel])}", color = C.Text, fontSize = 13.sp)
        Canvas(
            Modifier.fillMaxWidth().height(110.dp).pointerInput(values.size) {
                detectTapGestures { sel = (it.x / size.width * values.size).toInt().coerceIn(0, values.size - 1) }
            },
        ) {
            val bw = size.width / values.size
            values.forEachIndexed { i, v ->
                val bh = (v.toFloat() / max) * size.height
                drawRect(
                    if (i == sel) C.Accent else color,
                    topLeft = Offset(i * bw + bw * 0.15f, size.height - bh),
                    size = androidx.compose.ui.geometry.Size(bw * 0.7f, bh.coerceAtLeast(2f)),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(labels.first(), color = C.Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(labels.last(), color = C.Muted, fontSize = 11.sp)
        }
    }
}

/** Classement en barres horizontales (pays, provenance, modèles). */
@Composable
fun Ranking(rows: List<Pair<String, Long>>, color: Color = C.Blue, limit: Int = 10) {
    val shown = rows.take(limit)
    val max = (shown.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { (label, n) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = C.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(110.dp))
                Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(C.Raised)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(n.toFloat() / max).clip(RoundedCornerShape(4.dp)).background(color))
                }
                Text(Fmt.n(n), color = C.Muted, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
            }
        }
        if (shown.isEmpty()) Text("Aucune donnée.", color = C.Muted, fontSize = 13.sp)
    }
}
