package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.utils.Event

/**
 * Contrat extensions : MainActivity.reloadHomeEvent (7 extensions sur 38).
 * Ce n'est plus une activité : seuls les événements du « companion » sont appelés.
 * L'activité réelle de MISSA X TV est com.missax.XActivity.
 */
class MainActivity private constructor() {
    companion object {
        val afterPluginsLoadedEvent = Event<Boolean>()
        val mainPluginsLoadedEvent = Event<Boolean>()
        val afterRepositoryLoadedEvent = Event<Boolean>()
        val bookmarksUpdatedEvent = Event<Boolean>()

        // Used for the extensions' settings: reload the home page after a change.
        val reloadHomeEvent = Event<Boolean>()
    }
}
