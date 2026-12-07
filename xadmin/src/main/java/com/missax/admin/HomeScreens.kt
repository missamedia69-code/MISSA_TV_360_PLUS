package com.missax.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

private class HomeData(val stats: JSONObject, val details: JSONObject?, val daily: JSONObject?)

@Composable
fun HomeScreen(nav: Nav) {
    val load = rememberLoad {
        coroutineScope {
            val s = async { Api.get("/admin/stats") }
            val d = async { runCatching { Api.get("/admin/details") }.getOrNull() }
            val y = async { runCatching { Api.get("/admin/downloads-daily") }.getOrNull() }
            HomeData(s.await(), d.await(), y.await())
        }
    }
    Screen(load) { data ->
        val s = data.stats
        item {
            Row(Modifier.fillMaxWidth()) {
                Title("Aujourd'hui", "Mis à jour ${Fmt.ago(s.num("serverTime"))}")
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                Ghost("Actualiser", onClick = load.reload)
            }
        }
        if (!s.optBoolean("statsStarted")) item {
            Panel {
                Title("Statistiques de MISSA X TV pas encore commencées")
                Text("Elles démarrent au premier téléchargement de MISSA X TV sur le site. Les appareils de l'ancienne appli " +
                    "restent servis et visibles dans « Appareils » (Ancienne appli), mais ne comptent pas dans ces chiffres.",
                    color = C.Muted, fontSize = 14.sp)
            }
        }
        data.daily?.takeIf { it.optBoolean("started") }?.let { y ->
            val today = y.list("days").firstOrNull()
            item {
                Title("Téléchargements sur le site", "Depuis le ${Fmt.date(y.num("since"))} · touchez pour le détail")
                Grid(4, 2) { i, m ->
                    when (i) {
                        0 -> Stat("Téléchargés aujourd'hui", Fmt.n(today.num("downloads")), m, C.Blue) { nav.go(Page.Downloads) }
                        1 -> Stat("Nouveaux appareils aujourd'hui", Fmt.n(today.num("installs")), m, C.Accent) {
                            today?.let { nav.go(Page.DayDevices(it.str("day"))) }
                        }
                        2 -> Stat("Téléchargements cumulés", Fmt.n(y.num("totalDownloads")), m, C.Blue) { nav.go(Page.Downloads) }
                        else -> Stat("Appareils cumulés", Fmt.n(y.num("totalInstalls")), m, C.Accent) { nav.go(Page.Downloads) }
                    }
                }
            }
        }
        item {
            val tiles = listOf(
                Triple("Téléchargements 24 h", Fmt.n(s.num("downloadsToday")), C.Blue),
                Triple("Actifs aujourd'hui", Fmt.n(s.num("activeToday")), C.Green),
                Triple("Abonnés", Fmt.n(s.num("subscribed")), C.Accent),
                Triple("En essai", Fmt.n(s.num("inTrial")), C.Blue),
                Triple("Essai fini, pas payé", Fmt.n(s.num("trialOver")), C.Orange),
                Triple("Revenus", Fmt.fcfa(s.num("revenue")), C.Green),
            )
            Grid(tiles.size, 2) { i, m -> Stat(tiles[i].first, tiles[i].second, m, tiles[i].third) }
        }
        data.details?.let { d ->
            val days = d.list("days")
            if (days.isNotEmpty()) item {
                Panel {
                    Title("30 derniers jours")
                    LineChart(
                        days.map { it.str("day") },
                        listOf(
                            Series("Téléchargements", C.Blue, days.map { it.num("downloads") }),
                            Series("Installations", C.Accent, days.map { it.num("installs") }),
                        ),
                    )
                }
            }
        }
        item {
            val f = s.optJSONObject("funnel30d")
            Panel {
                Title("Parcours sur 30 jours", "Du téléchargement au paiement")
                val steps = listOf(
                    "Téléchargements" to f.num("downloads"), "Installations" to f.num("installs"),
                    "Encore utilisée après 1 j" to f.num("usedAfterDay1"), "Ont payé" to f.num("paid"),
                )
                Ranking(steps.map { it.first to it.second }, C.Accent)
                val base = f.num("installs").coerceAtLeast(1)
                Text("Conversion installation → paiement : ${"%.1f".format(f.num("paid") * 100.0 / base)} %", color = C.Muted, fontSize = 13.sp)
            }
        }
        item {
            Title("Parc d'appareils")
            val tiles = listOf(
                Triple("Appareils au total", Fmt.n(s.num("devices")), C.Text),
                Triple("Nouveaux sur 7 j", Fmt.n(s.num("newDevices7d")), C.Blue),
                Triple("Encore installée", Fmt.n(s.num("stillInstalled")), C.Green),
                Triple("Sans nouvelles 3-7 j", Fmt.n(s.num("silent")), C.Orange),
                Triple("Désinstallée probable", Fmt.n(s.num("probablyUninstalled")), C.Red),
                Triple("Abonnement expiré", Fmt.n(s.num("subExpired")), C.Muted),
            )
            Grid(tiles.size, 2) { i, m -> Stat(tiles[i].first, tiles[i].second, m, tiles[i].third) { nav.tab(Page.Devices) } }
        }
        item {
            Title("Téléchargements")
            val tiles = listOf(
                Triple("Au total", Fmt.n(s.num("downloads")), C.Text),
                Triple("Sur 7 jours", Fmt.n(s.num("downloads7d")), C.Blue),
                Triple("Version légère 7 j", Fmt.n(s.num("downloadsLight7d")), C.Purple),
                Triple("Paiements", Fmt.n(s.num("payments")), C.Green),
            )
            Grid(tiles.size, 2) { i, m -> Stat(tiles[i].first, tiles[i].second, m, tiles[i].third) }
        }
        item {
            Panel {
                Title("Versions en circulation", "Signe de vie des 7 derniers jours")
                Ranking(s.list("versions").map { it.str("version") to it.num("n") }, C.Purple)
            }
        }
        item {
            val c = s.optJSONObject("contentAccess7d")
            Panel {
                Title("Protection des contenus", "7 derniers jours")
                Line("Mode", if (c.str("mode") == "on") "Active (contenus refusés sans jeton)" else "Observation seulement",
                    if (c.str("mode") == "on") C.Green else C.Orange)
                Line("Avec jeton", Fmt.n(c.num("withToken")))
                Line("Sans jeton", Fmt.n(c.num("without")))
            }
        }
        item { Btn("Statistiques détaillées", Modifier.fillMaxWidth()) { nav.go(Page.Stats) } }
    }
}

@Composable
fun StatsScreen() {
    val load = rememberLoad { Api.get("/admin/details") }
    var range by remember { mutableStateOf("30") }
    Screen(load) { d ->
        item { Text("Fuseau : ${d.str("timezone")}", color = C.Muted, fontSize = 13.sp) }
        item { Choice(listOf("30" to "30 jours", "48" to "48 heures", "fcfa" to "Revenus"), range) { range = it } }
        item {
            Panel {
                when (range) {
                    "48" -> {
                        val h = d.list("hours")
                        LineChart(h.map { it.str("hour") }, listOf(
                            Series("Téléchargements", C.Blue, h.map { it.num("downloads") }),
                            Series("Installations", C.Accent, h.map { it.num("installs") }),
                        ))
                    }
                    "fcfa" -> {
                        val days = d.list("days")
                        LineChart(days.map { it.str("day") }, listOf(Series("Revenus", C.Green, days.map { it.num("fcfa") })), Fmt::fcfa)
                        Text("Paiements sur 30 jours : ${Fmt.n(days.sumOf { it.num("payments") })} · " +
                            Fmt.fcfa(days.sumOf { it.num("fcfa") }), color = C.Muted, fontSize = 13.sp)
                    }
                    else -> {
                        val days = d.list("days")
                        LineChart(days.map { it.str("day") }, listOf(
                            Series("Téléchargements", C.Blue, days.map { it.num("downloads") }),
                            Series("Installations", C.Accent, days.map { it.num("installs") }),
                        ))
                    }
                }
            }
        }
        item {
            Panel {
                Title("Heures de téléchargement", "30 derniers jours")
                val h = d.list("hourOfDay")
                Columns(h.map { "${it.optInt("hour")} h" }, h.map { it.num("downloads") })
            }
        }
        item {
            Panel {
                Title("Pays", "30 derniers jours")
                Ranking(d.list("countries").map { it.str("country").ifBlank { "?" } to it.num("n") }, C.Blue, 15)
            }
        }
        item {
            Panel {
                Title("Provenance", "Lien suivi avant le téléchargement")
                Ranking(d.list("sources").map { it.str("source") to it.num("n") }, C.Purple, 15)
            }
        }
        item {
            Panel {
                Title("Modèles d'appareils", "Nouvelles installations, 30 jours")
                Ranking(d.list("models").map { it.str("model") to it.num("n") }, C.Accent, 15)
            }
        }
        item {
            Panel {
                Title("Derniers téléchargements")
                d.list("recent").forEach { r ->
                    Line(Fmt.dateTime(r.num("at")), listOf(r.str("country").ifBlank { "?" }, r.str("source")).joinToString(" · "))
                }
            }
        }
    }
}

/** Ligne d'espacement standard. */
val Gap = Arrangement.spacedBy(10.dp)

/** Suivi des téléchargements du site : chaque jour, et le cumul depuis le premier. */
@Composable
fun DownloadsScreen(nav: Nav) {
    val load = rememberLoad { Api.get("/admin/downloads-daily") }
    Screen(load) { y ->
        if (!y.optBoolean("started")) {
            item {
                Panel {
                    Title("Pas encore de téléchargement de MISSA X TV")
                    Text("Le suivi commence au premier téléchargement de MISSA X TV sur le site.", color = C.Muted, fontSize = 14.sp)
                }
            }
            return@Screen
        }
        val days = y.list("days")
        item {
            Grid(2, 2) { i, m ->
                if (i == 0) Stat("Téléchargements cumulés", Fmt.n(y.num("totalDownloads")), m, C.Blue, "depuis le ${Fmt.date(y.num("since"))}")
                else Stat("Appareils cumulés", Fmt.n(y.num("totalInstalls")), m, C.Accent, "installés et ouverts")
            }
        }
        if (days.size > 1) item {
            Panel {
                Title("Cumul")
                val asc = days.reversed()
                LineChart(asc.map { it.str("day") }, listOf(
                    Series("Téléchargements", C.Blue, asc.map { it.num("totalDownloads") }),
                    Series("Appareils", C.Accent, asc.map { it.num("totalInstalls") }),
                ))
            }
        }
        item {
            Text("Par jour (heure du Cameroun). Touchez un jour pour voir ses nouveaux appareils. " +
                "Un téléchargement n'est pas lié à un appareil : l'appareil apparaît quand l'appli est ouverte.",
                color = C.Muted, fontSize = 13.sp)
        }
        days.forEach { d ->
            item(key = d.str("day")) {
                Panel(onClick = { nav.go(Page.DayDevices(d.str("day"))) }) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(d.str("day"), color = C.Text, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            modifier = Modifier.weight(1f))
                        Text("›", color = C.Muted, fontSize = 22.sp)
                    }
                    Grid(2, 2) { i, m ->
                        if (i == 0) Text("${Fmt.n(d.num("downloads"))} téléchargement(s)", color = C.Blue, fontSize = 14.sp, modifier = m)
                        else Text("${Fmt.n(d.num("installs"))} nouvel(s) appareil(s)", color = C.Accent, fontSize = 14.sp, modifier = m)
                    }
                    Text("Cumul : ${Fmt.n(d.num("totalDownloads"))} téléchargements · ${Fmt.n(d.num("totalInstalls"))} appareils",
                        color = C.Muted, fontSize = 12.sp)
                }
            }
        }
    }
}
