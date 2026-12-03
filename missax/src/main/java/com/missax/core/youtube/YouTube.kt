package com.missax.core.youtube

import android.util.Log
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.app
import com.missax.core.catalog.XItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * YouTube par NewPipeExtractor : recherche de vidéos (Docs & Live, Enfants, Musiques) et
 * adresses de lecture. Les vidéos sont des [XItem] dont l'adresse est « yt:<id> ».
 */
object YouTube {
    private const val TAG = "MissaXYouTube"
    const val API_NAME = "YouTube"

    /** YouTube limite le nombre de requêtes : 4 recherches à la fois au plus. */
    private val gate = Semaphore(4)

    @Volatile
    private var ready = false

    private fun ensureReady() {
        if (ready) return
        synchronized(this) {
            if (ready) return
            NewPipe.init(OkDownloader, Localization("fr", "FR"), ContentCountry("CM"))
            ready = true
        }
    }

    data class Video(
        val id: String,
        val title: String,
        val channel: String,
        val thumbnail: String?,
        val durationSeconds: Long,
        val live: Boolean,
    ) {
        fun toItem(type: TvType = TvType.Movie) = XItem(
            name = title,
            url = XItem.YT_PREFIX + id,
            apiName = API_NAME,
            poster = thumbnail ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            type = if (live) TvType.Live else type,
            minutes = (durationSeconds / 60).toInt().takeIf { it > 0 },
            subtitle = channel.ifBlank { null },
            live = live,
        )
    }

    /**
     * Vidéos de la recherche [query]. [live] : true = directs seulement, false = pas de directs.
     * Les vidéos courtes (« Shorts ») et hors de [minSeconds]..[maxSeconds] sont écartées.
     */
    suspend fun search(
        query: String,
        live: Boolean = false,
        minSeconds: Long = 0,
        maxSeconds: Long = Long.MAX_VALUE,
        max: Int = 16,
        accept: (Video) -> Boolean = { true },
    ): List<Video> = gate.withPermit {
        withTimeoutOrNull(12_000) {
            withContext(Dispatchers.IO) {
                runCatching {
                    ensureReady()
                    val extractor = ServiceList.YouTube.getSearchExtractor(
                        query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "",
                    )
                    extractor.fetchPage()
                    extractor.initialPage.items.asSequence()
                        .mapNotNull { it as? StreamInfoItem }
                        .filter { runCatching { !it.isShortFormContent }.getOrDefault(true) }
                        .mapNotNull { item ->
                            val isLive = item.streamType == StreamType.LIVE_STREAM ||
                                item.streamType == StreamType.AUDIO_LIVE_STREAM
                            if (isLive != live) return@mapNotNull null
                            if (!isLive && item.duration !in minSeconds..maxSeconds) return@mapNotNull null
                            val id = videoId(item.url) ?: return@mapNotNull null
                            Video(
                                id = id,
                                title = item.name?.trim().orEmpty(),
                                channel = runCatching { item.uploaderName }.getOrNull().orEmpty(),
                                thumbnail = runCatching { item.thumbnails.maxByOrNull { it.width }?.url }.getOrNull(),
                                durationSeconds = item.duration.coerceAtLeast(0),
                                live = isLive,
                            )
                        }
                        .filter { it.title.isNotEmpty() && accept(it) }
                        .distinctBy { it.id }
                        .take(max)
                        .toList()
                }.onFailure { Log.w(TAG, "Recherche « $query » : $it") }.getOrDefault(emptyList())
            }
        } ?: emptyList()
    }

    /** Adresses de lecture d'une vidéo. */
    data class Streams(
        val title: String,
        /** Direct ou vidéo HLS. */
        val hls: String? = null,
        /** Image seule (meilleure qualité) + son seul, lus ensemble. */
        val video: String? = null,
        val audio: String? = null,
        /** Repli : image et son dans un seul fichier (souvent 360p). */
        val muxed: String? = null,
        val height: Int = 0,
    )

    suspend fun streams(id: String, maxHeight: Int = 1080): Streams? = withContext(Dispatchers.IO) {
        runCatching {
            ensureReady()
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
            val progressive: (VideoStream) -> Boolean = { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
            // H.264 (avc) d'abord : décodé en matériel par presque toutes les box.
            val video = info.videoOnlyStreams.filter(progressive)
                .filter { it.height in 1..maxHeight }
                .sortedWith(compareByDescending<VideoStream> { it.height }
                    .thenByDescending { it.codec?.startsWith("avc") == true })
                .firstOrNull()
            val audio = info.audioStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
                .sortedWith(compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                    it.format?.suffix == "m4a"
                }.thenByDescending { it.averageBitrate })
                .firstOrNull()
            val muxed = info.videoStreams.filter(progressive).maxByOrNull { it.height }
            Streams(
                title = info.name.orEmpty(),
                hls = info.hlsUrl?.takeIf { it.isNotBlank() },
                video = video?.content,
                audio = audio?.content,
                muxed = muxed?.content,
                height = video?.height ?: muxed?.height ?: 0,
            )
        }.onFailure { Log.w(TAG, "Lecture $id : $it") }.getOrNull()
    }

    /** Seulement le son (Musiques, Podcasts vidéo). */
    suspend fun audio(id: String): String? = streams(id, 0)?.let { it.audio ?: it.muxed ?: it.hls }

    fun videoId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        if (url.startsWith(XItem.YT_PREFIX)) return url.removePrefix(XItem.YT_PREFIX)
        return Regex("""(?:v=|youtu\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})""").find(url)?.groupValues?.get(1)
    }

    /** Client HTTP de NewPipe : celui de l'appli (DNS Cloudflare), User-Agent de navigateur. */
    private object OkDownloader : Downloader() {
        override fun execute(request: Request): Response {
            val body = request.dataToSend()?.let { it.toRequestBody(null, 0, it.size) }
            val builder = okhttp3.Request.Builder()
                .method(request.httpMethod(), body)
                .url(request.url())
                .header("User-Agent", USER_AGENT)
            request.headers().forEach { (name, values) ->
                builder.removeHeader(name)
                values.forEach { builder.addHeader(name, it) }
            }
            val response = app.baseClient.newCall(builder.build()).execute()
            if (response.code == 429) {
                response.close()
                throw ReCaptchaException("reCaptcha demandé", request.url())
            }
            return response.use {
                Response(it.code, it.message, it.headers.toMultimap(), it.body.string(), it.request.url.toString())
            }
        }
    }
}
