package com.lagradost.cloudstream3.ui.library

/** Contrat extensions (via SyncAPI). stringRes vaut 0 : pas encore d'écran de bibliothèque. */
enum class ListSorting(val stringRes: Int) {
    Query(0),
    RatingHigh(0),
    RatingLow(0),
    UpdatedNew(0),
    UpdatedOld(0),
    AlphabeticalA(0),
    AlphabeticalZ(0),
    ReleaseDateNew(0),
    ReleaseDateOld(0),
}
