package com.lagradost.cloudstream3.syncproviders.providers

import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.syncproviders.SyncIdName

/** Contrat extensions : compte Simkl (non connecté dans MISSA X TV pour l'instant). */
class SimklApi : SyncAPI() {
    override val name = "Simkl"
    override val idPrefix = "simkl"
    override val mainUrl = "https://simkl.com"
    override val syncIdName = SyncIdName.Simkl
    override val requiresLogin = true
}
