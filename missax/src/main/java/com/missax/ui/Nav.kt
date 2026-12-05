package com.missax.ui

import com.missax.core.Profiles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.missax.core.catalog.XItem
import com.missax.core.live.Channel
import com.missax.core.universe.Tile
import com.missax.core.universe.XUniverse

/** Écrans de l'application (une seule activité, pile d'écrans en mémoire). */
sealed interface Screen {
    /** Écran principal : l'univers [Nav.universe] ou une page de la barre ([Nav.page]). */
    data object Main : Screen
    data class Detail(val item: XItem, val sources: List<XItem> = listOf(item)) : Screen
    /** Grille « Voir tout » d'une rangée. */
    data class Grid(val universe: XUniverse, val rowId: String) : Screen
    /** [zap] : liste des chaînes pour le zapping (null pour un film ou un épisode). */
    data class Player(val zap: List<Channel>? = null) : Screen
    /** Épisodes d'un podcast. */
    data class Podcast(val show: XItem) : Screen
    /** Écoute en cours (pochette, file d'attente, minuterie). */
    data object NowPlaying : Screen

    /** Gestionnaire d'extensions (section 19), après le code administrateur. */
    data object Extensions : Screen
}

/** Pages de la barre en plus des univers. */
enum class Page { UNIVERSE, SEARCH, DOWNLOADS, SETTINGS, PROFILE }

object Nav {
    val stack = mutableStateListOf<Screen>(Screen.Main)
    var universe by mutableStateOf(if (Profiles.kidsMode) XUniverse.KIDS else XUniverse.HOME)
    var page by mutableStateOf(Page.UNIVERSE)
    /** Texte à chercher en ouvrant la page Rechercher (« Rechercher dans d'autres extensions »). */
    var searchQuery by mutableStateOf<String?>(null)
    /** Demande de confirmation « Quitter MISSA X TV ? ». */
    var askQuit by mutableStateOf(false)

    val current: Screen get() = stack.last()

    fun open(screen: Screen) {
        // Un seul lecteur dans la pile.
        if (screen is Screen.Player) stack.removeAll { it is Screen.Player }
        stack.add(screen)
    }

    fun openTile(tile: Tile) = open(Screen.Detail(tile.item, tile.sources))

    /** Code demandé avant une action (contrôle parental, profil protégé). */
    data class PinRequest(val title: Int, val pin: String, val onOk: () -> Unit)
    var pinRequest by mutableStateOf<PinRequest?>(null)

    /** Profil Enfant : [onOk] seulement après le PIN parental. */
    fun parental(onOk: () -> Unit) {
        val pin = Profiles.parentalPin
        if (pin == null) onOk() else pinRequest = PinRequest(com.missax.R.string.pin_parental, pin, onOk)
    }

    /** Sortir du profil Enfant : PIN parental puis « Qui regarde ? ». */
    fun leaveKids() = parental { Profiles.choosing = true }

    fun go(u: XUniverse) {
        if (Profiles.kidsMode && u != XUniverse.KIDS) return leaveKids()
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        universe = u
        page = Page.UNIVERSE
    }

    fun go(p: Page) {
        if (Profiles.kidsMode) when (p) {
            Page.SETTINGS -> return parental { goPage(p) }
            Page.SEARCH, Page.DOWNLOADS -> return leaveKids()
            else -> Unit
        }
        goPage(p)
    }

    private fun goPage(p: Page) {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        page = p
    }

    /** Après un changement de profil : Accueil, ou l'univers Enfants. */
    fun reset() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        universe = if (Profiles.kidsMode) XUniverse.KIDS else XUniverse.HOME
        page = Page.UNIVERSE
        askQuit = false
    }

    fun search(text: String) {
        searchQuery = text
        go(Page.SEARCH)
    }

    /**
     * Retour : remonte d'un écran ; depuis un univers ou une page, revient à l'Accueil ;
     * depuis l'Accueil, demande s'il faut quitter. Faux = quitter l'application.
     */
    fun back(): Boolean {
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            return true
        }
        val root = if (Profiles.kidsMode) XUniverse.KIDS else XUniverse.HOME
        if (page != Page.UNIVERSE || universe != root) {
            goPage(Page.UNIVERSE)
            universe = root
            return true
        }
        if (!askQuit) {
            askQuit = true
            return true
        }
        return false
    }
}
