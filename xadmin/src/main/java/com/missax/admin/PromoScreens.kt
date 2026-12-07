package com.missax.admin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private val UNIVERSES = listOf(
    "home" to "Accueil", "films" to "Films", "series" to "Séries", "documentaries" to "Docs",
    "shorts" to "Shorts", "kids" to "Enfants", "live_tv" to "TV direct", "sports" to "Sports",
    "music" to "Musique", "podcasts" to "Podcasts", "radio" to "Radio", "games" to "Jeux",
)
private val ACTIONS = listOf(
    "none" to "Aucune", "url" to "Lien web", "universe" to "Univers",
    "search" to "Recherche", "channel" to "Chaîne TV", "subscribe" to "S'abonner",
)
private val AUDIENCES = listOf("all" to "Tous", "trial" to "En essai", "subscribed" to "Abonnés", "unpaid" to "Non payés")

private fun imageUrl(p: JSONObject, kind: String) = "${Api.BASE}/promo-image/${p.num("id")}/$kind?v=${p.num("updated_at")}"

/** Corps complet d'une bannière existante (le serveur remplace tous les champs). */
private fun bodyOf(p: JSONObject) = JSONObject()
    .put("id", p.num("id")).put("title", p.str("title")).put("subtitle", p.str("subtitle")).put("cta", p.str("cta"))
    .put("textInImage", p.optInt("text_in_image") == 1).put("action", p.str("action")).put("actionValue", p.str("action_value"))
    .put("universes", JSONArray(p.str("universes").split(",").filter { it.isNotBlank() })).put("lang", p.str("lang"))
    .put("audience", p.str("audience")).put("position", p.optInt("position", 2)).put("priority", p.optInt("priority", 50))
    .put("startsAt", p.num("starts_at")).put("endsAt", p.num("ends_at")).put("active", p.optInt("active") == 1)

@Composable
fun PromosScreen(nav: Nav) {
    val act = rememberAction()
    val load = rememberLoad { Api.get("/admin/promos") }
    var confirmDel by remember { mutableStateOf<JSONObject?>(null) }
    Screen(load) { r ->
        val now = r.num("now")
        item {
            Text("Bannières du carrousel de MISSA X TV, par univers, langue et public.", color = C.Muted, fontSize = 14.sp)
        }
        item { Btn("+ Nouvelle bannière", Modifier.fillMaxWidth()) { nav.go(Page.PromoEdit(null)) } }
        val list = r.list("promos")
        if (list.isEmpty()) item { Panel { Text("Aucune bannière pour l'instant.", color = C.Muted) } }
        list.forEach { p ->
            item(key = p.num("id")) {
                val active = p.optInt("active") == 1
                val ended = p.num("ends_at") in 1 until now
                val waiting = p.num("starts_at") > now
                Panel {
                    AsyncImage(
                        model = imageUrl(p, "wide"), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 6f).clip(RoundedCornerShape(10.dp)).background(C.Raised),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.str("title").ifBlank { "(texte dans l'image)" }, color = C.Text, fontWeight = FontWeight.Bold,
                            fontSize = 16.sp, modifier = Modifier.weight(1f))
                        when {
                            !active -> Tag("En pause", C.Muted)
                            ended -> Tag("Terminée", C.Muted)
                            waiting -> Tag("Programmée", C.Blue)
                            else -> Tag("En ligne", C.Green)
                        }
                    }
                    val views = p.num("views")
                    val clicks = p.num("clicks")
                    Text("${Fmt.n(views)} affichages · ${Fmt.n(clicks)} clics" +
                        if (views > 0) " · ${"%.1f".format(clicks * 100.0 / views)} %" else "", color = C.Accent, fontSize = 13.sp)
                    Text(p.str("universes").split(",").mapNotNull { u -> UNIVERSES.firstOrNull { it.first == u }?.second }.joinToString(", ") +
                        " · " + (AUDIENCES.firstOrNull { it.first == p.str("audience") }?.second ?: "Tous") +
                        " · " + when (p.str("lang")) { "fr" -> "FR"; "en" -> "EN"; else -> "FR + EN" } +
                        " · place ${p.optInt("position")}", color = C.Muted, fontSize = 12.sp)
                    if (p.num("ends_at") > 0) Text("Jusqu'au ${Fmt.dateTime(p.num("ends_at"))}", color = C.Muted, fontSize = 12.sp)
                    Grid(3, 3, gap = 8) { i, m ->
                        when (i) {
                            0 -> Ghost("Modifier", m) { nav.go(Page.PromoEdit(p)) }
                            1 -> Ghost(if (active) "Pause" else "Remettre", m) {
                                act { Api.post("/admin/promos", bodyOf(p).put("active", !active)); load.reload(); if (active) "Bannière en pause." else "Bannière remise en ligne." }
                            }
                            else -> Ghost("Supprimer", m, C.Red) { confirmDel = p }
                        }
                    }
                }
            }
        }
    }
    confirmDel?.let { p ->
        Confirm("Supprimer la bannière ?", "Ses images et ses chiffres sont effacés.", "Supprimer", true, { confirmDel = null }) {
            act { Api.post("/admin/promos/delete", JSONObject().put("id", p.num("id"))); load.reload(); "Bannière supprimée." }
        }
    }
}

/** Image choisie, réduite et compressée (600 Ko au plus côté serveur). */
private class Picked(val dataUrl: String, val preview: Bitmap)

private suspend fun pick(ctx: Context, uri: Uri, maxWidth: Int): Picked? = withContext(Dispatchers.IO) {
    runCatching {
        val src = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return@runCatching null
        val bmp = if (src.width > maxWidth) Bitmap.createScaledBitmap(src, maxWidth, src.height * maxWidth / src.width, true) else src
        var q = 85
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, q, out)
            bytes = out.toByteArray()
            q -= 10
        } while (bytes.size > 580 * 1024 && q > 30)
        Picked("data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP), bmp)
    }.getOrNull()
}

@Composable
fun PromoEditScreen(nav: Nav, promo: JSONObject?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val act = rememberAction()
    var title by remember { mutableStateOf(promo.str("title")) }
    var subtitle by remember { mutableStateOf(promo.str("subtitle")) }
    var cta by remember { mutableStateOf(promo.str("cta")) }
    var textInImage by remember { mutableStateOf(promo?.optInt("text_in_image") == 1) }
    var action by remember { mutableStateOf(promo.str("action").ifBlank { "none" }) }
    var actionValue by remember { mutableStateOf(promo.str("action_value")) }
    val universes = remember { mutableStateListOf(*(promo.str("universes").ifBlank { "home" }.split(",").filter { it.isNotBlank() }.toTypedArray())) }
    var lang by remember { mutableStateOf(promo.str("lang").ifBlank { "all" }) }
    var audience by remember { mutableStateOf(promo.str("audience").ifBlank { "all" }) }
    var position by remember { mutableStateOf((promo?.optInt("position") ?: 2).toString()) }
    var priority by remember { mutableStateOf((promo?.optInt("priority") ?: 50).toString()) }
    var duration by remember { mutableStateOf(if (promo == null) "30" else "keep") }
    var wide by remember { mutableStateOf<Picked?>(null) }
    var mobile by remember { mutableStateOf<Picked?>(null) }
    var removeMobile by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val pickWide = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { wide = pick(ctx, uri, 1920) ?: run { toast(ctx, "Image illisible."); null } }
    }
    val pickMobile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { mobile = pick(ctx, uri, 1080) ?: run { toast(ctx, "Image illisible."); null }; removeMobile = false }
    }

    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 40.dp), verticalArrangement = Gap) {
        item {
            Panel {
                Title("Image large", "TV et tablette, format 16:6 conseillé (1920 × 720)")
                val w = wide
                when {
                    w != null -> Image(w.preview.asImageBitmap(), null, Modifier.fillMaxWidth().aspectRatio(16f / 6f).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                    promo != null -> AsyncImage(imageUrl(promo, "wide"), null, Modifier.fillMaxWidth().aspectRatio(16f / 6f).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                }
                Ghost(if (wide == null && promo == null) "Choisir l'image" else "Changer l'image", Modifier.fillMaxWidth()) { pickWide.launch("image/*") }
            }
        }
        item {
            Panel {
                Title("Image téléphone (facultative)", "Format 16:9 conseillé (1080 × 608). Sinon l'image large est utilisée.")
                val m = mobile
                when {
                    m != null -> Image(m.preview.asImageBitmap(), null, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                    promo != null && promo.optInt("has_mobile") == 1 && !removeMobile ->
                        AsyncImage(imageUrl(promo, "mobile"), null, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                }
                Grid(2, 2, gap = 8) { i, mod ->
                    if (i == 0) Ghost("Choisir", mod) { pickMobile.launch("image/*") }
                    else Ghost("Retirer", mod, C.Red, enabled = mobile != null || (promo?.optInt("has_mobile") == 1 && !removeMobile)) {
                        mobile = null; removeMobile = true
                    }
                }
            }
        }
        item {
            Panel {
                Title("Texte")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(textInImage, { textInImage = it }, colors = CheckboxDefaults.colors(checkedColor = C.Accent, checkmarkColor = C.OnAccent))
                    Text("Le texte est déjà dans l'image", color = C.Text)
                }
                if (!textInImage) {
                    Field("Titre", title, { title = it.take(80) })
                    Field("Sous-titre", subtitle, { subtitle = it.take(160) }, lines = 2)
                }
                Field("Texte du bouton", cta, { cta = it.take(30) }, hint = "Découvrir, S'abonner…")
            }
        }
        item {
            Panel {
                Title("Au clic")
                Choice(ACTIONS, action) { action = it }
                when (action) {
                    "url" -> Field("Lien", actionValue, { actionValue = it.trim() }, hint = "https://…")
                    "universe" -> Choice(UNIVERSES, actionValue, 3) { actionValue = it }
                    "search" -> Field("Recherche lancée", actionValue, { actionValue = it })
                    "channel" -> Field("Nom de la chaîne TV", actionValue, { actionValue = it })
                }
            }
        }
        item {
            Panel {
                Title("Où l'afficher", "Univers (plusieurs possibles)")
                Grid(UNIVERSES.size, 3, gap = 8) { i, m ->
                    val (k, label) = UNIVERSES[i]
                    val on = k in universes
                    Box(
                        m.clip(RoundedCornerShape(10.dp)).background(if (on) C.Accent else C.Raised)
                            .clickable { if (on) universes.remove(k) else universes.add(k) },
                        contentAlignment = Alignment.Center,
                    ) { Text(label, color = if (on) C.OnAccent else C.Text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp)) }
                }
                Text("Public", color = C.Muted, fontSize = 13.sp)
                Choice(AUDIENCES, audience, 2) { audience = it }
                Text("Langue", color = C.Muted, fontSize = 13.sp)
                Choice(listOf("all" to "FR + EN", "fr" to "Français", "en" to "Anglais"), lang) { lang = it }
                Row(horizontalArrangement = Gap) {
                    Field("Place (1 à 8)", position, { position = it.filter(Char::isDigit).take(1) }, Modifier.weight(1f), number = true)
                    Field("Priorité (0 à 100)", priority, { priority = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f), number = true)
                }
            }
        }
        item {
            Panel {
                Title("Durée", if (promo != null && promo.num("ends_at") > 0) "Fin actuelle : ${Fmt.dateTime(promo.num("ends_at"))}" else null)
                val opts = (if (promo != null) listOf("keep" to "Garder") else emptyList()) +
                    listOf("7" to "7 jours", "14" to "14 jours", "30" to "30 jours", "90" to "90 jours", "0" to "Sans fin")
                Choice(opts, duration) { duration = it }
            }
        }
        item {
            Btn(if (busy) "Envoi…" else "Enregistrer", Modifier.fillMaxWidth(), enabled = !busy && universes.isNotEmpty() && (promo != null || wide != null)) {
                busy = true
                act {
                    try {
                        val now = System.currentTimeMillis()
                        val body = (if (promo != null) bodyOf(promo) else JSONObject().put("active", true))
                            .put("title", if (textInImage) "" else title).put("subtitle", if (textInImage) "" else subtitle).put("cta", cta)
                            .put("textInImage", textInImage).put("action", action).put("actionValue", actionValue)
                            .put("universes", JSONArray(universes.toList())).put("lang", lang).put("audience", audience)
                            .put("position", position.toIntOrNull() ?: 2).put("priority", priority.toIntOrNull() ?: 50)
                        when (duration) {
                            "keep" -> Unit
                            "0" -> body.put("startsAt", 0).put("endsAt", 0)
                            else -> body.put("startsAt", now).put("endsAt", now + duration.toLong() * 86_400_000L)
                        }
                        wide?.let { body.put("image", it.dataUrl) }
                        mobile?.let { body.put("imageMobile", it.dataUrl) }
                        if (removeMobile && mobile == null) body.put("removeMobile", true)
                        Api.post("/admin/promos", body)
                        nav.back()
                        "Bannière enregistrée."
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }
}

