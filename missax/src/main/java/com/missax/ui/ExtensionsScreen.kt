package com.missax.ui

import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.horizontalScroll

import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.layout.statusBarsPadding

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.app
import com.missax.R
import com.missax.XApp
import com.missax.core.net.PhoneInput
import com.missax.core.plugins.ExtensionConfig
import com.missax.core.plugins.ExtensionTest
import com.missax.core.plugins.Extensions
import com.missax.core.plugins.RepoManifest
import com.missax.core.plugins.Repositories
import com.missax.core.plugins.SitePlugin
import com.missax.core.universe.XUniverse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Contenu d'un dépôt, lu une fois puis gardé tant que l'écran est ouvert. */
private class RepoInfo(val manifest: RepoManifest?, val plugins: List<SitePlugin>)

private enum class ExtTab(val label: Int) { REPOS(R.string.ext_tab_repos), INSTALLED(R.string.ext_tab_installed), CONFIG(R.string.ext_tab_config) }

/**
 * Gestionnaire d'extensions (section 19), après le code administrateur : Dépôts · Installées ·
 * Configuration. Installer, désinstaller, activer ou mettre à jour se fait sans redémarrer.
 */
@Composable
fun ExtensionsScreen() {
    val ext by Extensions.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(ExtTab.REPOS) }
    var openRepo by rememberSaveable { mutableStateOf<String?>(null) }
    val repos = remember { mutableStateMapOf<String, RepoInfo?>() }
    // Confirmation « la configuration MISSA annulera ce changement » avant toute modification.
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val guard: (() -> Unit) -> Unit = { action -> if (Extensions.syncDisabled) action() else pending = action }

    // Sous la barre d'état et au-dessus de la barre de navigation (l'en-tête passait sous
    // l'heure et le réseau sur téléphone). Téléphone : titre puis onglets sur deux lignes.
    val compact = isCompact()
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = screenPadding())) {
        // La recherche de focus de Compose saute les onglets depuis « ‹ Paramètres » (le titre
        // entre les deux) : liens explicites pour la télécommande.
        val tabFocus = remember { ExtTab.entries.map { FocusRequester() } }
        val backFocus = remember { FocusRequester() }
        val tabs: @Composable () -> Unit = {
            ExtTab.entries.forEachIndexed { i, t ->
                TextTab(stringResource(t.label), t == tab, Modifier.focusRequester(tabFocus[i]).focusProperties {
                    left = if (i == 0) backFocus else tabFocus[i - 1]
                    if (i < tabFocus.lastIndex) right = tabFocus[i + 1]
                }, fontSize = if (compact) 14 else 15) { tab = t; openRepo = null }
            }
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionLink(if (compact) "" else stringResource(R.string.ext_back),
                Modifier.focusRequester(backFocus).focusProperties { right = tabFocus[0] }, icon = "‹", dim = true) { Nav.back() }
            Text(stringResource(R.string.ext_title), color = XColors.Text, fontSize = if (compact) 19.sp else 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, end = 16.dp))
            if (!compact) tabs()
            Spacer(Modifier.weight(1f))
            if (ext.loading) Text(stringResource(R.string.ext_syncing), color = XColors.TextDim, fontSize = 12.sp, maxLines = 1)
        }
        if (compact) Row(Modifier.horizontalScroll(rememberScrollState())) { tabs() }
        when (tab) {
            ExtTab.REPOS -> openRepo?.let { url -> RepoContent(url, repos, guard) { openRepo = null } }
                ?: ReposTab(repos, guard) { openRepo = it }
            ExtTab.INSTALLED -> InstalledTab(guard)
            ExtTab.CONFIG -> ConfigTab()
        }
    }

    pending?.let { action ->
        XDialog({ pending = null }) {
            DialogText(stringResource(R.string.ext_sync_warn))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                XButton(stringResource(R.string.yes)) { pending = null; Extensions.setSync(false); action() }
                XButton(stringResource(R.string.no), primary = false) { pending = null; action() }
            }
        }
    }
}

/** Lit (ou relit) un dépôt dans [cache]. */
private fun loadRepo(url: String, cache: MutableMap<String, RepoInfo?>, force: Boolean = false) {
    if (!force && cache.containsKey(url)) return
    cache[url] = null
    XApp.scope.launch {
        val manifest = Repositories.manifest(url)
        val plugins = if (manifest != null) Repositories.plugins(url) else emptyList()
        withContext(Dispatchers.Main) { cache[url] = RepoInfo(manifest, plugins) }
    }
}

// ---------------------------------------------------------------------------------- Dépôts

@Composable
private fun ReposTab(cache: MutableMap<String, RepoInfo?>, guard: (() -> Unit) -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val ext by Extensions.state.collectAsState()
    val repos = remember(ext.generation) { Extensions.repositories() }
    val installed = remember(ext.generation) { Extensions.config }
    var adding by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.ext_copied)
    val updated = stringResource(R.string.ext_done_n, 0)
    // Au retour d'un dépôt ouvert, le focus revient en haut de la liste (pas sur « Paramètres »).
    val top = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { top.requestFocus() } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
        item { ActionLink(stringResource(R.string.ext_repo_add), Modifier.focusRequester(top), icon = "+") { adding = true } }
        if (repos.isEmpty()) item { DialogText(stringResource(R.string.ext_repo_none), dim = true) }
        items(repos, key = { it }) { url ->
            LaunchedEffect(url) { loadRepo(url, cache) }
            val info = cache[url]
            val count = installed.count { it.repositoryUrl == url }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).focusCard(RoundedCornerShape(10.dp)) { onOpen(url) }.padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ExtIcon(info?.manifest?.iconUrl, info?.manifest?.name ?: url.substringAfter("://"))
                    Column(Modifier.weight(1f)) {
                        Text(info?.manifest?.name ?: url.substringAfter("://").substringBefore('/'), color = XColors.Text, fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(url, color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                !cache.containsKey(url) || info == null -> stringResource(R.string.ext_repo_loading)
                                info.manifest == null -> stringResource(R.string.ext_repo_unreachable)
                                else -> stringResource(R.string.ext_repo_count, info.plugins.size, count)
                            },
                            color = if (info != null && info.manifest == null) XColors.Error else XColors.TextDim, fontSize = 12.sp,
                        )
                    }
                }
                IconAction(R.drawable.ic_more_vert, stringResource(R.string.ext_more)) { menu = url }
            }
        }
    }

    if (adding) AddRepoDialog(onClose = { adding = false }) { url, info ->
        cache[url] = info
        guard { Extensions.addRepository(url) }
        adding = false
    }
    menu?.let { url ->
        val info = cache[url]
        ActionMenu(onClose = { menu = null }, actions = listOf(
            stringResource(R.string.ext_repo_open) to { onOpen(url) },
            stringResource(R.string.ext_repo_refresh) to { loadRepo(url, cache, force = true) },
            stringResource(R.string.ext_repo_install_all) to {
                guard {
                    scope.launch {
                        info?.plugins?.filter { p -> p.status != 0 && installed.none { it.repositoryUrl == url && it.internalName.equals(p.internalName, true) } }
                            ?.forEach { Extensions.install(url, it) }
                    }
                }
            },
            stringResource(R.string.ext_repo_update_all) to {
                scope.launch {
                    val n = installed.filter { it.repositoryUrl == url }
                        .count { Extensions.update(Extensions.pathOf(it), info?.plugins) == Extensions.UpdateResult.UPDATED }
                    Toast.makeText(context, updated.replace("0", n.toString()), Toast.LENGTH_SHORT).show()
                }
            },
            stringResource(R.string.ext_repo_copy) to { copyText(context, url); Toast.makeText(context, copied, Toast.LENGTH_SHORT).show() },
            stringResource(R.string.ext_repo_remove) to { removing = url },
        ))
    }
    removing?.let { url ->
        val name = cache[url]?.manifest?.name ?: url
        XDialog({ removing = null }) {
            DialogText(stringResource(R.string.ext_repo_remove_confirm, name, installed.count { it.repositoryUrl == url }))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                XButton(stringResource(R.string.ext_repo_remove)) {
                    removing = null
                    guard { scope.launch { Extensions.removeRepository(url); cache.remove(url); runCatching { top.requestFocus() } } }
                }
                XButton(stringResource(R.string.cancel), primary = false) { removing = null }
            }
        }
    }
}

/** Ajouter un dépôt : adresse (ou QR code sur TV), aperçu, confirmation. */
@Composable
private fun AddRepoDialog(onClose: () -> Unit, onAdd: (String, RepoInfo) -> Unit) {
    val context = LocalContext.current
    val tv = remember { isTv(context) }
    var text by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Pair<String, RepoInfo>?>(null) }
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.ext_repo_address)
    val phone = remember { if (tv) PhoneInput(title, AccentColor.current.hex(), AccentColor.current.hex(AccentColor.current.on)) { v -> XApp.scope.launch(Dispatchers.Main) { text = v; found = null } } else null }
    val qr = remember { phone?.start() }
    val main = remember { FocusRequester() }
    LaunchedEffect(found) { if (found != null) runCatching { main.requestFocus() } }
    DisposableEffect(Unit) { onDispose { phone?.stop() } }

    fun check() {
        if (checking || text.isBlank()) return
        checking = true; error = false; found = null
        scope.launch {
            val url = Repositories.parseRepoUrl(text)
            val manifest = url?.let { Repositories.manifest(it) }
            val plugins = if (url != null && manifest != null) Repositories.plugins(url) else emptyList()
            checking = false
            if (url == null || manifest == null) error = true else found = url to RepoInfo(manifest, plugins)
        }
    }

    XDialog(onClose, width = 720.dp) {
        DialogTitle(stringResource(R.string.ext_repo_add))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InputField(text, { text = it; found = null; error = false }, title, Modifier.fillMaxWidth(), onSubmit = { check() })
                when {
                    checking -> DialogText(stringResource(R.string.ext_repo_checking), dim = true)
                    error -> Text(stringResource(R.string.ext_repo_invalid), color = XColors.Error, fontSize = 14.sp)
                    found != null -> found?.let { (url, info) ->
                        Column {
                            Text(stringResource(R.string.ext_repo_preview, info.manifest?.name ?: url, info.plugins.size),
                                color = XColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            info.manifest?.description?.let { DialogText(it, dim = true) }
                            Text(url, color = XColors.TextDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Un seul bouton « Vérifier » puis « Ajouter ce dépôt » : il garde le focus.
                    val f = found
                    XButton(stringResource(if (f != null) R.string.ext_repo_confirm else R.string.ext_repo_check), modifier = Modifier.focusRequester(main)) {
                        if (f != null) onAdd(f.first, f.second) else check()
                    }
                    XButton(stringResource(R.string.cancel), primary = false, onClick = onClose)
                }
            }
            if (tv) Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(200.dp)) {
                if (qr != null) {
                    QrImage(qr, 170.dp)
                    Text(stringResource(R.string.ext_repo_qr), color = XColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                } else Text(stringResource(R.string.ext_repo_qr_none), color = XColors.TextDim, fontSize = 12.sp)
            }
        }
    }
}

/** Toutes les extensions d'un dépôt : recherche, filtres Langue / Type, installer sans redémarrer. */
@Composable
private fun RepoContent(url: String, cache: MutableMap<String, RepoInfo?>, guard: (() -> Unit) -> Unit, onBack: () -> Unit) {
    val ext by Extensions.state.collectAsState()
    LaunchedEffect(url) { loadRepo(url, cache) }
    val info = cache[url]
    val installed = remember(ext.generation) { Extensions.config.filter { it.repositoryUrl == url } }
    var query by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf<String?>(null) }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var filters by remember { mutableStateOf(false) }
    val busy = remember { mutableStateMapOf<String, String>() }
    val scope = rememberCoroutineScope()
    val plugins = info?.plugins.orEmpty()
    val shown = remember(plugins, query, lang, type) {
        val q = query.trim().lowercase()
        plugins.filter { p ->
            (q.isEmpty() || p.name.lowercase().contains(q) || p.internalName.lowercase().contains(q)) &&
                (lang == null || p.language == lang) && (type == null || p.tvTypes?.contains(type) == true)
        }.sortedBy { it.name.lowercase() }
    }
    val failedFmt = stringResource(R.string.ext_install_failed, "%s")

    // La ligne ouverte disparaît : le focus va sur le retour au lieu de remonter en haut.
    val top = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { top.requestFocus() } }
    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActionLink(info?.manifest?.name ?: url, Modifier.focusRequester(top), icon = "‹", dim = true, onClick = onBack)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InputField(query, { query = it }, stringResource(R.string.ext_search_hint), Modifier.weight(1f), search = true)
            lang?.let { l -> ActiveFilter(l) { lang = null } }
            type?.let { t -> ActiveFilter(t) { type = null } }
            ActionLink(stringResource(R.string.filters), icon = "☰") { filters = true }
        }
        if (info == null) DialogText(stringResource(R.string.ext_repo_loading), dim = true)
        else if (shown.isEmpty()) DialogText(stringResource(R.string.ext_none_found), dim = true)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
            items(shown, key = { it.internalName }) { p ->
                val entry = installed.firstOrNull { it.internalName.equals(p.internalName, true) }
                val version = entry?.let { Extensions.installedVersion(it) } ?: 0
                Row(Modifier.padding(vertical = 6.dp, horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ExtIcon(p.iconUrl, p.name)
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(
                            listOfNotNull("v${p.version}", p.language, p.tvTypes?.take(4)?.joinToString(", ")?.ifBlank { null },
                                p.fileSize?.takeIf { it > 0 }?.let { sizeLabel(it) }).joinToString(" · "),
                            color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        p.description?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = XColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    // Une seule action par ligne, dont le libellé change : le focus de la
                    // télécommande reste dessus pendant et après l'installation.
                    val state = busy[p.internalName]
                    val installing = stringResource(R.string.ext_installing)
                    fun install() {
                        busy[p.internalName] = installing
                        scope.launch {
                            val ok = Extensions.install(url, p)
                            if (ok) busy.remove(p.internalName) else busy[p.internalName] = failedFmt.format(p.name)
                        }
                    }
                    if (entry != null && state == null && p.version <= version) {
                        Text("✓ " + stringResource(R.string.ext_installed), color = XColors.Positive, fontSize = 13.sp)
                    }
                    val broken = stringResource(R.string.ext_broken)
                    val labels = listOf(stringResource(R.string.ext_install), stringResource(R.string.ext_update), stringResource(R.string.ext_uninstall))
                    val (label, icon, action) = when {
                        state != null -> Triple(state, null, {})
                        p.status == 0 -> Triple(broken, null, {})
                        entry == null -> Triple(labels[0], "⬇") { guard { install() } }
                        p.version > version -> Triple(labels[1], "↻") { install() }
                        else -> Triple(labels[2], null) { guard { scope.launch { Extensions.uninstall(Extensions.pathOf(entry)) } } }
                    }
                    ActionLink(label, icon = icon, dim = icon == null, onClick = action)
                }
            }
        }
    }

    if (filters) XDialog({ filters = false }) {
        DialogTitle(stringResource(R.string.filters))
        LazyColumn(Modifier.weight(1f, fill = false)) {
            item { Text(stringResource(R.string.ext_lang), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            item { ChoiceRow(stringResource(R.string.ext_all), lang == null) { lang = null } }
            items(plugins.mapNotNull { it.language }.distinct().sorted()) { l -> ChoiceRow(l, lang == l) { lang = l } }
            item { Text(stringResource(R.string.ext_type), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            item { ChoiceRow(stringResource(R.string.ext_all), type == null) { type = null } }
            items(plugins.flatMap { it.tvTypes.orEmpty() }.distinct().sorted()) { t -> ChoiceRow(t, type == t) { type = t } }
        }
        XButton(stringResource(R.string.done), primary = false) { filters = false }
    }
}

// ---------------------------------------------------------------------------------- Installées

private enum class ExtSort(val label: Int) { NAME(R.string.ext_sort_name), REPO(R.string.ext_sort_repo), STATE(R.string.ext_sort_state) }

@Composable
private fun InstalledTab(guard: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val ext by Extensions.state.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    val all = remember(ext.generation, tick) { Extensions.list() }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(ExtSort.NAME) }
    var errorsOnly by rememberSaveable { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var universes by remember { mutableStateOf<Extensions.Info?>(null) }
    var testing by remember { mutableStateOf<Extensions.Info?>(null) }
    var menu by remember { mutableStateOf<Extensions.Info?>(null) }
    var updatingAll by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val doneFmt = stringResource(R.string.ext_done_n, 0)
    val list = remember(all, query, sort, errorsOnly) {
        val q = query.trim().lowercase()
        all.filter { (q.isEmpty() || it.name.lowercase().contains(q) || it.sources.any { s -> s.lowercase().contains(q) }) && (!errorsOnly || it.error != null) }
            .let { l ->
                when (sort) {
                    ExtSort.NAME -> l.sortedBy { it.name.lowercase() }
                    ExtSort.REPO -> l.sortedWith(compareBy({ it.repository }, { it.name.lowercase() }))
                    ExtSort.STATE -> l.sortedWith(compareBy({ it.error == null }, { !it.enabled }, { it.name.lowercase() }))
                }
            }
    }

    Column(Modifier.fillMaxSize()) {
        // Simplifié (demande du propriétaire) : recherche, puis 3 contrôles en grille, puis la
        // liste. Chaque ligne n'a qu'un nom complet, son état et un seul bouton d'actions.
        InputField(query, { query = it }, stringResource(R.string.ext_search_hint), Modifier.fillMaxWidth(), search = true)
        ControlGrid(listOf(
            { m -> GridSelect(stringResource(R.string.ext_sort), stringResource(sort.label), m) { sorting = true } },
            { m -> GridTab(stringResource(R.string.ext_with_errors), errorsOnly, m) { errorsOnly = !errorsOnly } },
            { m ->
                GridTab(if (updatingAll) stringResource(R.string.ext_installing) else "↻ " + stringResource(R.string.ext_update_all), false, m) {
                    if (!updatingAll) {
                        updatingAll = true
                        scope.launch {
                            val n = all.count { Extensions.update(it.file) == Extensions.UpdateResult.UPDATED }
                            updatingAll = false
                            Toast.makeText(context, doneFmt.replace("0", n.toString()), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
        ), Modifier.padding(top = 8.dp))
        Text(
            stringResource(R.string.ext_summary, all.size, all.count { it.enabled }, all.count { it.error != null }),
            color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
        )
        if (list.isEmpty()) DialogText(stringResource(R.string.ext_none_found), dim = true)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
            items(list, key = { it.file }) { e ->
                val state = when {
                    e.error != null -> XColors.Error
                    e.enabled -> XColors.Positive
                    else -> XColors.TextDim
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        .focusCard(RoundedCornerShape(12.dp)) { menu = e }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(state))
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (e.priority) "★ " else "") + e.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, color = if (e.enabled) XColors.Text else XColors.TextDim,
                        )
                        Text(
                            e.error ?: stringResource(R.string.ext_line,
                                stringResource(if (e.enabled) R.string.ext_enabled else R.string.ext_disabled), e.sources.size, e.version),
                            color = if (e.error != null) XColors.Error else XColors.TextDim, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text("⋮", color = XColors.TextDim, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (sorting) XDialog({ sorting = false }) {
        DialogTitle(stringResource(R.string.ext_sort))
        ExtSort.entries.forEach { s -> ChoiceRow(stringResource(s.label), s == sort) { sort = s; sorting = false } }
    }
    menu?.let { e ->
        ActionMenu(onClose = { menu = null }, title = e.name, subtitle = stringResource(R.string.ext_info,
            e.repository.substringAfter("://").substringBefore('/'), e.version, e.sources.size), actions = listOfNotNull(
            stringResource(if (e.enabled) R.string.ext_disable else R.string.ext_enable) to {
                guard { scope.launch { Extensions.setEnabled(e.file, !e.enabled); tick++ } }
            },
            stringResource(R.string.ext_choose_universes) to { universes = e },
            stringResource(R.string.ext_test) to { testing = e },
            (if (e.priority) "☆ " else "★ ") + stringResource(R.string.ext_priority) to { Extensions.setPriority(e.file, !e.priority); tick++ },
            e.openSettings?.let { open ->
                stringResource(R.string.ext_settings) to { com.missax.core.plugins.PluginPopups.pauseForSettings(); runCatching { open(com.lagradost.cloudstream3.CommonActivity.activity ?: context) }; Unit }
            },
            stringResource(R.string.ext_update) to { scope.launch { Extensions.update(e.file); tick++ }; Unit },
            stringResource(R.string.ext_uninstall) to { guard { scope.launch { Extensions.uninstall(e.file) } } },
        ))
    }
    universes?.let { e -> UniversesDialog(e) { universes = null; tick++ } }
    testing?.let { e -> TestDialog(e) { testing = null } }
}

/** Univers de l'extension entière, puis source par source (hérité / Auto / Aucun / choisis). */
@Composable
private fun UniversesDialog(e: Extensions.Info, onClose: () -> Unit) {
    var whole by remember { mutableStateOf(Extensions.extensionUniverses(e.file)) }
    var source by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    XDialog(onClose, width = 720.dp) {
        DialogTitle(e.name + " · " + stringResource(R.string.ext_universes))
        LazyColumn(Modifier.weight(1f, fill = false)) {
            item { Text(stringResource(R.string.ext_universes_whole), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            item {
                FlowRow {
                    XUniverse.content.forEach { u ->
                        TextTab(stringResource(u.shortTitle), u.id in whole) {
                            whole = if (u.id in whole) whole - u.id else whole + u.id
                            Extensions.setUniverses(e.file, whole)
                        }
                    }
                }
            }
            item { Text(stringResource(R.string.ext_universes_auto_hint), color = XColors.TextDim, fontSize = 12.sp) }
            if (e.sources.size > 1) {
                item { Text(stringResource(R.string.ext_universes_sources), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
                items(e.sources) { s ->
                    tick.hashCode()
                    val v = Extensions.sourceSetting(e.file, s)
                    SelectLink(s, sourceLabel(v)) { source = s }
                }
            }
        }
        XButton(stringResource(R.string.done), primary = false, onClick = onClose)
    }
    source?.let { s ->
        var v by remember(s) { mutableStateOf(Extensions.sourceSetting(e.file, s)) }
        fun set(value: Set<String>?) { v = value; Extensions.setSourceSetting(e.file, s, value); tick++ }
        XDialog({ source = null }) {
            DialogTitle(s)
            ChoiceRow(stringResource(R.string.ext_src_inherit), v == null) { set(null) }
            ChoiceRow(stringResource(R.string.ext_src_auto), v?.isEmpty() == true) { set(emptySet()) }
            ChoiceRow(stringResource(R.string.ext_src_none), v == setOf(Extensions.NONE)) { set(setOf(Extensions.NONE)) }
            Text(stringResource(R.string.ext_src_custom), color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            FlowRow {
                XUniverse.content.forEach { u ->
                    val on = v?.contains(u.id) == true
                    TextTab(stringResource(u.shortTitle), on) {
                        val base = v.orEmpty() - Extensions.NONE
                        val next = if (on) base - u.id else base + u.id
                        set(next.ifEmpty { emptySet() })
                    }
                }
            }
            XButton(stringResource(R.string.done), primary = false) { source = null }
        }
    }
}

@Composable
private fun sourceLabel(v: Set<String>?): String = when {
    v == null -> stringResource(R.string.ext_src_inherit)
    v.isEmpty() -> stringResource(R.string.ext_src_auto)
    v == setOf(Extensions.NONE) -> stringResource(R.string.ext_src_none)
    else -> XUniverse.content.filter { it.id in v }.map { stringResource(it.shortTitle) }.joinToString(", ")
}

/** Test des sources de l'extension : accueil, recherche, lien vidéo (✓ / ✗ avec l'erreur). */
@Composable
private fun TestDialog(e: Extensions.Info, onClose: () -> Unit) {
    val ext by Extensions.state.collectAsState()
    val apis = remember { ext.providers.filter { it.sourcePlugin == e.file } }
    val results = remember { mutableStateMapOf<String, List<ExtensionTest.Result>>() }
    var running by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        for (api in apis) {
            results[api.name] = emptyList()
            ExtensionTest.run(api) { r -> XApp.scope.launch(Dispatchers.Main) { results[api.name] = results[api.name].orEmpty() + r } }
        }
        running = false
    }
    XDialog(onClose, width = 760.dp) {
        DialogTitle(stringResource(R.string.ext_test) + " · " + e.name)
        if (apis.isEmpty()) DialogText(stringResource(R.string.ext_test_no_source), dim = true)
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(apis, key = { it.name }) { api ->
                Text(api.name, color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                results[api.name].orEmpty().forEach { r ->
                    val step = stringResource(
                        when (r.step) {
                            ExtensionTest.Step.HOME -> R.string.ext_step_home
                            ExtensionTest.Step.SEARCH -> R.string.ext_step_search
                            ExtensionTest.Step.LINK -> R.string.ext_step_link
                        }
                    )
                    Row {
                        Text(if (r.ok) "✓" else "✗", color = if (r.ok) XColors.Positive else XColors.Error, fontSize = 14.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                        Text("$step : ${r.detail}", color = XColors.TextDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (running) DialogText(stringResource(R.string.ext_testing), dim = true)
        XButton(stringResource(R.string.close), primary = false, onClick = onClose)
    }
}

// ---------------------------------------------------------------------------------- Configuration

@Composable
private fun ConfigTab() {
    val context = LocalContext.current
    val ext by Extensions.state.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    val sync = remember(ext.generation, tick) { !Extensions.syncDisabled }
    var diff by remember { mutableStateOf<Extensions.Diff?>(null) }
    var comparing by remember { mutableStateOf(false) }
    var compareFailed by remember { mutableStateOf(false) }
    var importUrl by remember { mutableStateOf(false) }
    var revert by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val doneFmt = stringResource(R.string.ext_cfg_import_done, 0)
    val bad = stringResource(R.string.ext_cfg_import_bad)
    val exported = stringResource(R.string.ext_exported, "%s")
    val failed = stringResource(R.string.ext_export_failed)

    fun importText(text: String?) {
        val list = text?.let { ExtensionConfig.parseList(it) }
        if (list == null) Toast.makeText(context, bad, Toast.LENGTH_LONG).show()
        else {
            Extensions.import(list); tick++
            Toast.makeText(context, doneFmt.replace("0", list.size.toString()), Toast.LENGTH_LONG).show()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        importText(runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull())
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            val last = Extensions.lastCheck
            val ago = when {
                last <= 0 -> stringResource(R.string.ext_cfg_never)
                System.currentTimeMillis() - last < 60_000 -> stringResource(R.string.ext_cfg_now)
                else -> stringResource(R.string.ext_cfg_ago, ((System.currentTimeMillis() - last) / 60_000).toInt())
            }
            DialogText(if (sync) stringResource(R.string.ext_cfg_following, ago) else stringResource(R.string.ext_cfg_own), dim = true)
        }
        item { Toggle(stringResource(R.string.ext_cfg_sync), sync) { Extensions.setSync(it); tick++ } }
        item {
            FlowRow {
                ActionLink(stringResource(R.string.ext_cfg_update), icon = "↻") { Extensions.syncNow() }
                ActionLink(stringResource(R.string.ext_cfg_export), icon = "⬇") {
                    val where = exportExtensionsConfig(context, Extensions.exportJson())
                    Toast.makeText(context, where?.let { exported.format(it) } ?: failed, Toast.LENGTH_LONG).show()
                }
                ActionLink(stringResource(R.string.ext_cfg_share), icon = "↗") {
                    val send = Intent(Intent.ACTION_SEND).setType("application/json")
                        .putExtra(Intent.EXTRA_SUBJECT, "missa_extensions_config.json")
                        .putExtra(Intent.EXTRA_TEXT, Extensions.exportJson())
                    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
        item {
            FlowRow {
                ActionLink(stringResource(if (comparing) R.string.ext_cfg_comparing else R.string.ext_cfg_compare), icon = "⇄") {
                    if (!comparing) {
                        comparing = true; compareFailed = false
                        scope.launch { diff = Extensions.compareWithOnline(); compareFailed = diff == null; comparing = false }
                    }
                }
                ActionLink(stringResource(R.string.ext_cfg_import_file), icon = "📄") {
                    runCatching { picker.launch(arrayOf("application/json", "text/plain", "*/*")) }
                }
                ActionLink(stringResource(R.string.ext_cfg_import_url), icon = "🔗") { importUrl = true }
                ActionLink(stringResource(R.string.ext_cfg_revert), icon = "⟲", dim = true) { revert = true }
            }
        }
        if (compareFailed) item { Text(stringResource(R.string.ext_cfg_compare_failed), color = XColors.Error, fontSize = 14.sp) }
        diff?.let { d ->
            if (d.added.isEmpty() && d.removed.isEmpty() && d.universes.isEmpty()) item { DialogText(stringResource(R.string.ext_cfg_same)) }
            items(d.added) { Text("+ $it", color = XColors.Positive, fontSize = 14.sp) }
            items(d.removed) { Text("− $it", color = XColors.Error, fontSize = 14.sp) }
            items(d.universes) { Text("~ $it · " + stringResource(R.string.ext_universes), color = XColors.Text, fontSize = 14.sp) }
        }
    }

    if (importUrl) {
        var text by remember { mutableStateOf("") }
        XDialog({ importUrl = false }) {
            DialogTitle(stringResource(R.string.ext_cfg_import_url))
            InputField(text, { text = it }, stringResource(R.string.ext_cfg_url_hint), Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                XButton(stringResource(R.string.ok)) {
                    importUrl = false
                    scope.launch {
                        val body = runCatching { app.get(Repositories.raw(text.trim()), timeout = 30L).text }.getOrNull()
                        importText(body)
                    }
                }
                XButton(stringResource(R.string.cancel), primary = false) { importUrl = false }
            }
        }
    }
    if (revert) XDialog({ revert = false }) {
        DialogText(stringResource(R.string.ext_cfg_revert_confirm))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            XButton(stringResource(R.string.ext_cfg_revert)) { revert = false; Extensions.revertToMissa(); tick++ }
            XButton(stringResource(R.string.cancel), primary = false) { revert = false }
        }
    }
}

// ---------------------------------------------------------------------------------- Commun

private fun sizeLabel(bytes: Long): String =
    if (bytes >= 1_048_576) "%.1f Mo".format(bytes / 1_048_576.0) else "${(bytes + 1023) / 1024} Ko"

/** Menu « ⋮ » : actions en lignes, sans fond. */
@Composable
private fun ActionMenu(onClose: () -> Unit, actions: List<Pair<String, () -> Unit>>, title: String? = null, subtitle: String? = null) {
    XDialog(onClose, width = 420.dp) {
        title?.let { DialogTitle(it) }
        subtitle?.let { DialogText(it, dim = true) }
        actions.forEach { (label, action) -> ChoiceRow(label, false, radio = false) { onClose(); action() } }
    }
}

/** Icône d'extension ou de dépôt, sinon son initiale. */
@Composable
private fun ExtIcon(url: String?, name: String) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(XColors.SurfaceHigh), contentAlignment = Alignment.Center) {
        var failed by remember(url) { mutableStateOf(false) }
        if (url != null && !failed) AsyncImage(url, null, contentScale = ContentScale.Crop, onError = { failed = true }, modifier = Modifier.fillMaxSize())
        else Text(name.take(1).uppercase(), color = XColors.TextDim, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
