package com.lagradost.cloudstream3.ui.player

import android.net.Uri
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.util.concurrent.ConcurrentHashMap

/**
 * Une vidéo d'une file d'attente MISSA (univers Enfants, Docs & Live…).
 *
 * [pageUrl] est l'adresse de la page (YouTube, par exemple) ; l'adresse lisible du flux n'est
 * cherchée qu'au moment de jouer la vidéo, ou juste avant la fin de la précédente.
 */
data class MissaQueuedVideo(
    val pageUrl: String,
    val title: String,
)

/**
 * File d'attente pour le lecteur vidéo : quand une vidéo se termine, le lecteur passe tout seul
 * à la suivante (réglage « Lecture automatique de l'épisode suivant », actif par défaut), comme
 * pour les épisodes d'une série. Les boutons « suivant » du lecteur fonctionnent aussi.
 *
 * [resolve] transforme l'adresse d'une page en adresse de flux lisible ; il est appelé sur un
 * fil d'arrière-plan. Le résultat est gardé en mémoire : le lecteur demande la vidéo suivante
 * vers 90 % de la vidéo en cours, elle démarre donc sans attente.
 */
class MissaVideoQueueGenerator(
    private val queue: List<MissaQueuedVideo>,
    firstResolvedUrl: String?,
    private val resolve: suspend (MissaQueuedVideo) -> String?,
) : VideoGenerator<ExtractorUri>(
    queue.map { video ->
        ExtractorUri(
            uri = Uri.parse(video.pageUrl),
            name = video.title,
            headerName = video.title,
            id = video.pageUrl.hashCode(),
            tvType = TvType.Others,
        )
    }
) {
    override val hasCache = true
    override val canSkipLoading = false

    private val resolved = ConcurrentHashMap<Int, String>().apply {
        if (!firstResolvedUrl.isNullOrBlank()) put(0, firstResolvedUrl)
    }

    override fun getId(index: Int): Int? = queue.getOrNull(index)?.pageUrl?.hashCode()

    override suspend fun generateLinks(
        clearCache: Boolean,
        sourceTypes: Set<ExtractorLinkType>,
        callback: (Pair<com.lagradost.cloudstream3.utils.ExtractorLink?, ExtractorUri?>) -> Unit,
        subtitleCallback: (SubtitleData) -> Unit,
        offset: Int,
        isCasting: Boolean
    ): Boolean {
        val video = queue.getOrNull(offset) ?: return false
        if (clearCache) resolved.remove(offset)
        val url = resolved[offset]
            ?: runCatching { resolve(video) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?.also { resolved[offset] = it }
            ?: return false
        callback(
            newExtractorLink(
                source = "",
                name = video.title,
                url = url,
                type = INFER_TYPE,
            ) {
                this.quality = Qualities.Unknown.value
            } to null
        )
        return true
    }
}
