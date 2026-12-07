package com.missax.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------------ couleurs

object C {
    val Bg = Color(0xFF0B0F17)
    val Surface = Color(0xFF111827)
    val Raised = Color(0xFF1F2937)
    val Line = Color(0xFF2B3546)
    val Text = Color(0xFFF3F4F6)
    val Muted = Color(0xFF9CA3AF)
    val Accent = Color(0xFFFACC15)
    val OnAccent = Color(0xFF0B0F17)
    val Blue = Color(0xFF3B82F6)
    val Green = Color(0xFF22C55E)
    val Orange = Color(0xFFF97316)
    val Red = Color(0xFFEF4444)
    val Purple = Color(0xFFA855F7)
}

@Composable
fun AdminTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.Accent, onPrimary = C.OnAccent, background = C.Bg, surface = C.Surface,
            onBackground = C.Text, onSurface = C.Text, surfaceVariant = C.Raised, outline = C.Line, error = C.Red,
        ),
        content = content,
    )
}

// ------------------------------------------------------------------ formats

/** Pays d'un code ISO à 2 lettres (vu par Cloudflare) : drapeau et nom en français. */
object Pays {
    fun flag(cc: String): String {
        val c = cc.trim().uppercase()
        if (c.length != 2 || !c.all { it in 'A'..'Z' }) return "\uD83C\uDF10"
        return String(Character.toChars(0x1F1E6 + (c[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (c[1] - 'A')))
    }
    fun name(cc: String): String {
        val c = cc.trim().uppercase()
        if (c.length != 2 || !c.all { it in 'A'..'Z' }) return "Pays inconnu"
        return Locale("", c).getDisplayCountry(Locale.FRENCH).replaceFirstChar { it.uppercase() }.ifBlank { c }
    }
    fun label(cc: String) = flag(cc) + " " + name(cc)
}

object Fmt {
    private val fr = Locale.FRENCH
    fun n(v: Long): String = NumberFormat.getIntegerInstance(fr).format(v)
    fun fcfa(v: Long) = n(v) + " FCFA"
    fun date(ms: Long): String = if (ms <= 0) "—" else SimpleDateFormat("d MMM yyyy", fr).format(Date(ms))
    fun dateTime(ms: Long): String = if (ms <= 0) "—" else SimpleDateFormat("d MMM yyyy à HH:mm", fr).format(Date(ms))

    /** « il y a 3 h », « dans 5 j ». */
    fun ago(ms: Long, now: Long = System.currentTimeMillis()): String {
        if (ms <= 0) return "—"
        val d = now - ms
        val a = kotlin.math.abs(d)
        val s = when {
            a < 60_000 -> return "à l'instant"
            a < 3_600_000 -> "${a / 60_000} min"
            a < 86_400_000 -> "${a / 3_600_000} h"
            else -> "${a / 86_400_000} j"
        }
        return if (d >= 0) "il y a $s" else "dans $s"
    }

    fun days(ms: Long) = Math.round(ms / 86_400_000.0)
}

fun toast(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()

fun copy(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("MISSA", text))
    toast(ctx, "Copié : $text")
}

fun open(ctx: Context, uri: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { toast(ctx, "Aucune appli pour ouvrir ce lien.") }
}

// ------------------------------------------------------------------ chargement

class Load<T>(val data: T?, val error: String?, val loading: Boolean, val reload: () -> Unit)

/** Charge [fetch] à l'ouverture et à chaque [Load.reload]. */
@Composable
fun <T> rememberLoad(vararg keys: Any?, fetch: suspend () -> T): Load<T> {
    var tick by remember { mutableIntStateOf(0) }
    var data by remember(*keys) { mutableStateOf<T?>(null) }
    var error by remember(*keys) { mutableStateOf<String?>(null) }
    var loading by remember(*keys) { mutableStateOf(true) }
    LaunchedEffect(tick, *keys) {
        loading = true
        try {
            data = fetch(); error = null
        } catch (e: Exception) {
            error = e.message ?: "Erreur"
        }
        loading = false
    }
    return Load(data, error, loading) { tick++ }
}

/** Liste défilante avec état de chargement et d'erreur. */
@Composable
fun <T> Screen(load: Load<T>, content: LazyListScope.(T) -> Unit) {
    val d = load.data
    when {
        d != null -> LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (load.error != null) item { ErrorBox(load.error, load.reload) }
            content(d)
        }
        load.error != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            ErrorBox(load.error, load.reload)
        }
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Accent) }
    }
}

@Composable
fun ErrorBox(text: String, retry: () -> Unit) {
    Panel {
        Text(text, color = C.Red, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        Btn("Réessayer", Modifier.fillMaxWidth(), onClick = retry)
    }
}

// ------------------------------------------------------------------ éléments

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Surface)
            .border(1.dp, C.Line, RoundedCornerShape(14.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
fun Title(text: String, sub: String? = null) {
    Column(Modifier.padding(top = 6.dp)) {
        Text(text, color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (sub != null) Text(sub, color = C.Muted, fontSize = 13.sp)
    }
}

@Composable
fun Line(label: String, value: String, color: Color = C.Text) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, color = C.Muted, fontSize = 14.sp, modifier = Modifier.width(130.dp))
        Text(value, color = color, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

/** Chiffre clé dans une case. */
@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = C.Text, sub: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(C.Surface).border(1.dp, C.Line, RoundedCornerShape(12.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(12.dp),
    ) {
        Text(value, color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = C.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (sub != null) Text(sub, color = C.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Grille régulière (sans défilement propre) : [columns] cases par ligne. */
@Composable
fun Grid(count: Int, columns: Int = 2, gap: Int = 10, cell: @Composable (Int, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(gap.dp)) {
        for (row in 0 until (count + columns - 1) / columns) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
                for (c in 0 until columns) {
                    val i = row * columns + c
                    if (i < count) cell(i, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, color: Color = C.Accent, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color, contentColor = if (color == C.Accent || color == C.Green) C.OnAccent else Color.White,
        ),
    ) { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun Ghost(text: String, modifier: Modifier = Modifier, color: Color = C.Text, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
    ) { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    lines: Int = 1, number: Boolean = false, hint: String? = null,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.fillMaxWidth(),
        label = { Text(label) }, placeholder = hint?.let { { Text(it, color = C.Muted) } },
        singleLine = lines == 1, minLines = lines,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Accent, focusedLabelColor = C.Accent, cursorColor = C.Accent),
    )
}

/** Choix parmi quelques options, rangées en grille (pas de rangée de pastilles). */
@Composable
fun Choice(options: List<Pair<String, String>>, selected: String, columns: Int = 3, onSelect: (String) -> Unit) {
    Grid(options.size, columns, gap = 8) { i, m ->
        val (key, label) = options[i]
        val on = key == selected
        Box(
            m.height(44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) C.Accent else C.Raised)
                .clickable { onSelect(key) }.padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = if (on) C.OnAccent else C.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

/** Petite étiquette d'état (une seule par ligne, jamais une rangée). */
@Composable
fun Tag(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(color))

@Composable
fun Confirm(title: String, text: String, ok: String, danger: Boolean = false, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Surface,
        title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onOk() }) { Text(ok, color = if (danger) C.Red else C.Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = C.Muted) } },
    )
}

/** Résultat brut d'un appareil (/admin/devices) : état lisible et couleur. */
fun stateOf(o: JSONObject): Pair<String, Color> = when {
    o.optBoolean("banned") -> "Bloqué par vous" to C.Red
    else -> when (o.str("state")) {
        "subscribed" -> "Abonné" to C.Green
        "grace" -> "Délai de grâce" to C.Orange
        "trial" -> "En essai" to C.Blue
        else -> "Sans abonnement" to C.Muted
    }
}
