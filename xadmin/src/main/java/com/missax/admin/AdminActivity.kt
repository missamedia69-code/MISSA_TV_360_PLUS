package com.missax.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Pages de l'appli. Les onglets du bas sont les 5 premières. */
sealed class Page(val title: String) {
    data object Home : Page("Accueil")
    data object Devices : Page("Appareils")
    data object Tickets : Page("Tickets")
    data object Promos : Page("Bannières")
    data object More : Page("Plus")
    data object Stats : Page("Statistiques")
    data object Downloads : Page("Téléchargements du site")
    data class DayDevices(val day: String) : Page("Installés le $day")
    data object Countries : Page("Pays des utilisateurs")
    data class CountryDevices(val country: String) : Page(Pays.name(country))
    data class Device(val code: String) : Page(code)
    data class Messages(val code: String = "") : Page("Messages personnels")
    data class PromoEdit(val promo: JSONObject?) : Page(if (promo == null) "Nouvelle bannière" else "Modifier la bannière")
    data object Contacts : Page("Contacts")
    data object Crashes : Page("Plantages")
    data object Announce : Page("Annonce dans l'appli")
    data object Reminder : Page("Rappel de mise à jour")
    data class CarryOver(val from: String = "", val to: String = "") : Page("Report d'abonnement")
    data object Retire : Page("Protection des contenus")
    data object Grant : Page("Jours offerts")
    data object SebPay : Page("Clients SebPay")
}

private val TABS = listOf(Page.Home, Page.Devices, Page.Tickets, Page.Promos, Page.More)

/** Navigation partagée par les écrans. */
class Nav {
    val stack = mutableStateListOf<Page>(Page.Home)
    val current get() = stack.last()
    fun go(p: Page) { stack.add(p) }
    fun tab(p: Page) { stack.clear(); stack.add(p) }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
}

class AdminActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Api.load(this)
        setContent {
            AdminTheme {
                var logged by remember { mutableStateOf(Api.token.isNotBlank()) }
                Box(Modifier.fillMaxSize().background(C.Bg).windowInsetsPadding(WindowInsets.safeDrawing.let { it })) {
                    if (!logged) Login { logged = true } else Main(onLogout = { Api.save(this@AdminActivity, ""); logged = false })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ connexion

@Composable
private fun Login(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("MISSA X Admin", color = C.Accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Entrez le mot de passe administrateur du site (ADMIN_TOKEN). Il est vérifié par le serveur, puis gardé sur ce téléphone seulement.",
                color = C.Muted, fontSize = 14.sp)
            Field("Mot de passe administrateur", pass, { pass = it.trim() })
            if (error != null) Text(error!!, color = C.Red, fontSize = 14.sp)
            Btn(if (busy) "Vérification…" else "Se connecter", Modifier.fillMaxWidth(), enabled = !busy && pass.length >= 4) {
                busy = true; error = null
                scope.launch {
                    try {
                        Api.check(pass); Api.save(ctx, pass); onDone()
                    } catch (e: ApiError) {
                        error = e.message
                    }
                    busy = false
                }
            }
        }
    }
}

// ------------------------------------------------------------------ cadre principal

@Composable
private fun Main(onLogout: () -> Unit) {
    val nav = remember { Nav() }
    var openTickets by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { openTickets = Api.get("/admin/tickets").optInt("open") }
            delay(5 * 60_000L)
        }
    }
    BackHandler(enabled = nav.stack.size > 1) { nav.back() }
    val page = nav.current
    Column(Modifier.fillMaxSize()) {
        // En-tête : retour (sous-page) et titre.
        Row(
            Modifier.fillMaxWidth().background(C.Surface).padding(horizontal = 8.dp).height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (nav.stack.size > 1) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable { nav.back() }, contentAlignment = Alignment.Center) {
                    Text("←", color = C.Text, fontSize = 22.sp)
                }
            } else {
                Spacer(Modifier.size(8.dp))
            }
            Text(
                if (page == Page.Home) "MISSA X Admin" else page.title, color = C.Text, fontSize = 19.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                Page.Home -> HomeScreen(nav)
                Page.Stats -> StatsScreen()
                Page.Devices -> DevicesScreen(nav)
                Page.Downloads -> DownloadsScreen(nav)
                is Page.DayDevices -> DevicesScreen(nav, page.day)
                Page.Countries -> CountriesScreen(nav)
                is Page.CountryDevices -> DevicesScreen(nav, country = page.country)
                is Page.Device -> DeviceScreen(nav, page.code)
                Page.Tickets -> TicketsScreen(nav) { openTickets = it }
                Page.Promos -> PromosScreen(nav)
                is Page.PromoEdit -> PromoEditScreen(nav, page.promo)
                Page.More -> MoreScreen(nav, onLogout)
                is Page.Messages -> MessagesScreen(nav, page.code)
                Page.Contacts -> ContactsScreen()
                Page.Crashes -> CrashesScreen()
                Page.Announce -> AnnounceScreen()
                Page.Reminder -> ReminderScreen()
                is Page.CarryOver -> CarryOverScreen(page.from, page.to)
                Page.Retire -> RetireScreen()
                Page.Grant -> GrantScreen()
                Page.SebPay -> SebPayScreen()
            }
        }
        // Onglets du bas : 5 grandes cases égales.
        Row(Modifier.fillMaxWidth().background(C.Surface).navigationBarsPadding().height(62.dp)) {
            val root = nav.stack.first()
            TABS.forEach { t ->
                val on = root == t
                Column(
                    Modifier.weight(1f).fillMaxSize().clickable { nav.tab(t) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(width = 34.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(if (on) C.Accent else C.Surface))
                    Spacer(Modifier.height(6.dp))
                    val label = if (t == Page.Tickets && openTickets > 0) "Tickets ($openTickets)" else t.title
                    Text(label, color = if (on) C.Accent else C.Muted, fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Ligne de menu de « Plus ». */
@Composable
fun MenuRow(title: String, sub: String, onClick: () -> Unit) {
    Panel(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(sub, color = C.Muted, fontSize = 13.sp)
            }
            Text("›", color = C.Muted, fontSize = 24.sp)
        }
    }
}

@Composable
fun MoreScreen(nav: Nav, onLogout: () -> Unit) {
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Title("Utilisateurs") }
        item { MenuRow("Messages personnels", "Écrire à un appareil, voir les messages lus") { nav.go(Page.Messages()) } }
        item { MenuRow("Jours offerts", "Ajouter des jours d'abonnement à un code") { nav.go(Page.Grant) } }
        item { MenuRow("Report d'abonnement", "Passer le temps restant d'un ancien code sur MISSA X TV") { nav.go(Page.CarryOver()) } }
        item { MenuRow("Contacts", "E-mails et WhatsApp laissés dans l'appli, export CSV") { nav.go(Page.Contacts) } }
        item { MenuRow("Clients SebPay", "Récupérer nom, e-mail et téléphone des payeurs") { nav.go(Page.SebPay) } }
        item { Title("Application") }
        item { MenuRow("Annonce dans l'appli", "Publier, remplacer ou arrêter l'annonce") { nav.go(Page.Announce) } }
        item { MenuRow("Rappel de mise à jour", "Versions en circulation, rappel aux retardataires") { nav.go(Page.Reminder) } }
        item { MenuRow("Plantages", "Regroupés par cause, alerte quand ils augmentent") { nav.go(Page.Crashes) } }
        item { MenuRow("Statistiques détaillées", "48 h, 30 jours, heures, pays, provenance, modèles") { nav.go(Page.Stats) } }
        item { MenuRow("Pays des utilisateurs", "Drapeaux, appareils par pays, liste de chaque pays") { nav.go(Page.Countries) } }
        item { MenuRow("Téléchargements du site", "Par jour et cumulés, nouveaux appareils de chaque jour") { nav.go(Page.Downloads) } }
        item { MenuRow("Protection des contenus", "Refuser les contenus sans licence valide") { nav.go(Page.Retire) } }
        item { Title("Compte") }
        item { MenuRow("Page d'administration du site", Api.SITE + "/admin/") { open(ctx, Api.SITE + "/admin/") } }
        item { MenuRow("Se déconnecter", "Le mot de passe est effacé de ce téléphone") { confirm = true } }
        item { Text("MISSA X Admin 1.2", color = C.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
    }
    if (confirm) Confirm("Se déconnecter ?", "Il faudra saisir à nouveau le mot de passe administrateur.", "Se déconnecter",
        onDismiss = { confirm = false }, onOk = onLogout)
}
