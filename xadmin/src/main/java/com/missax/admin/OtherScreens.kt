package com.missax.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Exécute un appel d'écriture avec message de réussite ou d'erreur. */
@Composable
fun rememberAction(): (suspend () -> String?) -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    return { block ->
        scope.launch {
            try {
                block()?.let { toast(ctx, it) }
            } catch (e: ApiError) {
                toast(ctx, e.message ?: "Erreur")
            }
        }
    }
}

// ------------------------------------------------------------------ tickets

private val CATEGORIES = mapOf(
    "probleme" to "Problème", "paiement" to "Paiement", "contenu" to "Contenu",
    "suggestion" to "Suggestion", "autre" to "Autre",
)

@Composable
fun TicketsScreen(nav: Nav, onOpenCount: (Int) -> Unit) {
    val ctx = LocalContext.current
    val act = rememberAction()
    var status by remember { mutableStateOf("open") }
    val load = rememberLoad(status) { Api.get("/admin/tickets" + if (status == "all") "?status=all" else "") }
    LaunchedEffect(load.data) { load.data?.let { onOpenCount(it.optInt("open")) } }
    Screen(load) { r ->
        item { Choice(listOf("open" to "À traiter (${r.optInt("open")})", "all" to "Tous"), status, 2) { status = it } }
        val list = r.list("tickets")
        if (list.isEmpty()) item { Panel { Text("Aucun ticket à traiter.", color = C.Muted) } }
        list.forEach { t ->
            item(key = t.num("id")) {
                val done = t.str("status") != "open"
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(CATEGORIES[t.str("category")] ?: t.str("category"), color = C.Text, fontWeight = FontWeight.Bold,
                            fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Tag(if (done) "Traité" else "À traiter", if (done) C.Green else C.Orange)
                    }
                    Text(t.str("message"), color = C.Text, fontSize = 15.sp)
                    Text(listOf(Fmt.dateTime(t.num("at")), t.str("code"), t.str("model"),
                        t.str("app_version").let { if (it.isBlank()) "" else "v$it" }, if (t.str("source") == "site") "depuis le site" else "")
                        .filter { it.isNotBlank() }.joinToString(" · "), color = C.Muted, fontSize = 12.sp)
                    val contact = t.str("contact")
                    if (contact.isNotBlank()) Line("Contact", contact, C.Accent)
                    val acts = buildList<Pair<String, () -> Unit>> {
                        val digits = contact.filter { it.isDigit() }
                        if (contact.contains("@")) add("Répondre par e-mail" to {
                            open(ctx, "mailto:$contact?subject=" + Api.q("MISSA X TV : votre demande").replace("+", "%20"))
                        }) else if (digits.length >= 8) add("WhatsApp" to { open(ctx, "https://wa.me/$digits") })
                        if (t.str("code").isNotBlank()) add("Appareil" to { nav.go(Page.Device(t.str("code"))) })
                        add((if (done) "Rouvrir" else "Marquer traité") to {
                            act {
                                Api.post("/admin/tickets", JSONObject().put("id", t.num("id")).put("status", if (done) "open" else "done"))
                                load.reload(); if (done) "Ticket rouvert." else "Ticket traité."
                            }
                        })
                    }
                    Grid(acts.size, acts.size.coerceAtMost(3), gap = 8) { i, m ->
                        if (i == acts.lastIndex) Btn(acts[i].first, m, if (done) C.Raised else C.Green) { acts[i].second() }
                        else Ghost(acts[i].first, m) { acts[i].second() }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ plantages

@Composable
fun CrashesScreen() {
    val ctx = LocalContext.current
    val load = rememberLoad { Api.get("/admin/crashes") }
    var view by remember { mutableStateOf("groups") }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    val o = open
    if (o != null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Gap) {
            Ghost("← Retour à la liste", Modifier.fillMaxWidth()) { open = null }
            Line("Quand", Fmt.dateTime(o.num("at")))
            Line("Type", o.str("kind"))
            Line("Écran", o.str("screen").ifBlank { "—" })
            Line("Appareil", listOf(o.str("model"), "Android " + o.str("android")).joinToString(" · "))
            Line("Version", o.str("version"))
            Btn("Copier la trace", Modifier.fillMaxWidth()) { copy(ctx, o.str("trace")) }
            SelectionContainer { Text(o.str("trace"), color = C.Text, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
        }
        return
    }
    Screen(load) { r ->
        item {
            val rising = r.optBoolean("rising")
            Panel {
                Title(if (rising) "Les plantages augmentent" else "Plantages sous contrôle",
                    "7 derniers jours : ${r.optInt("last7")} · 7 jours d'avant : ${r.optInt("prev7")}")
                if (rising) Text("Regardez la cause la plus fréquente ci-dessous.", color = C.Red, fontSize = 14.sp)
            }
        }
        item {
            Panel {
                Title("Par type, 14 jours")
                Ranking(r.list("byKind").map { it.str("kind") to it.num("n") }, C.Red)
            }
        }
        item { Choice(listOf("groups" to "Par cause", "list" to "Derniers"), view, 2) { view = it } }
        if (view == "groups") r.list("groups").forEach { g ->
            item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${g.optInt("count")} fois", color = C.Red, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Tag(g.str("kind"), C.Orange)
                    }
                    Text(g.str("signature"), color = C.Text, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    Text("${g.optInt("models")} modèle(s) · versions ${g.optJSONArray("versions")?.join(", ")?.replace("\"", "")}",
                        color = C.Muted, fontSize = 12.sp)
                    Text("Du ${Fmt.date(g.num("first"))} au ${Fmt.date(g.num("last"))}", color = C.Muted, fontSize = 12.sp)
                }
            }
        } else r.list("crashes").forEach { c ->
            item {
                Panel(onClick = { open = c }) {
                    Text("${c.str("kind")} · ${c.str("screen").ifBlank { "?" }}", color = C.Text, fontWeight = FontWeight.SemiBold)
                    Text(c.str("trace").lineSequence().firstOrNull().orEmpty(), color = C.Muted, fontSize = 12.sp, maxLines = 2)
                    Text("${Fmt.dateTime(c.num("at"))} · ${c.str("model")} · v${c.str("version")}", color = C.Muted, fontSize = 12.sp)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ messages personnels

@Composable
fun MessagesScreen(nav: Nav, initialCode: String) {
    val act = rememberAction()
    var code by remember { mutableStateOf(initialCode.ifBlank { "MISSA-" }) }
    var filter by remember { mutableStateOf(initialCode) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var confirmDel by remember { mutableStateOf<JSONObject?>(null) }
    val load = rememberLoad(filter) { Api.get("/admin/messages" + if (filter.isNotBlank()) "?code=${Api.q(filter)}" else "") }
    Screen(load) { r ->
        item {
            Panel {
                Title("Nouveau message", "L'appareil le voit dans l'enveloppe en haut de l'appli (au plus tard 10 min)")
                Field("Code de l'appareil", code, { code = it.uppercase().trim() }, hint = "MISSA-XXXXXX")
                Field("Titre", title, { title = it.take(80) })
                Field("Message", body, { body = it.take(2000) }, lines = 4)
                Field("Lien (facultatif)", link, { link = it.trim() }, hint = "https://…")
                Btn("Envoyer", Modifier.fillMaxWidth(), enabled = code.length > 6 && title.isNotBlank() && body.isNotBlank()) {
                    act {
                        Api.post("/admin/messages", JSONObject().put("code", code).put("title", title).put("body", body).put("link", link))
                        title = ""; body = ""; link = ""; filter = code; load.reload()
                        "Message envoyé à $code."
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Gap) {
                Title(if (filter.isBlank()) "Derniers messages" else "Messages de $filter")
                if (filter.isNotBlank()) Ghost("Voir tous", Modifier.weight(1f)) { filter = "" }
            }
        }
        val list = r.list("messages")
        if (list.isEmpty()) item { Text("Aucun message.", color = C.Muted) }
        list.forEach { m ->
            item(key = m.num("id")) {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.str("title"), color = C.Text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (m.num("read_at") > 0) Tag("Lu", C.Green) else Tag("Non lu", C.Orange)
                    }
                    Text(m.str("body"), color = C.Text, fontSize = 14.sp)
                    if (m.str("link").isNotBlank()) Text(m.str("link"), color = C.Blue, fontSize = 13.sp)
                    Text("${m.str("code")} · ${Fmt.dateTime(m.num("created_at"))}" +
                        if (m.num("read_at") > 0) " · lu ${Fmt.ago(m.num("read_at"))}" else "", color = C.Muted, fontSize = 12.sp)
                    Grid(2, 2, gap = 8) { i, mod ->
                        if (i == 0) Ghost("Appareil", mod) { nav.go(Page.Device(m.str("code"))) }
                        else Ghost("Supprimer", mod, C.Red) { confirmDel = m }
                    }
                }
            }
        }
    }
    confirmDel?.let { m ->
        Confirm("Supprimer ce message ?", "Il disparaît aussi de l'appli de l'utilisateur.", "Supprimer", true, { confirmDel = null }) {
            act { Api.post("/admin/messages/delete", JSONObject().put("id", m.num("id"))); load.reload(); "Message supprimé." }
        }
    }
}

// ------------------------------------------------------------------ contacts

@Composable
fun ContactsScreen() {
    val ctx = LocalContext.current
    val act = rememberAction()
    var type by remember { mutableStateOf("") }
    var app by remember { mutableStateOf("") }
    var sub by remember { mutableStateOf("") }
    val query = listOf("type" to type, "app" to app, "subscribed" to sub).filter { it.second.isNotBlank() }
        .joinToString("&") { "${it.first}=${it.second}" }.let { if (it.isBlank()) "" else "?$it" }
    val load = rememberLoad(query) { Api.get("/admin/contacts$query") }
    Screen(load) { r ->
        item { Choice(listOf("" to "Tous", "whatsapp" to "WhatsApp", "email" to "E-mail"), type) { type = it } }
        item { Choice(listOf("" to "Les 2 applis", "missax" to "MISSA X TV", "360" to "Ancienne"), app) { app = it } }
        item { Choice(listOf("" to "Tous", "1" to "Abonnés", "0" to "Non abonnés"), sub) { sub = it } }
        val list = r.list("contacts")
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Gap) {
                Text("${Fmt.n(list.size.toLong())} contact(s)", color = C.Muted, modifier = Modifier.weight(1f))
                Ghost("Exporter en CSV") {
                    act { "Enregistré : " + Api.saveCsv(ctx, "/admin/contacts.csv$query", "contacts-missa.csv") }
                }
            }
        }
        list.forEach { c ->
            item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.str("value"), color = C.Text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Tag(if (c.str("type") == "whatsapp") "WhatsApp" else "E-mail", if (c.str("type") == "whatsapp") C.Green else C.Blue)
                    }
                    Text(listOf(c.str("code"), c.str("model"), c.str("country").let { if (it.isBlank()) "" else Pays.label(it) }, c.str("lang").uppercase(),
                        if (c.str("app") == "missax") "MISSA X TV" else "Ancienne appli").filter { it.isNotBlank() }.joinToString(" · "),
                        color = C.Muted, fontSize = 12.sp)
                    Text("Inscrit le ${Fmt.date(c.num("created_at"))}" +
                        if (c.num("expires_at") > System.currentTimeMillis()) " · abonné jusqu'au ${Fmt.date(c.num("expires_at"))}" else "",
                        color = C.Muted, fontSize = 12.sp)
                    Grid(2, 2, gap = 8) { i, m ->
                        if (i == 0) Ghost(if (c.str("type") == "whatsapp") "WhatsApp" else "E-mail", m) {
                            if (c.str("type") == "whatsapp") open(ctx, "https://wa.me/" + c.str("value").filter { it.isDigit() })
                            else open(ctx, "mailto:" + c.str("value"))
                        } else Ghost("Copier", m) { copy(ctx, c.str("value")) }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ annonce

@Composable
fun AnnounceScreen() {
    val act = rememberAction()
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var days by remember { mutableStateOf("7") }
    var confirmStop by remember { mutableStateOf(false) }
    val load = rememberLoad { Api.get("/admin/announcements") }
    Screen(load) { r ->
        val now = r.num("now")
        val list = r.list("announcements")
        val current = list.firstOrNull { it.optInt("active") == 1 && (it.num("ends_at") == 0L || it.num("ends_at") > now) }
        item {
            Panel {
                if (current != null) {
                    Title("Annonce en cours", "Jusqu'au ${Fmt.dateTime(current.num("ends_at"))}")
                    Text(current.str("title"), color = C.Text, fontWeight = FontWeight.Bold)
                    Text(current.str("message"), color = C.Text, fontSize = 14.sp)
                    Btn("Arrêter l'annonce", Modifier.fillMaxWidth(), C.Red) { confirmStop = true }
                } else Title("Aucune annonce en cours")
            }
        }
        item {
            Panel {
                Title(if (current != null) "Remplacer par une nouvelle annonce" else "Publier une annonce", "Affichée à tous les utilisateurs à l'ouverture")
                Field("Titre", title, { title = it.take(80) })
                Field("Message", message, { message = it.take(1000) }, lines = 4)
                Field("Lien (facultatif)", link, { link = it.trim() }, hint = "https://…")
                Text("Durée", color = C.Muted, fontSize = 13.sp)
                Choice(listOf("1" to "1 jour", "3" to "3 jours", "7" to "7 jours", "14" to "14 jours", "30" to "30 jours", "90" to "90 jours"), days) { days = it }
                Btn("Publier", Modifier.fillMaxWidth(), enabled = title.isNotBlank() && message.length >= 3) {
                    act {
                        Api.post("/admin/announcements", JSONObject().put("title", title).put("message", message).put("link", link).put("days", days.toInt()))
                        title = ""; message = ""; link = ""; load.reload(); "Annonce publiée."
                    }
                }
            }
        }
        if (list.isNotEmpty()) item { Title("Historique") }
        list.forEach { a ->
            item {
                Panel {
                    Text(a.str("title"), color = C.Text, fontWeight = FontWeight.SemiBold)
                    Text(a.str("message"), color = C.Muted, fontSize = 13.sp, maxLines = 3)
                    Text("Publiée le ${Fmt.dateTime(a.num("at"))}", color = C.Muted, fontSize = 12.sp)
                }
            }
        }
    }
    if (confirmStop) Confirm("Arrêter l'annonce ?", "Elle ne sera plus affichée dans l'appli.", "Arrêter", true, { confirmStop = false }) {
        act { Api.post("/admin/announcements", JSONObject().put("action", "stop")); load.reload(); "Annonce arrêtée." }
    }
}

// ------------------------------------------------------------------ rappel de mise à jour

@Composable
fun ReminderScreen() {
    val act = rememberAction()
    val load = rememberLoad { Api.get("/admin/update-reminder") }
    val mv = rememberLoad { Api.get("/admin/min-version") }
    Screen(load) { r ->
        item { MinVersionPanel(mv.data, r.str("latest"), act) { mv.reload(); load.reload() } }
        item { FreshStartPanel(act) { mv.reload(); load.reload() } }
        val total = r.num("total")
        val up = r.num("upToDate")
        item {
            Grid(3, 3) { i, m ->
                when (i) {
                    0 -> Stat("Dernière version", r.str("latest").ifBlank { "—" }, m, C.Accent)
                    1 -> Stat("À jour", if (total > 0) "${up * 100 / total} %" else "—", m, C.Green)
                    else -> Stat("En retard", Fmt.n(total - up), m, C.Orange)
                }
            }
        }
        if (r.str("publishedAt").isNotBlank()) item { Text("Publiée le ${r.str("publishedAt")}", color = C.Muted, fontSize = 13.sp) }
        item {
            Panel {
                Title("Versions en circulation", "Appareils vus sur 30 jours")
                Ranking(r.list("versions").map { it.str("version") to it.num("n") }, C.Purple)
            }
        }
        item {
            val rem = r.optJSONObject("reminder")
            Panel {
                if (rem != null) {
                    Title("Rappel actif", "Depuis le ${Fmt.dateTime(rem.num("at"))}" + if (rem.optBoolean("important")) " · important" else "")
                    Btn("Arrêter le rappel", Modifier.fillMaxWidth(), C.Red) {
                        act { Api.post("/admin/update-reminder", JSONObject().put("action", "stop")); load.reload(); "Rappel arrêté." }
                    }
                } else {
                    Title("Rappeler aux retardataires de mettre à jour", "Message affiché dans les anciennes versions")
                    Grid(2, 2, gap = 8) { i, m ->
                        if (i == 0) Btn("Rappel simple", m) {
                            act { Api.post("/admin/update-reminder", JSONObject().put("important", false)); load.reload(); "Rappel envoyé." }
                        } else Btn("Important", m, C.Orange) {
                            act { Api.post("/admin/update-reminder", JSONObject().put("important", true)); load.reload(); "Rappel important envoyé." }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Version minimale de MISSA X TV : les versions plus anciennes sont bloquées (écran « installez
 * la dernière version »), sauf les abonnés en cours, gardés jusqu'à l'échéance de leur abonnement.
 * Le basculement remet aussi les statistiques à zéro.
 */
@Composable
fun MinVersionPanel(r: JSONObject?, latest: String, act: (suspend () -> String?) -> Unit, reload: () -> Unit) {
    var confirm by remember { mutableStateOf<String?>(null) }
    var cancel by remember { mutableStateOf(false) }
    Panel {
        if (r == null) {
            Title("Version minimale", "Chargement…")
        } else if (r.optBoolean("set")) {
            Title("Version minimale : ${r.str("version")}", "Depuis le ${Fmt.dateTime(r.num("at"))} · les versions plus anciennes sont bloquées")
            val ex = r.list("exceptions")
            Text(if (ex.isEmpty()) "Aucun abonné gardé sur une ancienne version." else "Abonnés gardés jusqu'à la fin de leur abonnement :",
                color = C.Muted, fontSize = 13.sp)
            ex.forEach { e ->
                Line(e.str("code"), listOf(e.str("country"), e.str("version").ifBlank { "" }.let { if (it.isBlank()) "" else "v$it" },
                    (if (e.optBoolean("active")) "jusqu'au " else "terminé le ") + Fmt.dateTime(e.num("until")))
                    .filter { it.isNotBlank() }.joinToString(" · "), if (e.optBoolean("active")) C.Green else C.Muted)
            }
            Btn("Annuler la version minimale", Modifier.fillMaxWidth(), C.Red) { cancel = true }
        } else {
            val v = latest.ifBlank { "1.0.6" }
            Title("Bloquer les versions avant $v", "Abonnés en cours gardés jusqu'à leur échéance · statistiques recommencées à zéro")
            Btn("Exiger la version $v", Modifier.fillMaxWidth(), C.Orange) { confirm = v }
        }
    }
    confirm?.let { v ->
        Confirm("Exiger MISSA X TV $v ?",
            "Toutes les versions plus anciennes affichent un écran « installez la version $v ». Les abonnés en cours gardent leur " +
                "version jusqu'à la fin de leur abonnement. Les statistiques recommencent à zéro à partir de maintenant.",
            "Exiger $v", danger = true, onDismiss = { confirm = null }) {
            act { Api.post("/admin/min-version", JSONObject().put("version", v).put("confirm", v)); reload(); "Version $v exigée." }
        }
    }
    if (cancel) Confirm("Annuler la version minimale ?", "Les anciennes versions fonctionneront de nouveau. Les statistiques gardent leur nouvelle date de départ.",
        "Annuler", danger = true, onDismiss = { cancel = false }) {
        act { Api.post("/admin/min-version", JSONObject().put("remove", true)); reload(); "Version minimale annulée." }
    }
}

/**
 * Repartir de zéro : supprime les appareils MISSA X TV sans abonnement en cours (appareils de
 * test) et recommence les statistiques. Aperçu d'abord, puis confirmation en tapant la phrase.
 */
@Composable
fun FreshStartPanel(act: (suspend () -> String?) -> Unit, reload: () -> Unit) {
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var typed by remember { mutableStateOf("") }
    Panel {
        Title("Repartir de zéro", "Supprime les appareils MISSA X TV sans abonnement en cours · statistiques remises à zéro")
        val p = preview
        if (p == null) {
            Btn("Voir ce qui sera supprimé", Modifier.fillMaxWidth()) {
                act { preview = Api.get("/admin/fresh-start"); null }
            }
        } else {
            Line("Supprimés", "${p.num("remove")} appareil(s)", C.Red)
            val kept = p.list("kept")
            Text(if (kept.isEmpty()) "Aucun abonné en cours : tout est supprimé." else "Gardés (abonnement en cours) :", color = C.Muted, fontSize = 13.sp)
            kept.forEach { k ->
                Line(k.str("code"), listOf(k.str("country"), k.str("version"), "jusqu'au " + Fmt.dateTime(k.num("until")))
                    .filter { it.isNotBlank() }.joinToString(" · "), C.Green)
            }
            Text("Un appareil supprimé qui se reconnecte repart comme un nouvel appareil (nouveau code, nouvel essai). " +
                "Les paiements sont gardés. Pour confirmer, tapez ${p.str("confirm")}.", color = C.Muted, fontSize = 13.sp)
            Field("Confirmation", typed, { typed = it.uppercase() })
            Btn("Supprimer définitivement", Modifier.fillMaxWidth(), C.Red, enabled = typed.trim() == p.str("confirm")) {
                act {
                    val r = Api.post("/admin/fresh-start", JSONObject().put("confirm", p.str("confirm")))
                    preview = null; typed = ""; reload()
                    "${r.num("removed")} appareil(s) supprimé(s). Statistiques remises à zéro."
                }
            }
        }
    }
}

// ------------------------------------------------------------------ report d'abonnement

@Composable
fun CarryOverScreen(from0: String, to0: String) {
    val act = rememberAction()
    var from by remember { mutableStateOf(from0.ifBlank { "MISSA-" }) }
    var to by remember { mutableStateOf(to0.ifBlank { "MISSA-" }) }
    var bonus by remember { mutableStateOf("0") }
    var result by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Gap) {
        Text("Le temps restant de l'abonnement de l'ancien code (MISSA TV 360 PLUS) est ajouté au code MISSA X TV, avec les jours offerts en plus. " +
            "L'ancien abonnement est ensuite clos : le même temps ne sert pas deux fois.", color = C.Muted, fontSize = 14.sp)
        Field("Ancien code (MISSA TV 360 PLUS)", from, { from = it.uppercase().trim() })
        Field("Nouveau code (MISSA X TV)", to, { to = it.uppercase().trim() })
        Text("Jours offerts en plus", color = C.Muted, fontSize = 13.sp)
        Choice(listOf("0" to "Aucun", "3" to "3 j", "7" to "7 j", "15" to "15 j", "30" to "30 j", "60" to "60 j"), bonus) { bonus = it }
        Btn("Reporter l'abonnement", Modifier.fillMaxWidth(), C.Green, enabled = from.length > 6 && to.length > 6 && from != to) { confirm = true }
        result?.let { Panel { Text(it, color = C.Green, fontSize = 15.sp) } }
    }
    if (confirm) Confirm("Reporter de $from vers $to ?", "L'abonnement de $from sera clos.", "Reporter", onDismiss = { confirm = false }) {
        act {
            val r = Api.post("/admin/carry-over", JSONObject().put("fromCode", from).put("toCode", to).put("bonusDays", bonus.toInt()))
            val st = r.optJSONObject("state")
            result = "${r.optDouble("movedDays")} jour(s) reportés + ${r.optInt("bonusDays")} offerts. " +
                "$to est abonné jusqu'au ${Fmt.dateTime(st.num("expiresAt"))}."
            "Report fait."
        }
    }
}

// ------------------------------------------------------------------ ancienne appli et protection

@Composable
fun RetireScreen() {
    val act = rememberAction()
    val load = rememberLoad { Api.get("/admin/stats") }
    Screen(load) { r ->
        val c = r.optJSONObject("contentAccess7d")
        item {
            Panel {
                Title("Protection des contenus", "Active : les contenus sont refusés sans licence valide (essai, abonnement ou délai de grâce)")
                Line("Mode actuel", if (c.str("mode") == "on") "Active" else "Observation seulement", if (c.str("mode") == "on") C.Green else C.Orange)
                Line("Avec licence (7 j)", Fmt.n(c.num("withToken")))
                Line("Sans licence (7 j)", Fmt.n(c.num("without")))
                Grid(2, 2, gap = 8) { i, m ->
                    if (i == 0) Btn("Activer", m, C.Green) {
                        act { Api.post("/admin/content-gating", JSONObject().put("mode", "on")); load.reload(); "Protection activée." }
                    } else Ghost("Observer seulement", m) {
                        act { Api.post("/admin/content-gating", JSONObject().put("mode", "log")); load.reload(); "Protection en observation." }
                    }
                }
            }
        }
        item {
            Text("L'ancienne appli n'est pas arrêtée : ses utilisateurs (essai ou abonnement) restent servis normalement. " +
                "Ils apparaissent dans « Appareils », filtre « Ancienne appli », hors statistiques.", color = C.Muted, fontSize = 13.sp)
        }
    }
}

// ------------------------------------------------------------------ SebPay

@Composable
fun SebPayScreen() {
    val act = rememberAction()
    var result by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Relit chez SebPay les 30 derniers paiements réussis dont le client (nom, e-mail, téléphone) manque, et les range sur l'appareil " +
            "qui a payé. Les clients apparaissent ensuite sur la fiche de l'appareil et dans la recherche.", color = C.Muted, fontSize = 14.sp)
        Btn("Récupérer les clients", Modifier.fillMaxWidth()) {
            act {
                val r = Api.post("/admin/sebpay-customers", JSONObject())
                result = "${r.optInt("checked")} paiement(s) vérifié(s), ${r.optInt("saved")} client(s) enregistré(s)."
                "Terminé."
            }
        }
        result?.let { Panel { Text(it, color = C.Green) } }
    }
}
