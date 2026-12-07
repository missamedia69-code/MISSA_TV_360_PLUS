package com.missax.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Dernier choix d'application de la liste des appareils (gardé pendant la session). */
object AppFilter { var value = "missax" }

/** Catégories de /admin/device-groups, dans l'ordre du serveur. */
private val GROUP_LABELS = mapOf(
    "all" to "Tous",
    "active" to "Actifs aujourd'hui",
    "new" to "Nouvelles installations",
    "trial" to "En essai",
    "trialOver" to "Essai fini sans payer",
    "subscribed" to "Abonnés",
    "expiring" to "Expirent sous 7 j",
    "expired" to "Expirés",
    "silent" to "Silencieux",
    "gone" to "Désinstallés probables",
    "untracked" to "Sans suivi quotidien",
    "banned" to "Bloqués par vous",
    "outdated" to "Pas à jour",
)

@Composable
fun DevicesScreen(nav: Nav, day: String? = null, country: String? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf("all") }
    var app by remember { mutableStateOf(if (day != null) "missax" else AppFilter.value) }
    var query by remember { mutableStateOf("") }
    var applied by remember { mutableStateOf("") }
    val groups = rememberLoad(app) { Api.get("/admin/device-groups?app=$app") }
    val items = remember { mutableStateListOf<JSONObject>() }
    var total by remember { mutableStateOf(0L) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showGroups by remember { mutableStateOf(false) }

    suspend fun fetch(offset: Int) {
        loading = true
        try {
            val r = Api.get("/admin/devices?filter=${Api.q(filter)}&q=${Api.q(applied)}&offset=$offset&app=$app" +
                (if (day != null) "&day=$day" else "") + (if (country != null) "&country=$country" else ""))
            if (offset == 0) items.clear()
            items.addAll(r.list("items")); total = r.num("total"); error = null
        } catch (e: ApiError) {
            error = e.message
        }
        loading = false
    }
    LaunchedEffect(filter, applied, app) { fetch(0) }
    LaunchedEffect(query) { delay(500); applied = query.trim() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Gap) {
        if (country != null) item {
            Text("Appareils : ${Pays.label(country)}", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        if (day == null) item {
            Choice(listOf("missax" to "MISSA X TV", "old" to "Ancienne appli", "all" to "Toutes"), app) { app = it; AppFilter.value = it }
        } else item {
            Text("Nouveaux appareils MISSA X TV installés le $day (heure du Cameroun).", color = C.Muted, fontSize = 13.sp)
        }
        if (app == "old" && day == null) item {
            Text("Ces appareils utilisent l'ancienne appli : ils restent servis, mais ne comptent pas dans les statistiques.",
                color = C.Muted, fontSize = 13.sp)
        }
        item { Field("Rechercher", query, { query = it }, hint = "Code, modèle, nom, téléphone ou e-mail du client") }
        item {
            val g = groups.data
            val label = GROUP_LABELS[filter] ?: filter
            val n = if (filter == "all") g.num("total") else g?.optJSONObject("groups").num(filter)
            Row(horizontalArrangement = Gap, verticalAlignment = Alignment.CenterVertically) {
                Btn("$label (${Fmt.n(n)})", Modifier.weight(1f), C.Raised) { showGroups = !showGroups }
                if (country == null) Ghost("Pays", onClick = { nav.go(Page.Countries) })
                Ghost("CSV", onClick = {
                    scope.launch {
                        runCatching { Api.saveCsv(ctx, "/admin/devices.csv", "appareils-missa.csv") }
                            .onSuccess { toast(ctx, "Enregistré : $it") }.onFailure { toast(ctx, it.message ?: "Erreur") }
                    }
                })
            }
        }
        if (showGroups) item {
            val g = groups.data?.optJSONObject("groups")
            val keys = GROUP_LABELS.keys.toList()
            Grid(keys.size, 2, gap = 8) { i, m ->
                val k = keys[i]
                val n = when (k) { "all" -> groups.data.num("total"); "outdated" -> -1; else -> g.num(k) }
                Stat(GROUP_LABELS[k]!!, if (n < 0) "—" else Fmt.n(n), m, if (k == filter) C.Accent else C.Text) {
                    filter = k; showGroups = false
                }
            }
        }
        item { Text("${Fmt.n(total)} appareil(s)", color = C.Muted, fontSize = 13.sp) }
        error?.let { e -> item { ErrorBox(e) { scope.launch { fetch(0) } } } }
        items(items, key = { it.str("code") }) { d -> DeviceCard(d) { nav.go(Page.Device(d.str("code"))) } }
        item {
            when {
                loading -> Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(color = C.Accent)
                }
                items.size < total -> Ghost("Afficher plus", Modifier.fillMaxWidth()) { scope.launch { fetch(items.size) } }
            }
        }
    }
}

@Composable
private fun DeviceCard(d: JSONObject, onClick: () -> Unit) {
    val (state, color) = stateOf(d)
    val cust = d.optJSONObject("customer")
    Panel(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(d.str("code"), color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Tag(state, color)
        }
        if (d.str("app") == "old") Text("Ancienne appli", color = C.Orange, fontSize = 12.sp)
        Text(listOf(d.str("model"), d.str("version").let { if (it.isBlank()) "" else "v$it" })
            .filter { it.isNotBlank() }.joinToString(" · "), color = C.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(Pays.label(d.str("country")), color = C.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Vu ${Fmt.ago(d.num("lastSeen"))} · installé ${Fmt.ago(d.num("firstSeen"))}", color = C.Muted, fontSize = 13.sp)
        if (cust != null && cust.str("name").isNotBlank()) Text("Client : ${cust.str("name")}", color = C.Accent, fontSize = 13.sp)
    }
}

/** Fiche d'un appareil : état, client, et toutes les actions possibles sur ce code. */
@Composable
fun DeviceScreen(nav: Nav, code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val load = rememberLoad(code) {
        Api.get("/admin/devices?filter=all&app=all&q=${Api.q(code)}").list("items").firstOrNull { it.str("code") == code }
            ?: throw ApiError(404, "Appareil introuvable.")
    }
    val profile = rememberLoad(code) { runCatching { Api.get("/admin/device-profile?code=${Api.q(code)}") }.getOrNull() }
    var days by remember { mutableStateOf("30") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmBan by remember { mutableStateOf(false) }

    fun act(path: String, body: JSONObject, done: String) {
        busy = true
        scope.launch {
            try {
                Api.post(path, body); toast(ctx, done); load.reload()
            } catch (e: ApiError) {
                toast(ctx, e.message ?: "Erreur")
            }
            busy = false
        }
    }

    Screen(load) { d ->
        val (state, color) = stateOf(d)
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(code, color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Tag(state, color)
                }
                Line("Application", if (d.str("app") == "old") "Ancienne appli (hors statistiques)" else "MISSA X TV",
                    if (d.str("app") == "old") C.Orange else C.Accent)
                Line("Modèle", d.str("model").ifBlank { "—" })
                Line("Version", d.str("version").ifBlank { "—" })
                Line("Android", d.str("android").ifBlank { "—" })
                Line("Pays", Pays.label(d.str("country")))
                Line("Installé le", Fmt.dateTime(d.num("firstSeen")))
                Line("Dernier signe", Fmt.ago(d.num("lastSeen")) + if (d.optBoolean("tracked")) "" else " (sans suivi quotidien)")
                Line("Dernière ouverture", Fmt.dateTime(d.num("lastOpen")))
                if (d.num("expiresAt") > 0) Line("Abonné jusqu'au", Fmt.dateTime(d.num("expiresAt")),
                    if (d.num("expiresAt") > System.currentTimeMillis()) C.Green else C.Red)
                else Line("Fin de l'essai", Fmt.dateTime(d.num("trialEndsAt")))
                if (d.str("ownerCode").isNotBlank()) Line("Abonnement de", d.str("ownerCode"))
                if (d.num("linked") > 1) Line("Appareils liés", Fmt.n(d.num("linked")))
                Ghost("Copier le code", Modifier.fillMaxWidth()) { copy(ctx, code) }
            }
        }
        val prof = profile.data
        if (prof != null) {
            item { ContactsPanel(prof) }
            val pays = prof.list("payments")
            if (pays.isNotEmpty()) item {
                Panel {
                    Title("Paiements", "Total payé : ${Fmt.n(prof.num("totalPaid"))} ${prof.str("currency")}")
                    pays.forEach { p ->
                        val ok = p.str("status") == "COMPLETED"
                        Line(Fmt.dateTime(p.num("at")) + " · " + p.str("plan"),
                            "${Fmt.n(p.num("amount"))} ${p.str("currency")}" + when {
                                p.optBoolean("test") -> " (test)"
                                ok -> ""
                                p.str("status") == "PENDING" -> " (en attente)"
                                else -> " (échoué)"
                            }, if (ok) C.Green else C.Muted)
                    }
                }
            }
            val tickets = prof.list("tickets")
            if (tickets.isNotEmpty()) item {
                Panel {
                    Title("Messages d'aide envoyés", "${tickets.size} message(s)")
                    tickets.take(10).forEach { t ->
                        Text(Fmt.dateTime(t.num("at")) + " · " + t.str("category") + if (t.str("status") == "open") " · à traiter" else "",
                            color = C.Muted, fontSize = 12.sp)
                        Text(t.str("message"), color = C.Text, fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = 8.dp))
                    }
                }
            }
            val linked = prof.list("linked")
            if (linked.isNotEmpty()) item {
                Panel {
                    Title("Autres appareils du même abonnement")
                    linked.forEach { l ->
                        Ghost(l.str("code") + (if (l.str("model").isBlank()) "" else " · " + l.str("model")), Modifier.fillMaxWidth()) {
                            nav.go(Page.Device(l.str("code")))
                        }
                    }
                }
            }
            if (prof.num("messagesSent") > 0) item {
                Panel { Line("Messages personnels", "${Fmt.n(prof.num("messagesSent"))} envoyé(s) · ${Fmt.n(prof.num("messagesRead"))} lu(s)") }
            }
        } else d.optJSONObject("customer")?.let { c ->
            item {
                Panel {
                    Title("Client payeur")
                    Line("Nom", c.str("name").ifBlank { "—" })
                    Line("Téléphone", c.str("phone").ifBlank { "—" })
                    Line("E-mail", c.str("email").ifBlank { "—" })
                    Line("Payé le", Fmt.dateTime(c.num("at")))
                }
            }
        }
        item {
            Panel {
                Title("Offrir des jours", "Ajoutés à la fin de l'abonnement en cours")
                Choice(listOf("7" to "7 j", "30" to "30 j", "90" to "90 j", "180" to "180 j", "365" to "1 an", "custom" to "Autre"),
                    if (days in listOf("7", "30", "90", "180", "365")) days else "custom") { if (it != "custom") days = it else days = "" }
                Field("Nombre de jours", days, { days = it.filter(Char::isDigit).take(4) }, number = true)
                Btn("Offrir ${days.ifBlank { "?" }} jours", Modifier.fillMaxWidth(), C.Green, enabled = !busy && (days.toIntOrNull() ?: 0) > 0) {
                    act("/admin/grant", JSONObject().put("code", code).put("days", days.toInt()), "$days jours offerts à $code.")
                }
            }
        }
        item {
            Panel {
                Title("Écrire à cet appareil", "Message affiché dans l'enveloppe de l'appli")
                Btn("Messages de $code", Modifier.fillMaxWidth()) { nav.go(Page.Messages(code)) }
            }
        }
        item {
            Panel {
                Title("Report depuis l'ancienne appli", "Passer le temps restant d'un code MISSA TV 360 PLUS sur ce code")
                Ghost("Reporter un abonnement vers $code", Modifier.fillMaxWidth()) { nav.go(Page.CarryOver(to = code)) }
            }
        }
        item {
            Panel {
                val banned = d.optBoolean("banned")
                Title(if (banned) "Appareil bloqué" else "Bloquer l'appareil",
                    if (banned) "L'appli affiche le message de blocage." else "L'appli affichera un message de blocage et ne recevra plus de contenus.")
                if (!banned) Field("Motif (facultatif, pour vous)", note, { note = it.take(200) })
                Btn(if (banned) "Débloquer" else "Bloquer", Modifier.fillMaxWidth(), if (banned) C.Green else C.Red, enabled = !busy) {
                    if (banned) act("/admin/ban", JSONObject().put("code", code).put("banned", false), "$code débloqué.")
                    else confirmBan = true
                }
            }
        }
    }
    if (confirmBan) Confirm("Bloquer $code ?", "L'appareil ne pourra plus rien regarder jusqu'au déblocage.", "Bloquer", danger = true,
        onDismiss = { confirmBan = false }) {
        act("/admin/ban", JSONObject().put("code", code).put("banned", true).put("note", note), "$code bloqué.")
    }
}

/** Jours offerts à un code saisi à la main (depuis « Plus »). */
@Composable
fun GrantScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("MISSA-") }
    var days by remember { mutableStateOf("30") }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Gap) {
        Text("Les jours s'ajoutent à la fin de l'abonnement en cours (ou à partir d'aujourd'hui).", color = C.Muted, fontSize = 14.sp)
        Field("Code de l'appareil", code, { code = it.uppercase().trim() }, hint = "MISSA-XXXXXX")
        Choice(listOf("7" to "7 j", "30" to "30 j", "90" to "90 j", "180" to "180 j", "365" to "1 an", "" to "Autre"),
            if (days in listOf("7", "30", "90", "180", "365")) days else "") { days = it }
        Field("Nombre de jours", days, { days = it.filter(Char::isDigit).take(4) }, number = true)
        Btn("Offrir", Modifier.fillMaxWidth(), C.Green, enabled = !busy && code.length > 6 && (days.toIntOrNull() ?: 0) > 0) {
            busy = true
            scope.launch {
                try {
                    val r = Api.post("/admin/grant", JSONObject().put("code", code).put("days", days.toInt()))
                    result = "$days jours offerts à $code. Abonné jusqu'au ${Fmt.dateTime(r.num("expiresAt"))}."
                } catch (e: ApiError) {
                    result = null; toast(ctx, e.message ?: "Erreur")
                }
                busy = false
            }
        }
        result?.let { Panel { Text(it, color = C.Green, fontSize = 15.sp) } }
    }
}

/** Appareils par pays (drapeau, nom, total, installés sur 30 jours, actifs sur 7 jours). */
@Composable
fun CountriesScreen(nav: Nav) {
    var app by remember { mutableStateOf(AppFilter.value) }
    val load = rememberLoad(app) { Api.get("/admin/device-countries?app=$app") }
    Screen(load) { r ->
        item { Choice(listOf("missax" to "MISSA X TV", "old" to "Ancienne appli", "all" to "Toutes"), app) { app = it; AppFilter.value = it } }
        val rows = r.list("countries")
        val known = rows.count { it.str("country") != "-" }
        item {
            Grid(2, 2) { i, m ->
                if (i == 0) Stat("Appareils", Fmt.n(r.num("total")), m) else Stat("Pays", Fmt.n(known.toLong()), m)
            }
        }
        item { Text("Pays vu à l'ouverture de l'appli. Touchez un pays pour voir ses appareils.", color = C.Muted, fontSize = 13.sp) }
        items(rows, key = { it.str("country") }) { c ->
            val cc = c.str("country")
            val total = r.num("total").coerceAtLeast(1)
            Panel(onClick = { nav.go(Page.CountryDevices(cc)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Pays.flag(cc), fontSize = 28.sp, modifier = Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(Pays.name(cc), color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${Fmt.n(c.num("recent"))} installé(s) en 30 j · ${Fmt.n(c.num("active"))} actif(s) en 7 j",
                            color = C.Muted, fontSize = 13.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.n(c.num("n")), color = C.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("${c.num("n") * 100 / total} %", color = C.Muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Tout ce que l'utilisateur a laissé pour être contacté, avec les boutons pour le joindre. */
@Composable
private fun ContactsPanel(p: JSONObject) {
    val ctx = LocalContext.current
    val contacts = p.list("contacts")
    Panel {
        Title("Identité et contacts", if (contacts.isEmpty()) "Rien laissé pour l'instant" else "Laissés par l'utilisateur lui-même")
        if (contacts.isEmpty()) {
            Text("Cet utilisateur n'a laissé ni nom, ni téléphone, ni e-mail (ni dans l'appli, ni au paiement, ni dans un message d'aide).",
                color = C.Muted, fontSize = 13.sp)
        }
        contacts.forEach { c ->
            val v = c.str("value")
            val label = when (c.str("kind")) {
                "name" -> "Nom"
                "email" -> "E-mail"
                "whatsapp" -> "WhatsApp"
                else -> "Téléphone"
            }
            Line(label, v, if (c.str("kind") == "name") C.Accent else C.Text)
            Text("Source : " + c.str("from"), color = C.Muted, fontSize = 12.sp)
            val digits = v.filter { it.isDigit() || it == '+' }
            val acts = buildList<Pair<String, () -> Unit>> {
                when (c.str("kind")) {
                    "email" -> add("Écrire" to { open(ctx, "mailto:$v") })
                    "whatsapp", "phone" -> if (digits.length >= 6) {
                        add("WhatsApp" to { open(ctx, "https://wa.me/" + digits.trimStart('+')) })
                        add("Appeler" to { open(ctx, "tel:$digits") })
                    }
                }
                add("Copier" to { copy(ctx, v) })
            }
            Grid(acts.size, acts.size, gap = 8) { i, m -> Ghost(acts[i].first, m) { acts[i].second() } }
        }
        p.optJSONObject("contact")?.let { c ->
            Text("Consentement donné dans l'appli le ${Fmt.date(c.num("createdAt"))}" +
                (if (c.num("changes") > 0) " · modifié ${c.num("changes")} fois" else ""), color = C.Muted, fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}
