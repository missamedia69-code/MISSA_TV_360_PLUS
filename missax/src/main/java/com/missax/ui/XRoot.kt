package com.missax.ui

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
    var langChosen by remember { mutableStateOf(Prefs.getBoolean("lang_chosen") || Prefs.getBoolean("onboarded")) }
    var askContact by remember { mutableStateOf(com.missax.core.account.Contact.shouldAsk()) }
    XTheme {
        BackHandler {
            val leaving = Nav.current
            if (!Nav.back()) activity.finish()
            else if (leaving is Screen.Player) XPlayer.stop()
        }
        if (!booted) {
            BootScreen { booted = true }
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
        if (!blocked) Nav.pinRequest?.let { PinRequestDialog(it) }
        if (!blocked && Nav.askQuit) QuitDialog(onQuit = { activity.finish() }, onStay = { Nav.askQuit = false })
        // Licence, annonces, mises à jour (écran de blocage par-dessus tout).
        LicenceGate()
        val ctx = LocalContext.current
        LaunchedEffect(Nav.current, Nav.page, Nav.universe) {
            // Box 1 Go : YouTube et podcasts démarrent 20 s après l'accueil, ou dès qu'on ouvre un univers.
            if (Nav.page == Page.UNIVERSE) {
                com.missax.core.youtube.YouTubeCatalog.start(ctx)
                com.missax.core.audio.PodcastCatalog.start(ctx)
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
    val tv = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val wide = tv || LocalConfiguration.current.screenWidthDp >= 600
    var sheet by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (wide) TopBar(Modifier.statusBarsPadding())
        else PhoneHeader(Modifier.statusBarsPadding()) { sheet = true }
        Box(Modifier.weight(1f).fillMaxWidth()) { PageContent() }
        MiniPlayer()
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
            else -> key(u) { UniverseScreen(u) } // une position de défilement par univers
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
    // Barre d'outils et navigation des univers séparées pour une hiérarchie plus lisible.
    val selected = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(
        modifier.fillMaxWidth()
            .background(XColors.Background)
            .padding(start = 32.dp, end = 28.dp, top = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(Modifier.weight(1f), height = 34)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                utilities().forEach { page ->
                    val active = Nav.page == page
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconAction(pageIconRes(page), stringResource(pageTitle(page)), active) { Nav.go(page) }
                        Text(
                            stringResource(pageTitle(page)),
                            color = if (active) XColors.Accent else XColors.TextDim,
                            fontSize = 10.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(XColors.Divider))
        Row(Modifier.fillMaxWidth().focusRestorer(selected), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(if (Profiles.kidsMode) listOf(XUniverse.KIDS) else XUniverse.entries.toList(), key = { it.id }) { universe ->
                    val active = Nav.page == Page.UNIVERSE && Nav.universe == universe
                    TextTab(
                        stringResource(universe.shortTitle), active,
                        if (active) Modifier.focusRequester(selected) else Modifier,
                        fontSize = 16,
                    ) { Nav.go(universe) }
                }
            }
        }
    }
}

/** Univers montrés directement sur téléphone ; les autres sont dans « Plus… ». */
private val PHONE_TABS = listOf(XUniverse.HOME, XUniverse.FILMS, XUniverse.SERIES, XUniverse.LIVE, XUniverse.SPORTS)

/**
 * En-tête téléphone (section 8) : logo, recherche et profil ; dessous, les univers en onglets
 * texte qui défilent, les univers secondaires derrière « Plus… ».
 */
@Composable
private fun PhoneHeader(modifier: Modifier, onMore: () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(Modifier.weight(1f), height = 28) // section 23.1 : 28 dp sur téléphone
            if (!Profiles.kidsMode) IconAction(R.drawable.ic_search, stringResource(R.string.nav_search), Nav.page == Page.SEARCH) { Nav.go(Page.SEARCH) }
            IconAction(R.drawable.ic_person, stringResource(R.string.nav_profile), Nav.page == Page.PROFILE) { Nav.go(Page.PROFILE) }
        }
        if (Profiles.kidsMode) return@Column
        val current = Nav.universe.takeIf { Nav.page == Page.UNIVERSE }
        val tabs = PHONE_TABS + listOfNotNull(current?.takeIf { it !in PHONE_TABS })
        // Garder l'univers actif entièrement visible sans laisser un onglet coupé au bord.
        // Pour un univers secondaire, on conserve aussi l'onglet qui le précède comme repère.
        val tabsState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(current, tabs) {
            val activeIndex = current?.let { tabs.indexOf(it) }?.takeIf { it >= 0 } ?: 0
            tabsState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
        }
        LazyRow(
            state = tabsState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(tabs, key = { it.id }) { u ->
                TextTab(stringResource(u.shortTitle), u == current, fontSize = 14) { Nav.go(u) }
            }
            item { TextTab(stringResource(R.string.chip_more), false, fontSize = 14, onClick = onMore) }
        }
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
        modifier.fillMaxWidth()
            .background(XColors.Surface)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (Profiles.kidsMode) {
            BottomItem(XUniverse.KIDS.icon, stringResource(XUniverse.KIDS.shortTitle), Nav.page == Page.UNIVERSE) { Nav.go(XUniverse.KIDS) }
            BottomItem(R.drawable.ic_person, stringResource(R.string.nav_profile), Nav.page != Page.UNIVERSE) { Nav.go(Page.PROFILE) }
            return@Row
        }
        BottomItem(XUniverse.HOME.icon, stringResource(R.string.universe_home_title), Nav.page == Page.UNIVERSE && Nav.universe == XUniverse.HOME) { Nav.go(XUniverse.HOME) }
        BottomItem(R.drawable.ic_search, stringResource(R.string.nav_search), Nav.page == Page.SEARCH) { Nav.go(Page.SEARCH) }
        BottomItem(R.drawable.ic_download, stringResource(R.string.nav_downloads), Nav.page == Page.DOWNLOADS) { Nav.go(Page.DOWNLOADS) }
        BottomItem(R.drawable.ic_person, stringResource(R.string.nav_profile), Nav.page == Page.PROFILE || Nav.page == Page.SETTINGS) { Nav.go(Page.PROFILE) }
    }
}

@Composable
private fun BottomItem(icon: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(76.dp).focusCard(RoundedCornerShape(12.dp), onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.width(22.dp).height(3.dp)
                .background(if (selected) XColors.Accent else Color.Transparent, RoundedCornerShape(3.dp)),
        )
        XIcon(icon, if (selected) XColors.Accent else XColors.TextDim, size = 22)
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) XColors.Text else XColors.TextDim,
            maxLines = 1,
        )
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
                GridCells.Fixed(2),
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
