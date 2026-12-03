package com.missax.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.missax.core.catalog.XItem
import com.missax.core.live.Channel

/** Écrans de l'application (une seule activité, pile d'écrans en mémoire). */
sealed interface Screen {
    data object Home : Screen
    data class Detail(val item: XItem) : Screen
    /** [zap] : liste des chaînes pour le zapping (null pour un film ou un épisode). */
    data class Player(val zap: List<Channel>? = null) : Screen
}

enum class Tab { HOME, MOVIES, SERIES, LIVE, SEARCH }

object Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    var tab by mutableStateOf(Tab.HOME)

    val current: Screen get() = stack.last()

    fun open(screen: Screen) {
        // Un seul lecteur dans la pile.
        if (screen is Screen.Player) stack.removeAll { it is Screen.Player }
        stack.add(screen)
    }

    /** Faux s'il n'y a plus d'écran à fermer (l'activité se ferme). */
    fun back(): Boolean {
        if (stack.size <= 1) {
            if (tab != Tab.HOME) { tab = Tab.HOME; return true }
            return false
        }
        stack.removeAt(stack.lastIndex)
        return true
    }
}
