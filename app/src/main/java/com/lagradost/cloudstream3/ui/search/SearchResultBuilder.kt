package com.lagradost.cloudstream3.ui.search

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.cardview.widget.CardView
import androidx.core.view.doOnNextLayout
import coil3.size.Precision
import androidx.core.view.isVisible
import androidx.palette.graphics.Palette
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.LiveSearchResponse
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchQuality
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.isMovieType
import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.universe.DirectMusicPlayerManager
import com.lagradost.cloudstream3.ui.universe.DirectMusicSearchResponse
import com.lagradost.cloudstream3.ui.universe.DirectRadioSearchResponse
import com.lagradost.cloudstream3.ui.universe.RadioOrigin
import com.lagradost.cloudstream3.utils.AppContextUtils.getNameFull
import com.lagradost.cloudstream3.utils.AppContextUtils.getShortSeasonText
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.DataStoreHelper.fixVisual
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import com.lagradost.cloudstream3.utils.SubtitleHelper
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import com.lagradost.cloudstream3.utils.UIHelper.toPx
import com.lagradost.cloudstream3.utils.getImageFromDrawable

object SearchResultBuilder {
    private val showCache: MutableMap<String, Boolean> = mutableMapOf()

    fun updateCache(context: Context?) {
        if (context == null) return
        val settingsManager = PreferenceManager.getDefaultSharedPreferences(context)

        for (k in context.resources.getStringArray(R.array.poster_ui_options_values)) {
            showCache[k] = settingsManager.getBoolean(k, showCache[k] ?: true)
        }
    }

    @SuppressLint("StringFormatInvalid")
    fun bind(
        clickCallback: (SearchClickCallback) -> Unit,
        card: SearchResponse,
        position: Int,
        itemView: View,
        nextFocusUp: Int? = null,
        nextFocusDown: Int? = null,
        colorCallback: ((Palette) -> Unit)? = null
    ) {
        val cardView: ImageView = itemView.findViewById(R.id.imageView)
        val cardText: TextView? = itemView.findViewById(R.id.imageText)
        // AUDIT H8: monogram fallback of a radio card, shown when the station has no
        // logo or when the logo fails to load.
        val monogram: TextView? = itemView.findViewById(R.id.radio_monogram)

        val textIsDub: TextView? = itemView.findViewById(R.id.text_is_dub)
        val textIsSub: TextView? = itemView.findViewById(R.id.text_is_sub)
        val textFlag: TextView? = itemView.findViewById(R.id.text_flag)
        val rating: TextView? = itemView.findViewById(R.id.text_rating)

        val textQuality: TextView? = itemView.findViewById(R.id.text_quality)
        val shadow: View? = itemView.findViewById(R.id.title_shadow)

        val bg: CardView = itemView.findViewById(R.id.background_card)

        val bar: ProgressBar? = itemView.findViewById(R.id.watchProgress)
        val playImg: ImageView? = itemView.findViewById(R.id.search_item_download_play)
        val episodeText: TextView? = itemView.findViewById(R.id.episode_text)

        // Do logic

        bar?.isVisible = false
        playImg?.isVisible = false
        textIsDub?.isVisible = false
        textIsSub?.isVisible = false
        textFlag?.isVisible = false
        rating?.isVisible = false
        episodeText?.isVisible = false

        val showSub = showCache[textIsDub?.context?.getString(R.string.show_sub_key)] ?: false
        val showDub = showCache[textIsDub?.context?.getString(R.string.show_dub_key)] ?: false
        val showTitle = showCache[cardText?.context?.getString(R.string.show_title_key)] ?: false
        val showEpisodeText = showCache[cardText?.context?.getString(R.string.show_episode_text_key)] ?: false
        val showHd = showCache[textQuality?.context?.getString(R.string.show_hd_key)] ?: false
        val showRatingView =
            showCache[textQuality?.context?.getString(R.string.show_rating_key)] ?: false
        if (card is SyncAPI.LibraryItem) {
            val ratingText = card.personalRating?.toStringNull(0.1, 10, 1)
            val showRating = !ratingText.isNullOrBlank()
            rating?.isVisible = showRating
            if (showRating) {
                rating?.text = ratingText
            }
        } else if (showRatingView) {
            val ratingText = card.score?.toStringNull(0.1, 10, 1)
            val showRating = !ratingText.isNullOrBlank()
            rating?.isVisible = showRating
            if (showRating) {
                rating?.text = ratingText
            }
        }

        val isDirectRadio = card is DirectRadioSearchResponse
        val isDirectMusic = card is DirectMusicSearchResponse
        shadow?.isVisible = showTitle || isDirectRadio || isDirectMusic

        when (card.quality) {
            SearchQuality.BlueRay -> R.string.quality_blueray
            SearchQuality.Cam -> R.string.quality_cam
            SearchQuality.CamRip -> R.string.quality_cam_rip
            SearchQuality.DVD -> R.string.quality_dvd
            SearchQuality.HD -> R.string.quality_hd
            SearchQuality.HQ -> R.string.quality_hq
            SearchQuality.HdCam -> R.string.quality_cam_hd
            SearchQuality.Telecine -> R.string.quality_tc
            SearchQuality.Telesync -> R.string.quality_ts
            SearchQuality.WorkPrint -> R.string.quality_workprint
            SearchQuality.SD -> R.string.quality_sd
            SearchQuality.FourK -> R.string.quality_4k
            SearchQuality.UHD -> R.string.quality_uhd
            SearchQuality.SDR -> R.string.quality_sdr
            SearchQuality.HDR -> R.string.quality_hdr
            SearchQuality.WebRip -> R.string.quality_webrip
            null -> null
        }?.let { textRes ->
            textQuality?.setText(textRes)
            textQuality?.isVisible = showHd
        } ?: run {
            textQuality?.isVisible = false
        }

        cardText?.text = card.name
        // 4.9.8 : le titre est posé sur l'affiche (dégradé sombre) aussi sur téléphone :
        // toujours blanc dans ce cas, quel que soit le thème (clair ou sombre).
        val titleOnPoster = generateSequence(cardText?.parent) { it.parent }.any { it === bg }
        cardText?.setTextColor(
            if (titleOnPoster) android.graphics.Color.WHITE
            else itemView.context.colorFromAttribute(R.attr.textColor)
        )
        cardText?.isVisible = showTitle || isDirectRadio || isDirectMusic
        cardView.isVisible = true
        if (isDirectRadio) {
            // AUDIT H8: one neutral rounded tile for every station, logo inside with a
            // generous inner margin and never full-bleed. Station logos have every shape
            // there is - square favicons, wide wordmarks, tiny PNGs - and painting them
            // straight onto the card made the row look like a set of different objects,
            // with the two BBC favicons reading as broken images. When a logo is missing
            // or fails, the station initials are drawn on the same tile: the generic
            // radio icon was unreadable at row scale and four stations shared it.
            cardView.scaleType = ImageView.ScaleType.FIT_CENTER
            cardView.setBackgroundResource(R.drawable.missa_radio_logo_tile)
            cardView.setTag(R.id.missa_radio_logo_key, card.url)
            // Nom de la station sous la carte (téléphone) ou par-dessus (TV) : marges différentes.
            var p = cardText?.parent
            var titleOverlaid = false
            while (p != null) {
                if (p === bg) { titleOverlaid = true; break }
                p = p.parent
            }
            applyRadioLogoInsets(cardView, titleOverlaid)
            monogram?.text = radioMonogram(card.name)
            val logos = (listOfNotNull(card.posterUrl) + card.logoFallbacks)
                .filter { it.isNotBlank() }
                .distinct()
            loadRadioLogo(cardView, monogram, card.url, logos, 0, card.posterHeaders)
        } else if (isDirectMusic) {
            // The tile and the monogram belong to radio cards only, and a card view is
            // recycled: every other branch has to clear them.
            cardView.setTag(R.id.missa_radio_logo_key, null)
            cardView.background = null
            monogram?.isVisible = false
            if (!card.posterUrl.isNullOrEmpty()) {
                cardView.scaleType = ImageView.ScaleType.CENTER_CROP
                cardView.setPadding(0, 0, 0, 0)
                cardView.loadImage(card.posterUrl, card.posterHeaders) {
                    error { getImageFromDrawable(itemView.context, R.drawable.ic_missa_music) }
                }
            } else {
                cardView.scaleType = ImageView.ScaleType.FIT_CENTER
                cardView.setPadding(24.toPx, 20.toPx, 24.toPx, 36.toPx)
                cardView.loadImage(R.drawable.ic_missa_music)
            }
        } else {
            cardView.setTag(R.id.missa_radio_logo_key, null)
            cardView.background = null
            monogram?.isVisible = false
            cardView.scaleType = ImageView.ScaleType.CENTER_CROP
            cardView.setPadding(0, 0, 0, 0)
            if (!card.posterUrl.isNullOrEmpty()) {
                cardView.loadImage(card.posterUrl, card.posterHeaders) {
                    error { getImageFromDrawable(itemView.context, R.drawable.default_cover) }
                }
            } else {
                cardView.loadImage(R.drawable.default_cover)
            }
        }

        fun click(view: View?) {
            clickCallback.invoke(
                SearchClickCallback(
                    if (card is DataStoreHelper.ResumeWatchingResult) SEARCH_ACTION_PLAY_FILE else SEARCH_ACTION_LOAD,
                    view ?: return,
                    position,
                    card
                )
            )
        }

        fun longClick(view: View?) {
            clickCallback.invoke(
                SearchClickCallback(
                    SEARCH_ACTION_SHOW_METADATA,
                    view ?: return,
                    position,
                    card
                )
            )
        }

        fun focus(view: View?, focus: Boolean) {
            if (focus) {
                clickCallback.invoke(
                    SearchClickCallback(
                        SEARCH_ACTION_FOCUSED,
                        view ?: return,
                        position,
                        card
                    )
                )
            }
        }

        bg.isFocusable = false
        bg.isFocusableInTouchMode = false
        if (!isLayout(TV or EMULATOR)) {
            bg.setOnClickListener {
                click(it)
            }
            bg.setOnLongClickListener {
                longClick(it)
                return@setOnLongClickListener true
            }
        } else {
            bg.setOnClickListener(null)
            bg.setOnLongClickListener(null)
            bg.isClickable = false
            bg.isLongClickable = false
        }
        //
        //
        //

        itemView.setOnClickListener {
            click(it)
        }
        if (nextFocusUp != null) {
            itemView.nextFocusUpId = nextFocusUp
        }

        if (nextFocusDown != null) {
            itemView.nextFocusDownId = nextFocusDown
        }

        if (isLayout(TV or EMULATOR)) {
            itemView.isFocusableInTouchMode = true
            itemView.isFocusable = true
        }

        /**/

        itemView.setOnLongClickListener {
            longClick(it)
            return@setOnLongClickListener true
        }

        /*bg.setOnFocusChangeListener { view, b ->
            focus(view, b)
        }*/

        itemView.setOnFocusChangeListener { view, b ->
            focus(view, b)
        }

        when (card) {
            is DirectRadioSearchResponse -> {
                // AUDIT H7: getFlagFromIso reads the code as a *language*, so "AF" (Africa)
                // came back as the South African flag. RadioOrigin only flags real countries.
                val flagEmoji = RadioOrigin.flagFor(card.country)
                if (!flagEmoji.isNullOrBlank()) {
                    textFlag?.apply {
                        isVisible = true
                        text = flagEmoji
                    }
                }
            }

            is DirectMusicSearchResponse -> {
                val isActiveNow = DirectMusicPlayerManager.isTrackOrCollectionActive(card.trackId, card.url)
                if (isActiveNow) {
                    val musicState = DirectMusicPlayerManager.currentState()
                    val statusRes = if (musicState.isPlaying || musicState.isBuffering) {
                        R.string.universe_music_card_now_playing
                    } else {
                        R.string.universe_music_card_paused
                    }
                    episodeText?.apply {
                        isVisible = true
                        text = itemView.context.getString(statusRes)
                        setTextColor(itemView.context.colorFromAttribute(R.attr.missaAccentPrimary))
                    }
                    playImg?.isVisible = true
                    cardText?.setTextColor(itemView.context.colorFromAttribute(R.attr.missaAccentPrimary))
                } else {
                    episodeText?.setTextColor(itemView.context.colorFromAttribute(R.attr.white))
                    card.formattedDuration()?.let { dur ->
                        episodeText?.apply {
                            isVisible = true
                            text = dur
                        }
                    }
                }
            }

            is LiveSearchResponse -> {
                SubtitleHelper.getFlagFromIso(card.lang)?.let { flagEmoji ->
                    textFlag?.apply {
                        isVisible = true
                        text = flagEmoji
                    }
                }
            }

            is DataStoreHelper.ResumeWatchingResult -> {
                val pos = card.watchPos?.fixVisual()
                if (pos != null) {
                    bar?.max = (pos.duration / 1000).toInt()
                    bar?.progress = (pos.position / 1000).toInt()
                    bar?.visibility = View.VISIBLE
                }
                playImg?.visibility = View.VISIBLE
                if (card.type?.isMovieType() == false && showEpisodeText) {
                    episodeText?.context?.getShortSeasonText(card.episode, card.season)?.let {text->
                        episodeText.text = text
                        episodeText.isVisible = true
                    }
                }
            }

            is AnimeSearchResponse -> {
                val dubStatus = card.dubStatus
                if (!dubStatus.isNullOrEmpty()) {
                    if (dubStatus.contains(DubStatus.Dubbed)) {
                        textIsDub?.isVisible = showDub
                    }
                    if (dubStatus.contains(DubStatus.Subbed)) {
                        textIsSub?.isVisible = showSub
                    }
                }

                val dubEpisodes = card.episodes[DubStatus.Dubbed]
                val subEpisodes = card.episodes[DubStatus.Subbed]

                textIsDub?.apply {
                    val dubText = context.getString(R.string.app_dubbed_text)
                    text = if (dubEpisodes != null && dubEpisodes > 0) {
                        context.getString(R.string.app_dub_sub_episode_text_format)
                            .format(dubText, dubEpisodes)
                    } else {
                        dubText
                    }
                }

                textIsSub?.apply {
                    val subText = context.getString(R.string.app_subbed_text)
                    text = if (subEpisodes != null && subEpisodes > 0) {
                        context.getString(R.string.app_dub_sub_episode_text_format)
                            .format(subText, subEpisodes)
                    } else {
                        subText
                    }
                }
            }
        }

        // This is the logic for making the rounded corners more round on the top and bottom element
        // a bit dirty to do memory allocation, but it makes it more extensible and is easier to reason about
        // then a large if statement

        // Requires that the ordering here is the same as in the xml
        val boxes = arrayListOf<TextView>()
        for (view in arrayOf(textIsDub, textIsSub, rating)) {
            if (view?.isVisible == true) {
                boxes.add(view)
            }
        }
        if (boxes.size == 1) {
            boxes[0].setBackgroundResource(R.drawable.bg_color_both)
        } else if (boxes.size > 1) {
            boxes[0].setBackgroundResource(R.drawable.bg_color_top)
            for (i in 1 until boxes.size) {
                boxes[i].setBackgroundResource(R.drawable.bg_color_center)
            }
            boxes[boxes.size - 1].setBackgroundResource(R.drawable.bg_color_bottom)
        }
        textIsDub?.apply {
            backgroundTintList = ColorStateList.valueOf(context.colorFromAttribute(R.attr.textColor))
        }
    }

    /**
     * AUDIT H8: draws the station initials instead of the logo. The logo view keeps the
     * tile, only its content is cleared, so a station without artwork still gets the
     * same rounded frame as the others.
     */
    /**
     * Charge le logo d'une station en essayant chaque adresse à tour de rôle : le logo
     * principal, puis ses logos de secours. Les initiales n'apparaissent que si aucun
     * ne répond. Si la carte a été recyclée pour une autre station entre-temps, on s'arrête.
     */
    private fun loadRadioLogo(
        logo: ImageView,
        monogram: TextView?,
        stationKey: String,
        candidates: List<String>,
        index: Int,
        headers: Map<String, String>?
    ) {
        if (logo.getTag(R.id.missa_radio_logo_key) != stationKey) return
        val url = candidates.getOrNull(index)
        if (url == null) {
            logo.setImageDrawable(null)
            showRadioMonogram(monogram, logo, true)
            return
        }
        showRadioMonogram(monogram, logo, false)
        logo.loadImage(url, headers) {
            // Décodé à la taille du cadre, même s'il est plus petit (favicon 128 px) : le
            // logo remplit sa place au lieu de dépendre de l'agrandissement de l'ImageView.
            precision(Precision.EXACT)
            listener(
                onSuccess = { _, _ ->
                    if (logo.getTag(R.id.missa_radio_logo_key) == stationKey) {
                        showRadioMonogram(monogram, logo, false)
                    }
                },
                onError = { _, _ ->
                    logo.post { loadRadioLogo(logo, monogram, stationKey, candidates, index + 1, headers) }
                },
                onCancel = { /* a recycled card must not flicker to the monogram */ }
            )
        }
    }

    /**
     * Marges du logo dans la tuile, proportionnelles à la taille de la carte : le logo
     * occupe environ la moitié de la hauteur, quelle que soit la taille d'écran. Quand le nom
     * de la station est écrit par-dessus la carte, le bas lui reste réservé ; quand il est
     * écrit dessous (téléphone), le logo est centré.
     *
     * 4.9.6 : les logos s'affichaient en miniature dans les cartes paysage de l'accueil. Les
     * marges étaient calculées avec la taille de la carte recyclée (avant son changement de
     * format), et l'image n'était pas recadrée après un changement de marges. Maintenant :
     * taille visée de la carte (celle qu'on vient de lui donner), recadrage forcé, et logo
     * décodé à la taille exacte du cadre ([loadRadioLogo]).
     */
    private fun applyRadioLogoInsets(logo: ImageView, titleOverlaid: Boolean) {
        fun apply(view: ImageView, w: Int, h: Int) {
            if (view.getTag(R.id.missa_radio_logo_key) == null) return // recyclée hors radio
            if (h <= 0 || w <= 0) return
            val top: Int
            val bottom: Int
            val side: Int
            if (titleOverlaid) {
                top = (h * 0.18f).toInt()
                bottom = (h * 0.34f).toInt()
                side = maxOf((w * 0.20f).toInt(), top)
            } else {
                top = (h * 0.20f).toInt()
                bottom = top
                side = maxOf((w * 0.20f).toInt(), top)
            }
            if (view.paddingLeft == side && view.paddingTop == top && view.paddingBottom == bottom) return
            view.setPadding(side, top, side, bottom)
            // L'ImageView ne recalcule pas le cadrage de son image après un changement de
            // marges si sa taille ne change pas : on lui redonne l'image pour l'y obliger.
            view.drawable?.let { d ->
                view.setImageDrawable(null)
                view.setImageDrawable(d)
            }
        }
        // Taille visée : celle donnée à la carte juste avant (paysage / portrait), sinon la taille actuelle.
        val target = (logo.parent as? View)?.layoutParams
        val w = target?.width?.takeIf { it > 0 } ?: logo.width
        val h = target?.height?.takeIf { it > 0 } ?: logo.height
        if (w > 0 && h > 0) {
            apply(logo, w, h)
        } else {
            logo.setPadding(30.toPx, 20.toPx, 30.toPx, if (titleOverlaid) 38.toPx else 20.toPx)
        }
        // Et une fois la carte mise en page, avec sa taille réelle.
        logo.doOnNextLayout { apply(it as ImageView, it.width, it.height) }
    }

    private fun showRadioMonogram(monogram: TextView?, logo: ImageView, showMonogram: Boolean) {
        monogram?.isVisible = showMonogram
        if (showMonogram) logo.setImageDrawable(null)
    }

    /**
     * AUDIT H8: two or three letters that stand for a station name.
     * "Radio Balafon 90.3 Douala" -> "RB", "RFI Afrique" -> "RFI", "BBC" -> "BBC".
     */
    private fun radioMonogram(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.any(Char::isLetterOrDigit) }
        if (words.isEmpty()) return "?"
        val first = words[0].trim { !it.isLetterOrDigit() }
        val acronym = first.filter(Char::isLetterOrDigit)
        // A station that brands itself with an acronym keeps it whole: RFI, BBC, RTS, CRTV.
        if (acronym.length in 2..4 && acronym.all(Char::isUpperCase) && first == first.uppercase()) {
            return acronym
        }
        val initials = words.take(2).mapNotNull { word ->
            word.trim { !it.isLetterOrDigit() }.firstOrNull(Char::isLetterOrDigit)?.uppercaseChar()
        }.joinToString("")
        return initials.ifBlank { first.take(2).uppercase() }
    }
}
