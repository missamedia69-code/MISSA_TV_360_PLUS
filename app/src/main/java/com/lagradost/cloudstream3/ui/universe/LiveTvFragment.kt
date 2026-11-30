package com.lagradost.cloudstream3.ui.universe

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavOptions
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.player.ExtractorUri
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer
import com.lagradost.cloudstream3.ui.player.NoVideoGenerator
import com.lagradost.cloudstream3.ui.player.SubtitleData
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.launch
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Univers TV en direct : les chaînes du fichier `tv/chaines.m3u` du dépôt (voir
 * [MissaLiveTv]), en petites tuiles logo.
 *
 * Onglets : toutes les chaînes, favoris, catégories (group-title) et pays (tvg-country).
 * OK lance la chaîne dans le lecteur vidéo ; appui long (ou touche Menu) : favori.
 */
class LiveTvFragment : MissaLogoScreenFragment() {

    private sealed class Drill {
        data class Group(val name: String) : Drill()
        data class Country(val iso: String) : Drill()
        data class Search(val query: String) : Drill()
    }

    override val eyebrowRes = R.string.universe_eyebrow_live_tv
    override val titleRes = R.string.universe_live_tv_title

    /** Chaînes affichées : liste M3U du dépôt + chaînes des extensions « Live » (cumulées). */
    private var channels: List<MissaLiveTv.Channel> = emptyList()
    private var m3uChannels: List<MissaLiveTv.Channel> = emptyList()
    private var extChannels: List<MissaLiveTv.Channel> = MissaExtensionLiveTv.cached()

    /**
     * 4.9.6 : une seule tuile par chaîne. Les doublons (liste du dépôt + extensions, ou
     * plusieurs extensions) sont fusionnés et leurs sources essayées l'une après l'autre.
     */
    private var mergeGeneration = 0

    /** Fusion hors du fil principal (listes de plusieurs milliers de chaînes) ; false si dépassée. */
    private suspend fun mergeChannels(): Boolean {
        val gen = ++mergeGeneration
        val input = m3uChannels + extChannels
        val merged = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { MissaChannelMerge.merge(input) }
        if (gen != mergeGeneration) return false
        channels = merged
        return true
    }

    private fun tileKey(ch: MissaLiveTv.Channel) = "ch:" + (ch.mergeKey ?: ch.url)

    private fun isFavorite(ch: MissaLiveTv.Channel, favs: Set<String>) = ch.allSources.any { it.url in favs }

    private fun toggleFavorite(ch: MissaLiveTv.Channel) {
        val favs = MissaLiveTv.favoriteUrls()
        val marked = ch.allSources.filter { it.url in favs }
        if (marked.isEmpty()) MissaLiveTv.toggleFavorite(ch) else marked.forEach { MissaLiveTv.toggleFavorite(it) }
    }
    private var drill: Drill? = null
    private var returnFocusKey: String? = null
    /** Chaînes de la liste affichée, dans l'ordre : sert à retrouver la chaîne d'une tuile. */
    private var shown: List<MissaLiveTv.Channel> = emptyList()

    override fun initialTab(): String = TAB_ALL

    override fun tabs(): List<Pair<String, String>> = listOf(
        TAB_ALL to getString(R.string.live_tv_tab_all),
        TAB_RECENT to getString(R.string.live_tv_tab_recent),
        TAB_FAVORITES to getString(R.string.radio_tab_favorites),
        TAB_GROUPS to getString(R.string.live_tv_tab_groups),
        TAB_COUNTRIES to getString(R.string.radio_tab_countries)
    )

    override fun actions(): List<Pair<String, () -> Unit>> = listOf(
        getString(R.string.radio_action_search) to { askSearch() },
        getString(R.string.live_tv_action_refresh) to { refreshNow() }
    )

    // 4.9.8 : aperçu en direct de la chaîne sélectionnée (télévision, hors appareil léger).
    private var preview: MissaLivePreview? = null
    private val previewFocusListener = android.view.ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
        val pv = preview ?: return@OnGlobalFocusChangeListener
        val item = newFocus?.let { grid.findContainingItemView(it) } ?: return@OnGlobalFocusChangeListener
        val pos = grid.getChildAdapterPosition(item)
        val logo = gridAdapter.currentList.getOrNull(pos) as? LogoGridItem.Logo ?: return@OnGlobalFocusChangeListener
        val ch = shown.firstOrNull { tileKey(it) == logo.key } ?: return@OnGlobalFocusChangeListener
        val meta = listOfNotNull(ch.groups.firstOrNull(), ch.country?.let { countryName(it, Locale.getDefault()) }, ch.quality)
            .joinToString(" · ")
        pv.select(ch, meta)
    }

    /** Liste à gauche, aperçu à droite : la grille garde ~60 % de la largeur. */
    private fun setupPreview() {
        // Pas d'aperçu sur appareil léger, en mode « Économie de données » ou sur réseau facturé.
        if (!tvMode || MissaDeviceProfile.isLowRam() || MissaUiFactory.isDataSaverSettingEnabled() ||
            MissaDataUsage.isMetered(context)
        ) return
        val parent = grid.parent as? android.view.ViewGroup ?: return
        val index = parent.indexOfChild(grid)
        val gridParams = grid.layoutParams
        parent.removeView(grid)
        val row = android.widget.LinearLayout(requireContext()).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
        }
        row.addView(grid, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.MATCH_PARENT, 1.5f))
        val pv = MissaLivePreview(requireContext())
        row.addView(pv.root, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        parent.addView(row, index, gridParams)
        // Le nombre de colonnes suit la largeur de la grille (bindAdaptiveSpans) : rien à régler.
        preview = pv
        grid.viewTreeObserver.addOnGlobalFocusChangeListener(previewFocusListener)
    }

    override fun onPause() {
        super.onPause()
        preview?.stop()
    }

    override fun onDestroyView() {
        runCatching { grid.viewTreeObserver.removeOnGlobalFocusChangeListener(previewFocusListener) }
        preview?.release()
        preview = null
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupPreview()
        MissaLiveTv.updates.observe(viewLifecycleOwner) { stamp ->
            if (stamp != null && stamp > 0L) {
                m3uChannels = MissaLiveTv.cachedChannels()
                viewLifecycleOwner.lifecycleScope.launch {
                    if (mergeChannels() && isAdded) onListChanged()
                }
            }
        }
        load()
    }

    /** Retour du lecteur : même onglet, même sous-niveau, sélecteur sur la chaîne regardée. */
    override fun onViewRestored(): Boolean {
        when (val d = drill) {
            is Drill.Group -> showCrumb(getString(R.string.live_tv_tab_groups), d.name)
            is Drill.Country -> showCrumb(getString(R.string.radio_tab_countries), countryName(d.iso, Locale.getDefault()))
            is Drill.Search -> showCrumb(
                tabs().firstOrNull { it.first == selectedTab }?.second ?: getString(R.string.live_tv_tab_all),
                getString(R.string.radio_crumb_search, d.query)
            )
            null -> Unit
        }
        pendingRestore = true
        return true
    }

    private var pendingRestore = false

    private fun load() {
        if (channels.isNotEmpty()) {
            onListChanged()
        } else {
            setStatus(getString(R.string.radio_loading))
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val ctx = context ?: return@launch
            if (m3uChannels.isEmpty()) {
                m3uChannels = MissaLiveTv.channels(ctx)
                if (mergeChannels() && isAdded) onListChanged()
                if (!isAdded) return@launch
            }
            // Puis les chaînes des extensions installées, ajoutées à la liste dès qu'elles arrivent.
            val ext = MissaExtensionLiveTv.channels()
            if (!isAdded || ext == extChannels) return@launch
            extChannels = ext
            if (mergeChannels() && isAdded) onListChanged()
        }
    }

    private fun refreshNow() {
        val ctx = context ?: return
        Toast.makeText(ctx, R.string.live_tv_refreshing, Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val changed = MissaLiveTv.refresh(ctx)
            val ext = MissaExtensionLiveTv.channels(force = true)
            if (!isAdded) return@launch
            if (ext != extChannels) {
                extChannels = ext
                if (mergeChannels() && isAdded) onListChanged()
            }
            Toast.makeText(
                ctx,
                if (changed) R.string.live_tv_refreshed else R.string.live_tv_up_to_date,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun onListChanged() {
        setCounter(resources.getQuantityString(R.plurals.live_tv_channel_count, channels.size, channels.size))
        // Liste modifiée (chaînes d'extensions arrivées) : on garde l'onglet et la position.
        if (pendingRestore) {
            pendingRestore = false
            render(focusKey = lastOpenedKey, restoreScroll = true)
        } else {
            render(focusKey = if (grid.hasFocus()) lastOpenedKey else null)
        }
    }

    override fun onTabSelected(tabId: String) {
        closeDrill()
        render(scrollToTop = true)
    }

    private fun closeDrill() {
        drill = null
        hideCrumb()
    }

    override fun onBackInside(): Boolean {
        if (drill == null) return false
        val key = returnFocusKey
        closeDrill()
        render(focusKey = key)
        return true
    }

    // ------------------------------------------------------------------ Rendu

    private fun render(scrollToTop: Boolean = false, focusKey: String? = null, restoreScroll: Boolean = false) {
        if (!isAdded) return
        val favs = MissaLiveTv.favoriteUrls()
        var emptyMessage: String? = null
        val items: List<LogoGridItem> = when (val d = drill) {
            is Drill.Group -> channelItems(channels.filter { d.name in it.groups }, favs)
            is Drill.Country -> channelItems(channels.filter { it.country == d.iso }, favs)
            is Drill.Search -> channelItems(channels.filter { matches(it, d.query) }, favs).also {
                emptyMessage = getString(R.string.live_tv_search_empty)
            }
            null -> when (selectedTab) {
                // 4.9.8 : dernières chaînes ouvertes sur cet appareil, la plus récente d'abord.
                TAB_RECENT -> {
                    val byKey = channels.associateBy { MissaChannelHistory.key(it) }
                    channelItems(MissaChannelHistory.recentKeys().mapNotNull { byKey[it] }, favs, keepOrder = true).also {
                        emptyMessage = getString(R.string.live_tv_recent_empty)
                    }
                }
                TAB_FAVORITES -> channelItems(channels.filter { isFavorite(it, favs) }, favs).also {
                    emptyMessage = getString(R.string.live_tv_favorites_empty)
                }
                TAB_GROUPS -> {
                    shown = emptyList()
                    groupFolders()
                }
                TAB_COUNTRIES -> {
                    shown = emptyList()
                    emptyMessage = getString(R.string.live_tv_no_countries)
                    countryFolders()
                }
                else -> channelItems(channels, favs)
            }
        }
        setStatus(
            when {
                channels.isEmpty() -> getString(R.string.live_tv_empty)
                items.isEmpty() -> emptyMessage
                else -> null
            }
        )
        submit(items, scrollToTop = scrollToTop, focusKey = focusKey, restoreScroll = restoreScroll)
    }

    private fun channelItems(
        list: List<MissaLiveTv.Channel>,
        favs: Set<String>,
        keepOrder: Boolean = false,
    ): List<LogoGridItem> {
        // 4.9.8 : chaînes dont toutes les sources ont échoué plusieurs fois de suite sur cet
        // appareil : en fin de liste, marquées (jamais retirées : voir MissaChannelHistory).
        val weak = MissaChannelHistory.oftenUnavailable()
        val ordered = if (keepOrder || weak.isEmpty()) list
        else list.sortedBy { if (MissaChannelHistory.key(it) in weak) 1 else 0 }
        shown = ordered
        val weakText = getString(R.string.live_tv_often_unavailable)
        return ordered.map { ch ->
            val n = ch.allSources.size
            val isWeak = MissaChannelHistory.key(ch) in weak
            val sourcesText = if (isWeak) weakText
            else if (n > 1) resources.getQuantityString(R.plurals.live_tv_sources_count, n, n) else null
            LogoGridItem.Logo(
                key = tileKey(ch),
                title = ch.name,
                logos = ch.allSources.mapNotNull { it.logo }.distinct(),
                favorite = isFavorite(ch, favs),
                description = listOfNotNull(ch.name, ch.quality, ch.groups.firstOrNull(), sourcesText ?: ch.provider).joinToString(", "),
                badge = sourcesText
            )
        }
    }

    private fun groupFolders(): List<LogoGridItem> {
        val counts = LinkedHashMap<String, Int>()
        channels.forEach { ch -> ch.groups.ifEmpty { listOf(getString(R.string.live_tv_group_other)) }.forEach { counts[it] = (counts[it] ?: 0) + 1 } }
        val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        return counts.entries.sortedWith { a, b -> collator.compare(a.key, b.key) }.map { (name, n) ->
            LogoGridItem.Folder(
                key = "group:$name",
                title = name,
                subtitle = resources.getQuantityString(R.plurals.live_tv_channel_count, n, n),
                badge = name.take(1).uppercase(Locale.getDefault())
            )
        }
    }

    private fun countryFolders(): List<LogoGridItem> {
        val counts = channels.mapNotNull { it.country }.groupingBy { it }.eachCount()
        if (counts.isEmpty()) return emptyList()
        val locale = Locale.getDefault()
        val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        return counts.entries
            .map { (iso, n) -> Triple(iso, countryName(iso, locale), n) }
            .sortedWith { a, b -> collator.compare(a.second, b.second) }
            .map { (iso, name, n) ->
                LogoGridItem.Folder(
                    key = "country:$iso",
                    title = name,
                    subtitle = resources.getQuantityString(R.plurals.live_tv_channel_count, n, n),
                    badge = iso,
                    imageUrl = "https://flagcdn.com/w80/${iso.lowercase(Locale.ROOT)}.png"
                )
            }
    }

    private fun countryName(iso: String, locale: Locale): String =
        runCatching { Locale("", iso).getDisplayCountry(locale) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: iso

    private fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)

    private fun matches(ch: MissaLiveTv.Channel, query: String): Boolean {
        val q = normalize(query.trim())
        if (q.isEmpty()) return true
        return ch.allSources.any { normalize(it.name).contains(q) } || ch.groups.any { normalize(it).contains(q) } ||
            (ch.country?.let { normalize(countryName(it, Locale.getDefault())).contains(q) } ?: false)
    }

    // ------------------------------------------------------------------ Actions

    override fun onItemClick(item: LogoGridItem) {
        when {
            item.key.startsWith("group:") -> {
                val name = item.key.removePrefix("group:")
                openDrill(Drill.Group(name), getString(R.string.live_tv_tab_groups), name, item.key)
            }

            item.key.startsWith("country:") -> {
                val iso = item.key.removePrefix("country:")
                openDrill(Drill.Country(iso), getString(R.string.radio_tab_countries), countryName(iso, Locale.getDefault()), item.key)
            }

            item is LogoGridItem.Logo -> {
                val ch = shown.firstOrNull { tileKey(it) == item.key } ?: return
                play(ch)
            }
        }
    }

    private fun openDrill(target: Drill, backLabel: String, title: String, fromKey: String?) {
        drill = target
        returnFocusKey = fromKey
        showCrumb(backLabel, title)
        render(scrollToTop = true)
        updateCrumbTitle(getString(R.string.live_tv_crumb_count, title, shown.size))
    }

    override fun onItemLongClick(item: LogoGridItem) {
        val ctx = context ?: return
        val ch = shown.firstOrNull { tileKey(it) == item.key } ?: return
        val isFav = isFavorite(ch, MissaLiveTv.favoriteUrls())
        val options = listOf(
            getString(R.string.live_tv_option_watch) to { play(ch) },
            getString(if (isFav) R.string.radio_option_unfavorite else R.string.radio_option_favorite) to {
                toggleFavorite(ch)
                render()
            }
        )
        AlertDialog.Builder(ctx)
            .setTitle(
                listOfNotNull(
                    ch.name, ch.quality,
                    if (ch.alternates.isEmpty()) ch.provider
                    else resources.getQuantityString(R.plurals.live_tv_sources_count, ch.allSources.size, ch.allSources.size)
                ).joinToString(" · ")
            )
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun play(ch: MissaLiveTv.Channel) {
        val act = activity ?: return
        MissaChannelHistory.noteOpened(ch)
        // Aperçu arrêté AVANT le lecteur plein écran : certaines box ne décodent qu'une vidéo.
        preview?.release()
        // La radio s'arrête : on ne veut pas deux sons à la fois.
        DirectRadioPlayerManager.stop()
        // Chaîne d'extension seule : c'est l'extension qui fournit le flux (comme dans les autres
        // univers). Plusieurs sources : le lecteur les essaie l'une après l'autre.
        if (ch.alternates.isEmpty()) ch.source?.let { source ->
            act.loadSearchResult(source, START_ACTION_RESUME_LATEST)
            return
        }
        act.navigate(
            R.id.global_to_navigation_player,
            GeneratorPlayer.newInstance(LiveChannelGenerator(ch), 0),
            NavOptions.Builder().setPopUpTo(R.id.navigation_player, inclusive = true, saveState = false).build()
        )
    }

    private fun askSearch() {
        val ctx = context ?: return
        val input = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setSingleLine()
            hint = getString(R.string.live_tv_search_hint)
        }
        val box = FrameLayout(ctx).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        fun go() {
            val q = input.text?.toString()?.trim().orEmpty()
            if (q.isEmpty()) return
            val tabLabel = tabs().firstOrNull { it.first == selectedTab }?.second ?: getString(R.string.live_tv_tab_all)
            drill = Drill.Search(q)
            returnFocusKey = null
            val title = getString(R.string.radio_crumb_search, q)
            showCrumb(tabLabel, title)
            render(scrollToTop = true)
            updateCrumbTitle(getString(R.string.live_tv_crumb_count, title, shown.size))
        }
        val dialog = AlertDialog.Builder(ctx)
            .setTitle(R.string.radio_action_search)
            .setView(box)
            .setPositiveButton(R.string.radio_action_search) { _, _ -> go() }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                dialog.dismiss()
                go()
                true
            } else false
        }
        dialog.show()
        input.requestFocus()
    }

    companion object {
        private const val TAB_ALL = "all"
        private const val TAB_RECENT = "recent"
        private const val TAB_FAVORITES = "favorites"
        private const val TAB_GROUPS = "groups"
        private const val TAB_COUNTRIES = "countries"
    }
}

/**
 * Donne au lecteur vidéo les flux d'une chaîne, avec leurs Referer / User-Agent éventuels.
 *
 * 4.9.6 : une chaîne fusionnée ([MissaChannelMerge]) a plusieurs sources. Elles sont données
 * au lecteur dans l'ordre ([MissaLiveTv.Channel.allSources]) : la liste du dépôt tout de suite,
 * les extensions une par une (leur page puis leurs liens). Le lecteur démarre sur la première,
 * passe à la suivante si elle échoue ou n'affiche rien, et note celle qui marche
 * ([onSourcePlaying]) pour l'essayer en premier la prochaine fois.
 */
class LiveChannelGenerator(private val channel: MissaLiveTv.Channel) :
    NoVideoGenerator((channel.mergeKey ?: channel.url).hashCode()) {

    val sources: List<MissaLiveTv.Channel> = channel.allSources
    val sourceCount: Int get() = sources.size

    /** Adresse d'un lien → numéro de la source qui l'a fourni. */
    private val linkSource = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun sourceIndexOf(url: String?): Int? = url?.let { linkSource[it] }

    /** L'image s'affiche : source retenue pour cette chaîne, extension notée comme fiable. */
    fun onSourcePlaying(url: String?) {
        // 4.9.8 : la chaîne marche sur cet appareil : plus « souvent indisponible ».
        MissaChannelHistory.recordPlaying(MissaChannelHistory.key(channel))
        val index = sourceIndexOf(url) ?: return
        val src = sources.getOrNull(index) ?: return
        MissaChannelMerge.rememberWorking(channel.mergeKey, src.url)
        com.lagradost.cloudstream3.ui.player.MissaProviderHealth.recordSuccess(src.provider)
    }

    /** 4.9.8 : aucune source n'a rien donné : compté pour « souvent indisponible ». */
    fun onAllSourcesFailed() {
        MissaChannelHistory.recordAllSourcesFailed(MissaChannelHistory.key(channel))
    }

    /** La source n'a rien donné (erreur ou pas d'image à temps). */
    fun onSourceFailed(url: String?) {
        val index = sourceIndexOf(url) ?: return
        com.lagradost.cloudstream3.ui.player.MissaProviderHealth.recordFailure(sources.getOrNull(index)?.provider)
    }

    override suspend fun generateLinks(
        clearCache: Boolean,
        sourceTypes: Set<ExtractorLinkType>,
        callback: (Pair<ExtractorLink?, ExtractorUri?>) -> Unit,
        subtitleCallback: (SubtitleData) -> Unit,
        offset: Int,
        isCasting: Boolean
    ): Boolean {
        var any = false
        // Les flux directs d'abord, sans attendre les extensions (plus lentes), mais chacun à sa
        // place : le lecteur garde l'ordre d'arrivée des liens de même qualité.
        val (direct, viaExtension) = sources.withIndex().partition { it.value.source == null }
        val ordered = if (direct.firstOrNull()?.index == 0) direct + viaExtension else sources.withIndex().toList()
        for ((index, src) in ordered) {
            val search = src.source
            if (search == null) {
                val link = newExtractorLink(
                    source = sourceLabel(index, src), name = sourceLabel(index, src), url = src.url,
                    type = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { detectType(src) }
                ) {
                    referer = src.referer.orEmpty()
                    quality = Qualities.Unknown.value
                    src.userAgent?.let { headers = mapOf("User-Agent" to it) }
                }
                linkSource[link.url] = index
                callback(link to null)
                any = true
                continue
            }
            // Chaîne d'extension : page de la chaîne, puis ses liens (20 s au plus par source).
            val got = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(20_000L) { extensionLinks(index, search, isCasting, callback) }
            }.getOrNull() == true
            if (!got) com.lagradost.cloudstream3.ui.player.MissaProviderHealth.recordFailure(src.provider)
            any = any || got
        }
        return any
    }

    private suspend fun extensionLinks(
        index: Int,
        search: com.lagradost.cloudstream3.SearchResponse,
        isCasting: Boolean,
        callback: (Pair<ExtractorLink?, ExtractorUri?>) -> Unit
    ): Boolean {
        val api = com.lagradost.cloudstream3.APIHolder.getApiFromNameNull(search.apiName) ?: return false
        val repo = com.lagradost.cloudstream3.ui.APIRepository(api)
        val page = (repo.load(search.url) as? com.lagradost.cloudstream3.mvvm.Resource.Success)?.value ?: return false
        val data = when (page) {
            is com.lagradost.cloudstream3.LiveStreamLoadResponse -> page.dataUrl
            is com.lagradost.cloudstream3.MovieLoadResponse -> page.dataUrl
            is com.lagradost.cloudstream3.TvSeriesLoadResponse -> page.episodes.firstOrNull()?.data
            else -> null
        } ?: return false
        var found = false
        repo.loadLinks(data, isCasting, subtitleCallback = { }) { link ->
            // Même qualité pour tous : l'ordre des sources décide, pas la qualité annoncée.
            link.quality = Qualities.Unknown.value
            linkSource[link.url] = index
            found = true
            callback(link to null)
        }
        return found
    }

    private fun sourceLabel(index: Int, src: MissaLiveTv.Channel): String =
        if (sourceCount <= 1) src.name else "${src.name} · ${src.provider ?: "MISSA TV"}"

    /**
     * Format du flux. L'adresse suffit quand elle finit par .m3u8, .mpd, .ts, .mp4… Sinon
     * (adresses en .php, sans extension, récepteurs satellite « :8001/1:0:1:… »), le lecteur
     * la prenait pour une vidéo simple et beaucoup de chaînes HLS ne démarraient pas : on lit
     * alors l'en-tête et les premiers octets du flux (5 s au plus) pour connaître le vrai format.
     */
    private fun detectType(ch: MissaLiveTv.Channel): ExtractorLinkType? {
        val path = runCatching { java.net.URI(ch.url).path.orEmpty().lowercase() }.getOrDefault("")
        if (listOf(".m3u8", ".m3u", ".mpd", ".ts", ".mp4", ".mkv", ".aac", ".mp3").any { path.endsWith(it) }) {
            return null // déduit de l'adresse, comme avant
        }
        if (!ch.url.startsWith("http", ignoreCase = true)) return null
        return runCatching {
            val conn = java.net.URL(ch.url).openConnection() as java.net.HttpURLConnection
            try {
                conn.connectTimeout = 5_000
                conn.readTimeout = 5_000
                conn.instanceFollowRedirects = true
                ch.userAgent?.let { conn.setRequestProperty("User-Agent", it) }
                ch.referer?.takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("Referer", it) }
                conn.setRequestProperty("Range", "bytes=0-1023")
                val contentType = conn.contentType.orEmpty().lowercase()
                val head = conn.inputStream.use { input ->
                    val buf = ByteArray(1024)
                    val n = input.read(buf)
                    if (n > 0) String(buf, 0, n, Charsets.ISO_8859_1) else ""
                }
                when {
                    "mpegurl" in contentType || head.trimStart().startsWith("#EXTM3U") -> ExtractorLinkType.M3U8
                    "dash+xml" in contentType || head.contains("<MPD", ignoreCase = true) -> ExtractorLinkType.DASH
                    else -> ExtractorLinkType.VIDEO
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
