package com.lagradost.cloudstream3.syncproviders

import com.lagradost.cloudstream3.syncproviders.providers.AniListApi
import com.lagradost.cloudstream3.syncproviders.providers.SimklApi

/** Contrat extensions : AccountManager.simklApi (CineStream), aniListApi (StreamPlay). */
abstract class AccountManager {
    companion object {
        const val NONE_ID: Int = -1
        val simklApi = SimklApi()
        val aniListApi = AniListApi()

        const val APP_STRING = "cloudstreamapp"
        const val APP_STRING_REPO = "cloudstreamrepo"
        const val APP_STRING_PLAYER = "cloudstreamplayer"
        const val APP_STRING_SEARCH = "cloudstreamsearch"
        const val APP_STRING_RESUME_WATCHING = "cloudstreamcontinuewatching"
        const val APP_STRING_SHARE = "csshare"
    }
}
