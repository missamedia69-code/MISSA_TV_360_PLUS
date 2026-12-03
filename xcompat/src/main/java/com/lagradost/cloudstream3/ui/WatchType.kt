package com.lagradost.cloudstream3.ui

/**
 * Contrat extensions (CineStream, via SyncAPI) : mêmes valeurs que MISSA TV 360 PLUS.
 * stringRes / iconRes valent 0 : MISSA X TV n'affiche pas encore les listes de synchronisation.
 */
enum class SyncWatchType(val internalId: Int, val stringRes: Int, val iconRes: Int) {
    NONE(-1, 0, 0),
    WATCHING(0, 0, 0),
    COMPLETED(1, 0, 0),
    ONHOLD(2, 0, 0),
    DROPPED(3, 0, 0),
    PLANTOWATCH(4, 0, 0),
    REWATCHING(5, 0, 0);

    companion object {
        fun fromInternalId(id: Int?) = entries.find { value -> value.internalId == id } ?: NONE
    }
}
