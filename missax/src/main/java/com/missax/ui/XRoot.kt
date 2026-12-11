package com.missax.ui

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.border
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.Profiles
import com.missax.core.player.XPlayer
import com.missax.core.universe.XUniverse

@Composable
fun XRoot() {
    val activity = LocalContext.current as Activity
    var onboarded by remember { mutableStateOf(Prefs.getBoolean("onboarded")) }
    // Section 20 : chargement → langue → coordonnées → accueil en 3 étapes → profil → accueil.
    var booted by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var kindAsked by remember { mutableStateOf(Prefs.getBoolean(Device.ASKED)) }
    var fitDone by remember {
        mutableStateOf(!Device.isTv(activity) || Prefs.getBoolean(ScreenFit.DONE))
    }
    var langChosen by remember { mutableStateOf(Prefs.getBoolean("lang_chosen") || Prefs.getBoolean("onboarded")) }
    var askContact by remember { mutableStateOf(com.missax.core.account.Contact.shouldAsk()) }
    XTheme {
        BackHandler {
            val leaving = Nav.current
            if (!Nav.back()) activity.finish()
            else if (leaving is Screen.Player) {
                if (Stage.expanded) Stage.expanded = false else XPlayer.stop()
            }
        }
        if (!booted) {
            BootScreen { booted = true }
            return@XTheme
        }
        // Premier lancement : type d'appareil (détecté, modifiable), puis la taille de l'écran sur TV.
        if (!kindAsked) {
            DeviceKindScreen(Device.kind(activity), Device.detected(activity)) { kind ->
                Device.set(kind); Prefs.putBoolean(Device.ASKED, true)
                fitDone = kind != Device.Kind.TV || Prefs.getBoolean(ScreenFit.DONE)
                kindAsked = true
            }
            return@XTheme
        }
        // TV : « Ajuster l'écran » une fois, au premier lancement juste après l'écran de démarrage : tout le reste s'affiche ensuite dans le cadre réglé.
        if (!fitDone) {
            ScreenFitScreen { Prefs.putBoolean(ScreenFit.DONE, true); ScreenFit.open = false; fitDone = true }
            return@XTheme
        }
        if (!langChosen) {
            LanguageScreen { langChosen = true }
            return@XTheme
        }
        if (askContact) {
            ContactScreen(onDone = { askContact = false }, onLater = { com.missax.core.account.Contact.later(); askContact = false })
            return@XTheme
        }
        if (ScreenFit.open) {
            ScreenFitScreen { ScreenFit.open = false }
            return@XTheme
        }
        if (!onboarded) {
            Onboarding { Prefs.putBoolean("onboarded", true); onboarded = true }
            return@XTheme
        }
        if (Profiles.choosing) {
            ProfileChooser()
            Nav.pinRequest?.let { PinRequestDialog(it) }
            return@XTheme
        }
        // Bloqué : l'accueil n'est pas composé du tout (rien de focalisable derrière l'écran de blocage).
        val blocked = com.missax.core.account.Licence.verdict.value.blocked
        if (!blocked) Box(Modifier.fillMaxSize().background(XColors.Background)) {
            // Fond de la page (couleurs ou image du titre mis en avant), jusqu'aux bords de l'écran.
            if (Nav.current == Screen.Main || Nav.current is Screen.Detail) AmbientBackground(Device.isTv(activity))
            Box(Modifier.fillMaxSize().then(
            // Marges de sécurité TV : tout sauf le lecteur plein écran reste dans la zone visible.
            if (Nav.current is Screen.Player) Modifier else Modifier.tvSafeArea(),
        )) {
            when (val screen = Nav.current) {
                Screen.Main -> MainScreen()
                is Screen.Detail -> DetailScreen(screen.item, screen.sources)
                is Screen.Grid -> GridScreen(screen.universe, screen.rowId)
                is Screen.Player -> PlayerScreen(screen.zap)
                is Screen.Podcast -> PodcastScreen(screen.show)
                Screen.NowPlaying -> NowPlayingScreen()
                Screen.Extensions -> ExtensionsScreen()
            }
        }
        }
        if (!blocked) Nav.pinRequest?.let { PinRequestDialog(it) }
        if (!blocked && Nav.askQuit) QuitDialog(onQuit = { Nav.askQuit = false; activity.finish() }, onStay = { Nav.askQuit = false })
        // Licence, annonces, mises à jour (écran de blocage par-dessus tout).
        LicenceGate()
        val ctx = LocalContext.current
        LaunchedEffect(Nav.current, Nav.page, Nav.universe) {
            // Box 1 Go : YouTube et podcasts démarrent 20 s après l'accueil, ou dès qu'on ouvre un univers.
            if (Nav.page == Page.UNIVERSE) {
                com.missax.core.youtube.YouTubeCatalog.start(ctx)
                com.missax.core.audio.PodcastCatalog.start(ctx)
            }
            // Box : chaînes et guide lus seulement quand un écran en a besoin.
            if (Nav.page == Page.SEARCH || (Nav.page == Page.UNIVERSE && (Nav.universe == XUniverse.LIVE || Nav.universe == XUniverse.SPORTS))) {
                com.missax.core.live.LiveTv.start(ctx)
                com.missax.core.live.Epg.start(ctx)
            }
            com.missax.core.account.CrashReports.noteScreen(
                when (val c = Nav.current) {
                    Screen.Main -> if (Nav.page == Page.UNIVERSE) "univers:" + Nav.universe.id else Nav.page.name.lowercase()
                    else -> c.javaClass.simpleName
                }
            )
        }
    }
}

/** En-tête d'univers (TV, tablette) ou en-tête + navigation basse (téléphone). */
@Composable
private fun MainScreen() {
    val context = LocalContext.current
    val tv = remember { Device.isTv(context) }
    val wide = tv || Device.wide(androidx.compose.ui.platform.LocalContext.current)
    var sheet by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (wide) TopBar(Modifier.statusBarsPadding())
        else PhoneHeader(Modifier.statusBarsPadding()) { sheet = true }
        Box(Modifier.weight(1f).fillMaxWidth()) { PageContent() }
        // Bannière-lecteur de l'univers affiché : le mini-lecteur du bas s'efface.
        val ps by XPlayer.state.collectAsState()
        if (!Stage.hidesMiniPlayer(ps.audio?.kind)) MiniPlayer()
        if (!wide) BottomBar(Modifier.navigationBarsPadding())
    }
    if (sheet) UniverseSheet { sheet = false }
}

@Composable
private fun PageContent() {
    when (Nav.page) {
        Page.UNIVERSE -> when (val u = Nav.universe) {
            XUniverse.LIVE -> LiveScreen()
            XUniverse.RADIO -> RadioScreen()
            XUniverse.SPORTS -> SportsScreen()
            XUniverse.GAMES -> GamesScreen()
            else -> key(u) { androidx.compose.runtime.CompositionLocalProvider(LocalUniverse provides u) { UniverseScreen(u) } } // une position de défilement par univers
        }
        Page.SEARCH -> SearchScreen()
        Page.DOWNLOADS -> DownloadsScreen()
        Page.SETTINGS -> SettingsPage()
        Page.PROFILE -> ProfilePage()
    }
}

/** Logo « MX TV » détouré (bonnet de Noël en décembre), posé sans fond (section 21.1). */
@Composable
fun Logo(modifier: Modifier = Modifier, height: Int = 32) {
    androidx.compose.foundation.Image(
        logoPainter(com.missax.core.brand.Brand.logo()), stringResource(R.string.app_name),
        modifier.height(height.dp), alignment = Alignment.CenterStart, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
    )
}

/**
 * Logos décodés une seule fois, réduits à ~300 px de haut au plus (affichés sur 28 à 64 dp) :
 * le logo du coin (960 × 606) pesait 2,3 Mo décodé, 2,5 Mo pour celui de Noël (box 1 Go).
 */
private object LogoCache {
    val bitmaps = java.util.concurrent.ConcurrentHashMap<Int, androidx.compose.ui.graphics.ImageBitmap>()
}

@Composable
private fun logoPainter(@androidx.annotation.DrawableRes id: Int): androidx.compose.ui.graphics.painter.Painter {
    val res = LocalContext.current.resources
    val bitmap = remember(id) {
        LogoCache.bitmaps[id] ?: runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeResource(res, id, bounds)
            var sample = 1
            while (bounds.outHeight / (sample * 2) >= 300) sample *= 2
            android.graphics.BitmapFactory.decodeResource(res, id, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                ?.asImageBitmap()?.also { LogoCache.bitmaps[id] = it }
        }.getOrNull()
    }
    return if (bitmap != null) remember(bitmap) { androidx.compose.ui.graphics.painter.BitmapPainter(bitmap) }
    else androidx.compose.ui.res.painterResource(id)
}

/** Logo complet « MISSA X TV » : À propos, écran de blocage, Mon abonnement. */
@Composable
fun FullLogo(modifier: Modifier = Modifier, height: Int = 64) {
    androidx.compose.foundation.Image(
        logoPainter(com.missax.core.brand.Brand.fullLogo), stringResource(R.string.app_name),
        modifier.height(height.dp), alignment = Alignment.CenterStart, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
    )
}

/**
 * Icône d'univers (section 21.3) : grise au repos, couleur d'accent quand l'univers est actif.
 * Exception : Docs & Live garde son badge rouge « LIVE » (pas de teinte, 70 % au repos).
 */
@Composable
fun UniverseIcon(u: XUniverse, active: Boolean, size: Int, modifier: Modifier = Modifier) {
    val painter = androidx.compose.ui.res.painterResource(u.icon)
    if (u == XUniverse.DOCS) {
        androidx.compose.foundation.Image(painter, null, modifier.size(size.dp).alpha(if (active) 1f else 0.7f))
    } else {
        androidx.compose.foundation.Image(
            painter, null, modifier.size(size.dp),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (active) XColors.Accent else Color(0xFF94A3B8)),
        )
    }
}

/** Utilitaires de l'en-tête, à droite des univers (icônes seules). */
private fun utilities() = if (Profiles.kidsMode) listOf(Page.PROFILE, Page.SETTINGS)
else listOf(Page.SEARCH, Page.DOWNLOADS, Page.SETTINGS, Page.PROFILE)

/**
 * En-tête TV / tablette (consigne « pastilles », section 1) : logo, univers en onglets texte
 * (l'actif souligné), filet vertical, puis les utilitaires en icônes seules.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TopBar(modifier: Modifier) {
    // En entrant dans la barre, le focus revient sur l'univers (ou la page) affiché.
    val selected = remember { androidx.compose.ui.focus.FocusRequester() }
    Row(modifier.fillMaxWidth().height(58.dp).padding(start = 24.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(Modifier.padding(end = 12.dp), height = 34) // 34 dp sur TV, jamais focalisable
        Row(Modifier.weight(1f).focusRestorer(selected), verticalAlignment = Alignment.CenterVertically) {
            val list = if (Profiles.kidsMode) listOf(XUniverse.KIDS) else XUniverse.entries.toList()
            val wheel = androidx.compose.foundation.lazy.rememberLazyListState()
            CenterOnCurrent(wheel, list)
            LazyRow(
                state = wheel,
                modifier = Modifier.weight(1f).fadedEdges(wheel),
                contentPadding = PaddingValues(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(list, key = { it.id }) { u ->
                    val on = Nav.page == Page.UNIVERSE && Nav.universe == u
                    UniverseTab(u, on, tv = true, modifier = if (on) Modifier.focusRequester(selected) else Modifier) { Nav.go(u) }
                }
            }
            Box(Modifier.padding(horizontal = 12.dp).width(1.dp).height(24.dp).background(XColors.Divider))
            MailAction()
            utilities().forEach { p ->
                val on = Nav.page == p
                IconAction(pageIconRes(p), stringResource(pageTitle(p)), on, if (on) Modifier.focusRequester(selected) else Modifier) { Nav.go(p) }
            }
        }
    }
}

/**
 * En-tête téléphone (section 8) : logo, recherche, messages et paramètres ; dessous, les univers en onglets
 * texte qui défilent, les univers secondaires derrière « Plus… ».
 */
@Composable
private fun PhoneHeader(modifier: Modifier, onMore: () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(Modifier.weight(1f), height = 28) // section 23.1 : 28 dp sur téléphone
            if (!Profiles.kidsMode) IconAction(R.drawable.ic_search, stringResource(R.string.nav_search), Nav.page == Page.SEARCH) { Nav.go(Page.SEARCH) }
            MailAction()
            // En haut : accès direct aux Paramètres (demande du propriétaire) ; le Profil reste
            // dans la barre du bas. Profil Enfant : pas de Paramètres en accès direct.
            if (Profiles.kidsMode) IconAction(R.drawable.ic_person, stringResource(R.string.nav_profile), Nav.page == Page.PROFILE) { Nav.go(Page.PROFILE) }
            else IconAction(R.drawable.ic_settings, stringResource(R.string.nav_settings), Nav.page == Page.SETTINGS) { Nav.go(Page.SETTINGS) }
        }
        if (Profiles.kidsMode) return@Column
        // Roue des univers (demande du propriétaire) : tous les univers avec leur icône, qui
        // défilent de gauche à droite ; l'univers affiché est ramené au centre.
        val current = Nav.universe.takeIf { Nav.page == Page.UNIVERSE }
        val list = XUniverse.entries.toList()
        val wheel = androidx.compose.foundation.lazy.rememberLazyListState()
        CenterOnCurrent(wheel, list)
        LazyRow(state = wheel, modifier = Modifier.fadedEdges(wheel), contentPadding = PaddingValues(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            items(list, key = { it.id }) { u -> UniverseTab(u, u == current, tv = false) { Nav.go(u) } }
        }
    }
}

/**
 * Bords estompés d'une roue, seulement du côté où il reste des onglets : on voit qu'il y en a
 * d'autres. Vraie transparence : le fond est coloré ou montre une image.
 */
private fun Modifier.fadedEdges(state: androidx.compose.foundation.lazy.LazyListState): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val w = 44.dp.toPx()
        val mode = androidx.compose.ui.graphics.BlendMode.DstOut
        if (state.canScrollForward) drawRect(
            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = size.width - w, endX = size.width),
            topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f), size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = mode)
        if (state.canScrollBackward) drawRect(
            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = 0f, endX = w),
            size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = mode)
    }

/** Ramène l'univers affiché vers le milieu de la roue quand il change. */
@Composable
private fun CenterOnCurrent(state: androidx.compose.foundation.lazy.LazyListState, list: List<XUniverse>) {
    val index = list.indexOf(Nav.universe).takeIf { Nav.page == Page.UNIVERSE } ?: -1
    LaunchedEffect(index) {
        if (index < 0) return@LaunchedEffect
        val visible = state.layoutInfo.visibleItemsInfo.size.coerceAtLeast(3)
        val target = (index - visible / 2).coerceAtLeast(0)
        if (Prefs.lightDevice) state.scrollToItem(target) else state.animateScrollToItem(target)
    }
}

/**
 * Onglet de la roue des univers : icône du propriétaire au-dessus d'un libellé court. Au repos
 * gris, actif en couleur d'accent avec un trait dessous ; ni fond ni cadre (consigne « pastilles »).
 */
@Composable
private fun UniverseTab(u: XUniverse, selected: Boolean, tv: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = XColors.Accent
    Column(
        modifier.widthIn(min = if (tv) 66.dp else 68.dp) // jamais de nom coupé
            .focusCard(RoundedCornerShape(10.dp), onClick = onClick)
            .drawBehind {
                if (selected) {
                    val w = size.width * 0.42f
                    drawRect(accent, topLeft = androidx.compose.ui.geometry.Offset((size.width - w) / 2, size.height - 3.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(w, 3.dp.toPx()))
                }
            }
            .padding(top = if (tv) 4.dp else 6.dp, bottom = if (tv) 6.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UniverseIcon(u, selected, size = 24)
        Text(
            stringResource(u.shortTitle), fontSize = if (tv) 12.sp else 11.sp, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (selected) XColors.Text else XColors.TextDim,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.padding(top = if (tv) 2.dp else 4.dp, start = 4.dp, end = 4.dp),
        )
    }
}

private fun pageTitle(p: Page) = when (p) {
    Page.SEARCH -> R.string.nav_search
    Page.DOWNLOADS -> R.string.nav_downloads
    Page.SETTINGS -> R.string.nav_settings
    Page.PROFILE -> R.string.nav_profile
    Page.UNIVERSE -> R.string.nav_universes
}

private fun pageIconRes(p: Page) = when (p) {
    Page.SEARCH -> R.drawable.ic_search
    Page.DOWNLOADS -> R.drawable.ic_download
    Page.SETTINGS -> R.drawable.ic_settings
    Page.PROFILE -> R.drawable.ic_person
    Page.UNIVERSE -> R.drawable.ic_more
}

/** Navigation basse du téléphone (section 8) : Accueil, Recherche, Téléchargements, Profil. */
@Composable
private fun BottomBar(modifier: Modifier) {
    Row(
        // Barre flottante arrondie : la page choisie en pastille avec son nom, les autres en icônes.
        modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 8.dp).height(58.dp)
            .background(XColors.Surface, CircleShape).border(1.dp, XColors.Divider, CircleShape).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (Profiles.kidsMode) {
            BottomItem(XUniverse.KIDS.icon, stringResource(XUniverse.KIDS.shortTitle), Nav.page == Page.UNIVERSE) { Nav.go(XUniverse.KIDS) }
            BottomItem(R.drawable.ic_person, stringResource(R.string.nav_profile), Nav.page != Page.UNIVERSE) { Nav.go(Page.PROFILE) }
            return@Row
        }
        BottomItem(XUniverse.HOME.icon, stringResource(R.string.universe_home_title), Nav.page == Page.UNIVERSE && Nav.universe == XUniverse.HOME) { Nav.go(XUniverse.HOME) }
        BottomItem(R.drawable.ic_search, stringResource(R.string.nav_search), Nav.page == Page.SEARCH) { Nav.go(Page.SEARCH) }
        BottomItem(R.drawable.ic_download, stringResource(R.string.nav_downloads), Nav.page == Page.DOWNLOADS) { Nav.go(Page.DOWNLOADS) }
        BottomItem(R.drawable.ic_person, stringResource(R.string.nav_profile), Nav.page == Page.PROFILE) {
            Nav.go(Page.PROFILE)
        }
    }
}

@Composable
private fun BottomItem(icon: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.height(42.dp).focusCard(RoundedCornerShape(50), onClick = onClick)
            .then(if (selected) Modifier.background(XColors.Accent) else Modifier)
            .semantics { contentDescription = label }.padding(horizontal = if (selected) 16.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        XIcon(icon, if (selected) XColors.OnAccent else XColors.TextDim, size = 22)
        if (selected) Text(label, fontSize = 13.sp, color = XColors.OnAccent, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun UniverseSheet(onClose: () -> Unit) {
    TvDialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 620.dp)
                .background(XColors.Surface, RoundedCornerShape(16.dp)).padding(16.dp),
        ) {
            Text(stringResource(R.string.nav_universes), color = XColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 12.dp))
            LazyVerticalGrid(
                GridCells.Adaptive(96.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(XUniverse.content, key = { it.id }) { u ->
                    UniverseCard(u) { onClose(); Nav.go(u) }
                }
            }
        }
    }
}

@Composable
private fun QuitDialog(onQuit: () -> Unit, onStay: () -> Unit) {
    TvDialog(onDismissRequest = onStay) {
        Column(
            Modifier.background(XColors.Surface, RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(stringResource(R.string.quit_title), color = XColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                XButton(stringResource(R.string.cancel), primary = false, onClick = onStay)
                XButton(stringResource(R.string.quit_yes), onClick = onQuit)
            }
        }
    }
}

/**
 * Enveloppe des messages personnels de l'administration, à côté de la recherche et du profil :
 * un point d'accent avec le nombre de messages non lus ; un appui ouvre la boîte de réception.
 */
@Composable
private fun MailAction() {
    val inbox by com.missax.core.account.Messages.inbox
    var open by remember { mutableStateOf(false) }
    val unread = inbox.count { !it.read }
    Box {
        IconAction(R.drawable.ic_mail, stringResource(R.string.msg_inbox), open) { open = true }
        if (unread > 0) Box(
            Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 2.dp).size(16.dp).background(XColors.Live, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (unread > 9) "9+" else unread.toString(), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (open) InboxDialog { open = false }
}

/**
 * Marges de sécurité sur TV : un pourcentage de la taille réelle de l'écran (détectée par
 * Android, en dp), réglé dans « Ajuster l'écran ». Rien sur téléphone et tablette.
 */
@Composable
fun Modifier.tvSafeArea(): Modifier {
    val context = LocalContext.current
    val tv = remember { Device.isTv(context) }
    if (!tv) return this
    val conf = LocalConfiguration.current
    val pct = Prefs.screenMarginPct
    return this.padding(horizontal = (conf.screenWidthDp * pct / 100f).dp, vertical = (conf.screenHeightDp * pct / 100f).dp)
}

/** Écran « Ajuster l'écran » ouvert (premier lancement sur TV, ou depuis les Paramètres). */
/** Libellé d'un type d'appareil. */
@Composable
fun deviceKindLabel(kind: Device.Kind) = stringResource(when (kind) {
    Device.Kind.PHONE -> R.string.device_phone
    Device.Kind.TABLET -> R.string.device_tablet
    Device.Kind.TV -> R.string.device_tv
})

/**
 * Type d'appareil (demande du propriétaire) : l'appareil détecté est proposé, l'utilisateur peut en
 * choisir un autre. Il décide de la mise en page (TV à la télécommande, tablette, téléphone).
 */
@Composable
fun DeviceKindScreen(current: Device.Kind, detected: Device.Kind, onDone: (Device.Kind) -> Unit) {
    var pick by remember { mutableStateOf(current) }
    val first = remember { FocusRequester() }
    androidx.activity.compose.BackHandler { onDone(pick) }
    Box(Modifier.fillMaxSize().background(XColors.Background), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 680.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.device_title), color = XColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(stringResource(R.string.device_detected, deviceKindLabel(detected)), color = XColors.Accent, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            Text(stringResource(R.string.device_text), color = XColors.TextDim, fontSize = 15.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            androidx.compose.foundation.layout.FlowRow(
                Modifier.padding(top = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Device.Kind.entries.forEach { k ->
                    val label = deviceKindLabel(k) + if (k == pick) "  ✓" else ""
                    XButton(label, primary = k == pick, modifier = if (k == current) Modifier.focusRequester(first) else Modifier) { pick = k }
                }
            }
            XButton(stringResource(R.string.fit_ok), modifier = Modifier.padding(top = 22.dp)) { onDone(pick) }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

object ScreenFit {
    var open by mutableStateOf(false)
    const val DONE = "screen_fit_done"
}

/**
 * Ajuster l'écran (demande du propriétaire) : un cadre jaune avec une flèche dans chaque coin.
 * L'utilisateur agrandit ou réduit la marge jusqu'à voir les 4 coins en entier, puis valide.
 * La taille de l'écran est détectée par Android ; la part coupée par la télé ne l'est pas, d'où
 * ce réglage visuel.
 */
@Composable
fun ScreenFitScreen(onDone: () -> Unit) {
    val conf = LocalConfiguration.current
    var pct by remember { mutableStateOf(Prefs.screenMarginPct) }
    val h = (conf.screenWidthDp * pct / 100f).dp
    val v = (conf.screenHeightDp * pct / 100f).dp
    val accent = XColors.Accent
    androidx.activity.compose.BackHandler { Prefs.screenMarginPct = pct; onDone() }
    Box(Modifier.fillMaxSize().background(XColors.Background)) {
        Box(Modifier.fillMaxSize().padding(horizontal = h, vertical = v).border(4.dp, accent)) {
            listOf(Alignment.TopStart to "↖", Alignment.TopEnd to "↗", Alignment.BottomStart to "↙", Alignment.BottomEnd to "↘").forEach { (a, t) ->
                Text(t, color = accent, fontSize = 40.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(a).padding(10.dp))
            }
            Column(
                Modifier.align(Alignment.Center).widthIn(max = 620.dp).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.fit_title), color = XColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.fit_text), color = XColors.TextDim, fontSize = 16.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
                Text(stringResource(R.string.fit_screen, conf.screenWidthDp, conf.screenHeightDp, pct), color = XColors.TextDim, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp))
                val first = remember { FocusRequester() }
                Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    XButton(stringResource(R.string.fit_smaller), primary = false) { if (pct > 0) pct-- }
                    XButton(stringResource(R.string.fit_bigger), primary = false) { if (pct < 10) pct++ }
                    XButton(stringResource(R.string.fit_ok), modifier = Modifier.focusRequester(first)) {
                        Prefs.screenMarginPct = pct; onDone()
                    }
                }
                LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            }
        }
    }
}
