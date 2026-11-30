package com.lagradost.cloudstream3.ui.universe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.media3.ui.PlayerView
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.ui.BaseAdapter
import com.lagradost.cloudstream3.ui.home.HomeChildItemAdapter
import com.lagradost.cloudstream3.ui.result.FOCUS_SELF
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.ui.result.setLinearListLayout
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_FOCUSED
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_LOAD
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_SHOW_METADATA
import com.lagradost.cloudstream3.ui.search.SearchClickCallback
import com.lagradost.cloudstream3.ui.search.SearchHelper
import com.lagradost.cloudstream3.ui.search.SearchResultBuilder
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.AppContextUtils.setDefaultFocus
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import com.lagradost.cloudstream3.utils.UIHelper.hideKeyboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-universe cinematic discovery screen for MISSA TV 360 PLUS.
 *
 * Implements:
 * - HOME-01 / HOME-02: Split ListAdapter + DiffUtil items, sticky compact filter bar, capped Hero height.
 * - HOME-05 / HOME-06: Shimmer skeleton + provider progress & 4 distinct empty/error states.
 * - HOME-07 / NAV-04: Scoped in-universe filter/search, vertical grid results, recent chips & TV voice search.
 * - HOME-08 / I18N-01: Short 1–2 word category pills (max 8 + More…), multi-source checkbox sheet.
 * - HOME-10 / HOME-11 / HOME-12 / HOME-13: Editorial rows + See All sort sheet, Undo Snackbar, 1-tap details, SwipeRefreshLayout.
 * - NAV-02 / NAV-03 / NAV-05: Globals.isLayout(TV or EMULATOR), per-universe focus memory, quick-return mobile top shell.
 * - TRUST-01 / FLOW-01 / FLOW-02: Kids Parental PIN lock, 3-step Onboarding Wizard, Live channel favorites & zapping.
 */
/**
 * Ce qu'on retient de la dernière position connue dans un univers, pour que le sélecteur
 * revienne sur l'élément réellement choisi (NAV-02).
 *
 * @param rowKey identifiant de la rangée (héros, « Reprendre », catégorie…)
 * @param itemUrl url de la carte ouverte, utile si le contenu de la rangée a changé
 * @param itemPosition rang de la carte dans le rail interne de la rangée
 */
private data class UniverseFocusMemory(
    val rowKey: String,
    val itemUrl: String = "",
    val itemPosition: Int = -1
)

class MediaUniverseFragment : Fragment(), UniverseScreenAdapter.Callbacks {
    companion object {
        const val ARG_UNIVERSE_ID = "universe_id"
        private const val MAX_INLINE_CATEGORY_PILLS = 8
        /** ANR-01: how long several invalidations are merged before the screen is projected. */
        private const val RENDER_COALESCE_MS = 70L
        /**
         * La liste arrive parfois en plusieurs temps : on réessaie de poser le sélecteur sur
         * l'élément retenu avant de renoncer (NAV-02).
         */
        private const val FOCUS_RESTORE_MAX_ATTEMPTS = 4
        private const val FOCUS_RESTORE_RETRY_MS = 90L
        private val focusMemoryByUniverse = ConcurrentHashMap<String, UniverseFocusMemory>()

        /** Contextual filter strip is hidden on Home and shown inside dedicated universes (Films, Series, …). */
        fun shouldShowContextualFilterBar(universeId: String): Boolean =
            universeId.lowercase(Locale.ROOT) != "home"

        /**
         * Builds a localized Android TV & Mobile speech-recognition Intent (`ACTION_RECOGNIZE_SPEECH`)
         * compatible with Google TV Voice Assistant, Speech Services by Google, and AOSP recognizers.
         */
        fun buildVoiceSearchIntent(
            universeId: String,
            musicPrompt: String,
            genericPrompt: String,
            localeTag: String = Locale.getDefault().toLanguageTag()
        ): Intent {
            val prompt = if (universeId.equals("music", ignoreCase = true)) musicPrompt else genericPrompt
            return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                if (localeTag.isNotBlank()) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                }
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
            }
        }
    }

    private val viewModel: MediaUniverseViewModel by activityViewModels()

    private val universeId: String
        get() = arguments?.getString(ARG_UNIVERSE_ID)?.lowercase(Locale.ROOT) ?: "home"

    /** Contextual category/source/search strip appears inside dedicated universes (Films, Series, …), not on Home. */
    private val showContextualFilterBar: Boolean
        get() = shouldShowContextualFilterBar(universeId)

    private var stickyFilterBar: View? = null
    private var swipeRefresh: SwipeRefreshLayout? = null
    private var masterRecycler: RecyclerView? = null
    private var loadingBar: ProgressBar? = null
    private var categoryPillsRecycler: RecyclerView? = null
    private var kidsPinBtn: MaterialButton? = null
    private var sourceFilterBtn: MaterialButton? = null
    private var toggleFilterBtn: MaterialButton? = null
    private var topVoiceSearchBtn: MaterialButton? = null
    private var inlineFilterPanel: View? = null
    private var searchInput: EditText? = null
    private var voiceSearchBtn: ImageButton? = null
    private var searchClearBtn: ImageButton? = null
    private var searchSubmitBtn: MaterialButton? = null
    private var searchProgressText: TextView? = null
    private var recentSearchesScroll: HorizontalScrollView? = null
    private var recentSearchesContainer: LinearLayout? = null

    private var screenAdapter: UniverseScreenAdapter? = null
    private var categoryPillAdapter: CategoryFilterPillAdapter? = null

    // --- ANR-01 render throttling -------------------------------------------------
    // A cold start posts one snapshot per finished provider plus the harvest and the
    // enrichment pass. Each one used to re-project the whole catalogue (~2 000 entries)
    // on the main thread, which is what froze the UI for seconds and got the app killed
    // on its very first launch. Renders are now coalesced, and a snapshot that only
    // moves the progress counters is ignored entirely.
    private val renderHandler by lazy { Handler(Looper.getMainLooper()) }
    private val renderRunnable = Runnable { renderScreenInternal() }
    private var lastRenderedEntries: Any? = null
    private var lastRenderedLoading: Boolean? = null

    private var currentSearchQuery: String = ""
    private var searchOverrideEntries: List<UnifiedCatalogEntry>? = null
    private var selectedCategoryKey: String? = null
    private var selectedSources: Set<String> = emptySet()
    private var showAllRows: Boolean = false
    private var searchJob: Job? = null
    private var typingDebounceJob: Job? = null
    private var isOnlineSearchInFlight: Boolean = false
    private var suppressSearchTextWatcher: Boolean = false
    private var lastProjection: UniverseScreenProjection? = null
    /** PERF A3 : see [renderScreenInternal], guards against out-of-order projections. */
    private var projectionGeneration = 0
    private var didRestoreUniverseFocus = false
    private var lastObservedMusicSyncSig: String = "idle"

    private val voiceRecognizerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                inlineFilterPanel?.isVisible = true
                suppressSearchTextWatcher = true
                searchInput?.setText(spoken)
                suppressSearchTextWatcher = false
                submitInUniverseSearch(spoken)
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_media_universe, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val ctx = requireContext()
        HomeChildItemAdapter.updatePosterSize(ctx)
        SearchResultBuilder.updateCache(ctx)

        stickyFilterBar = view.findViewById(R.id.universe_sticky_filter_bar)
        swipeRefresh = view.findViewById(R.id.universe_swipe_refresh)
        masterRecycler = view.findViewById(R.id.universe_master_recycler)
        loadingBar = view.findViewById(R.id.universe_loading_bar)
        categoryPillsRecycler = view.findViewById(R.id.universe_category_pills_recycler)
        kidsPinBtn = view.findViewById(R.id.universe_kids_pin_btn)
        sourceFilterBtn = view.findViewById(R.id.universe_source_filter_btn)
        toggleFilterBtn = view.findViewById(R.id.universe_toggle_filter_btn)
        topVoiceSearchBtn = view.findViewById(R.id.universe_top_voice_search_btn)
        inlineFilterPanel = view.findViewById(R.id.universe_inline_filter_panel)
        searchInput = view.findViewById(R.id.universe_search_input)
        voiceSearchBtn = view.findViewById(R.id.universe_voice_search_btn)
        searchClearBtn = view.findViewById(R.id.universe_search_clear)
        searchSubmitBtn = view.findViewById(R.id.universe_search_submit)
        searchProgressText = view.findViewById(R.id.universe_search_progress_text)
        recentSearchesScroll = view.findViewById(R.id.universe_recent_searches_scroll)
        recentSearchesContainer = view.findViewById(R.id.universe_recent_searches_container)

        setupSportsScheduleEntry(view)
        setupStickyFilterBar()
        setupMasterRecycler()

        viewModel.catalogSnapshot.observe(viewLifecycleOwner) { snapshot ->
            val activelyLoading = snapshot.isLoading || searchJob?.isActive == true
            loadingBar?.isVisible = activelyLoading
            if (!activelyLoading) {
                swipeRefresh?.isRefreshing = false
            }
            // ANR-01: when only the counters moved (one more provider finished), the visible
            // content is identical - re-projecting thousands of entries would block the main
            // thread for nothing. See the note on the throttling fields above.
            if (snapshot.entries === lastRenderedEntries && snapshot.isLoading == lastRenderedLoading) {
                return@observe
            }
            lastRenderedEntries = snapshot.entries
            lastRenderedLoading = snapshot.isLoading
            renderScreen()
        }

        DirectRadioPlayerManager.state.observe(viewLifecycleOwner) {
            if (universeId == "radio" || universeId == "home") {
                renderScreen()
            }
        }

        // Re-render the visible universe when the asynchronous multi-provider radio catalogue updates.
        DirectRadioPlayerManager.stationsUpdated.observe(viewLifecycleOwner) {
            if (universeId == "radio" || universeId == "home") {
                renderScreen()
            }
        }

        DirectMusicPlayerManager.state.observe(viewLifecycleOwner) { nextState ->
            if (universeId == "music") {
                if (!tryApplyMusicProgressOnlyUpdate(nextState)) {
                    renderScreen()
                }
            } else if (universeId == "home" || universeId == "podcasts") {
                val sig = DirectMusicPlayerManager.activePlaybackSyncSignature()
                if (sig != lastObservedMusicSyncSig) {
                    lastObservedMusicSyncSig = sig
                    renderScreen()
                }
            }
        }

        DirectMusicPlayerManager.tracksUpdated.observe(viewLifecycleOwner) {
            if (universeId == "music" || universeId == "home") {
                renderScreen()
            }
        }

        // Documentaires & Live (100 % YouTube) : on redessine quand le catalogue arrive.
        DirectDocsPlayerManager.videosUpdated.observe(viewLifecycleOwner) {
            if (universeId == "documentaries") {
                renderScreen()
            }
        }

        // Re-render when the per-launch rotated Kids catalogue arrives from YouTube (KIDS-01).
        DirectKidsPlayerManager.videosUpdated.observe(viewLifecycleOwner) {
            if (universeId == "kids" || universeId == "home") {
                renderScreen()
            }
        }

        // Le catalogue Podcasts se moissonne en arrière-plan : l'écran doit se redessiner quand
        // il arrive, sinon l'univers resterait vide jusqu'au prochain passage par l'accueil.
        DirectPodcastPlayerManager.showsUpdated.observe(viewLifecycleOwner) {
            if (universeId == "podcasts" || universeId == "home") {
                renderScreen()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (universeId == "music") {
            DirectMusicPlayerManager.setMusicScreenVisible(context, true)
        }
    }

    override fun onStop() {
        if (universeId == "music") {
            DirectMusicPlayerManager.setMusicScreenVisible(context, false)
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        didRestoreUniverseFocus = false
        // 4.9.5 : ne recharge que si les extensions de cet univers ont des copies trop
        // anciennes ; interrompt le chargement d'un autre univers.
        viewModel.onUniverseVisible(universeId)
        viewModel.refreshResumeWatching()
        if (universeId == "music" && !DirectMusicPlayerManager.hasSelectedMusicStyles()) {
            view?.post {
                val ctx = context ?: return@post
                MissaUniverseDialogs.showMusicStyleOnboardingDialog(
                    context = ctx,
                    isInitialOnboarding = true
                ) {
                    renderScreen()
                }
            }
        }
    }

    override fun onDestroyView() {
        renderHandler.removeCallbacks(renderRunnable)
        lastRenderedEntries = null
        lastRenderedLoading = null
        searchJob?.cancel()
        typingDebounceJob?.cancel()
        stickyFilterBar = null
        swipeRefresh = null
        masterRecycler = null
        loadingBar = null
        categoryPillsRecycler = null
        kidsPinBtn = null
        sourceFilterBtn = null
        toggleFilterBtn = null
        topVoiceSearchBtn = null
        inlineFilterPanel = null
        searchInput = null
        voiceSearchBtn = null
        searchClearBtn = null
        searchSubmitBtn = null
        searchProgressText = null
        recentSearchesScroll = null
        recentSearchesContainer = null
        screenAdapter = null
        categoryPillAdapter = null
        super.onDestroyView()
    }

    private fun setupStickyFilterBar() {
        stickyFilterBar?.isVisible = showContextualFilterBar
        if (!showContextualFilterBar) {
            inlineFilterPanel?.isVisible = false
            return
        }

        val ctx = requireContext()
        val def = MissaUniverses.byId(universeId)
        val isTv = MissaUiFactory.isTvLayoutMode()

        // Scoped hint explicitly labels this as in-universe filtering (NAV-04)
        searchInput?.hint = if (universeId == "music") {
            ctx.getString(R.string.universe_music_search_hint)
        } else {
            ctx.getString(
                R.string.universe_filter_in_universe_hint,
                ctx.getString(def.titleRes)
            )
        }

        // On mobile/tablet, expose the search bar immediately in Radio; in Musiques the top strip's
        // elongated search bar fills the space vacated by the single-source selector and expands on tap.
        if (!isTv && universeId == "radio") {
            inlineFilterPanel?.isVisible = true
            renderRecentSearchChips()
        }

        val pillAdapter = CategoryFilterPillAdapter { pill ->
            if (pill.isOverflowMore) {
                val cats = lastProjection?.availableCategories.orEmpty()
                MissaUniverseDialogs.showCategoryOverflowSheet(
                    context = requireContext(),
                    categories = cats,
                    selectedKey = selectedCategoryKey
                ) { chosen ->
                    selectedCategoryKey = chosen
                    renderScreen()
                }
            } else {
                selectedCategoryKey = if (pill.key == selectedCategoryKey) null else pill.key
                renderScreen()
            }
        }
        categoryPillAdapter = pillAdapter
        categoryPillsRecycler?.apply {
            setLinearListLayout(
                isHorizontal = true,
                nextLeft = R.id.nav_rail_view,
                nextRight = FOCUS_SELF,
                endEscapeTarget = {
                    listOfNotNull(kidsPinBtn, sourceFilterBtn, toggleFilterBtn, topVoiceSearchBtn)
                        .firstOrNull { it.isShown && it.isFocusable }
                }
            )
            itemAnimator = null
            adapter = pillAdapter
        }

        val rightFilterControls = listOfNotNull(kidsPinBtn, sourceFilterBtn, toggleFilterBtn, topVoiceSearchBtn)
        val filterBarDownHandler = View.OnKeyListener { v, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        val visibleRight = rightFilterControls.filter { it.isShown && it.isFocusable }
                        val idx = visibleRight.indexOf(v)
                        if (idx == 0) {
                            val lm = categoryPillsRecycler?.layoutManager
                            val rightmostPill = lm?.let {
                                (it.childCount - 1 downTo 0)
                                    .mapNotNull { i -> it.getChildAt(i) }
                                    .firstOrNull { p -> p.isShown && p.isFocusable }
                            }
                            if (rightmostPill?.requestFocus() == true) return@OnKeyListener true
                        } else if (idx > 0) {
                            if (visibleRight[idx - 1].requestFocus()) return@OnKeyListener true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val visibleRight = rightFilterControls.filter { it.isShown && it.isFocusable }
                        val idx = visibleRight.indexOf(v)
                        if (idx >= 0 && idx < visibleRight.lastIndex) {
                            if (visibleRight[idx + 1].requestFocus()) return@OnKeyListener true
                        } else if (idx == visibleRight.lastIndex) {
                            return@OnKeyListener true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (inlineFilterPanel?.isVisible != true) {
                            val rv = masterRecycler
                            if (rv != null && rv.isShown) {
                                MissaTvFocusHelper.findAdjacentFocusableInContainer(rv, v, View.FOCUS_DOWN)
                                    ?.let { if (it.requestFocus()) return@OnKeyListener true }
                            }
                        }
                    }
                }
            }
            false
        }
        rightFilterControls.forEach { btn ->
            btn.setOnKeyListener(filterBarDownHandler)
            btn.setOnFocusChangeListener { _, hasFocus ->
                val isSelected = when {
                    btn === toggleFilterBtn -> inlineFilterPanel?.isVisible == true || currentSearchQuery.isNotBlank()
                    btn === sourceFilterBtn -> selectedSources.isNotEmpty()
                    btn === kidsPinBtn -> MissaUiFactory.isKidsModeLocked()
                    else -> false
                }
                MissaUiFactory.stylePillSelection(btn, isSelected, isFocusedOverride = hasFocus)
            }
        }

        // Kids Parental PIN button (TRUST-01)
        kidsPinBtn?.isVisible = universeId == "kids"
        updateKidsPinButtonLabel()
        kidsPinBtn?.setOnClickListener {
            MissaUniverseDialogs.showKidsPinDialog(
                context = requireContext(),
                unlockOnly = false
            ) {
                updateKidsPinButtonLabel()
                renderScreen()
            }
        }

        // Multi-source filter BottomSheet button (HOME-08)
        sourceFilterBtn?.setOnClickListener {
            val sources = lastProjection?.availableSources.orEmpty()
            val counts = lastProjection?.sourceTitleCounts.orEmpty()
            val ctx = requireContext()
            MissaUniverseDialogs.showSourceFilterSheet(
                context = ctx,
                availableSources = sources,
                initiallySelected = selectedSources,
                // 4.9.8 : nombre de titres de chaque source dans cet univers ; une extension
                // réglée sur l'univers mais qui n'y a encore rien apporté est signalée.
                labelFor = { src ->
                    val n = counts[src]
                    when {
                        n == null -> src
                        n > 0 -> ctx.getString(R.string.universe_source_with_count, src, n)
                        // 4.9.8 : extension sans page d'accueil : rien à montrer dans un univers,
                        // elle ne sert qu'à la recherche (ce n'est pas un problème de chargement).
                        com.lagradost.cloudstream3.APIHolder.getApiFromNameNull(src)?.hasMainPage == false ->
                            ctx.getString(R.string.universe_source_search_only, src)
                        MissaExtensionGroups.resolveForApiName(src)?.contains(universeId) == true ->
                            ctx.getString(R.string.universe_source_no_content_yet, src)
                        else -> src
                    }
                }
            ) { chosenSet ->
                selectedSources = chosenSet
                renderScreen()
            }
        }

        toggleFilterBtn?.setOnClickListener {
            val panel = inlineFilterPanel ?: return@setOnClickListener
            panel.isVisible = !panel.isVisible
            syncVoiceSearchButtons()
            val showSourceFilter = MissaUiFactory.shouldShowSourceFilterPill(
                universeId,
                lastProjection?.availableSources?.size ?: 0
            )
            MissaUiFactory.configureSearchTogglePill(
                button = toggleFilterBtn!!,
                elongated = !showSourceFilter,
                label = resolveSearchBarToggleLabel(requireContext()),
                selected = panel.isVisible || currentSearchQuery.isNotBlank()
            )
            if (panel.isVisible) {
                renderRecentSearchChips()
                searchInput?.let { input ->
                    input.requestFocus()
                    if (!isTv) {
                        val imm = ctx.getSystemService(Activity.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            } else {
                hideKeyboard()
            }
        }

        // Direct 1-click TV & Mobile Voice Search (HOME-07 + Android 11–15 / Google TV `<queries>` support)
        topVoiceSearchBtn?.setOnClickListener {
            triggerVoiceOrTextSearch()
        }
        voiceSearchBtn?.setOnClickListener {
            triggerVoiceOrTextSearch()
        }
        syncVoiceSearchButtons()

        searchSubmitBtn?.setOnClickListener {
            typingDebounceJob?.cancel()
            submitInUniverseSearch(searchInput?.text?.toString().orEmpty(), hideIme = true, recordRecent = true)
        }
        searchInput?.setOnEditorActionListener { _, actionId, event ->
            val isEnter = actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (isEnter) {
                typingDebounceJob?.cancel()
                submitInUniverseSearch(searchInput?.text?.toString().orEmpty(), hideIme = true, recordRecent = true)
                true
            } else {
                false
            }
        }
        searchInput?.doAfterTextChanged { editable ->
            if (suppressSearchTextWatcher) return@doAfterTextChanged
            val raw = editable?.toString().orEmpty()
            val cleaned = MissaMusicProviders.sanitizeMusicQuery(raw)
            typingDebounceJob?.cancel()
            if (raw.isBlank()) {
                if (currentSearchQuery.isNotBlank()) {
                    searchJob?.cancel()
                    isOnlineSearchInFlight = false
                    currentSearchQuery = ""
                    searchOverrideEntries = null
                    searchProgressText?.isVisible = false
                    renderScreen()
                }
                return@doAfterTextChanged
            }
            if (cleaned.length < 2) return@doAfterTextChanged
            typingDebounceJob = viewLifecycleOwner.lifecycleScope.launch {
                kotlinx.coroutines.delay(520L)
                if (isAdded && cleaned != MissaMusicProviders.sanitizeMusicQuery(currentSearchQuery)) {
                    submitInUniverseSearch(raw, hideIme = false, recordRecent = false)
                }
            }
        }
        searchClearBtn?.setOnClickListener {
            onResetAllFilters()
        }
    }

    /**
     * Triggers Android TV / Google TV / Mobile Voice Recognition directly (`ACTION_RECOGNIZE_SPEECH`),
     * falling back gracefully to opening & focusing the inline text search box if no speech engine is installed.
     */
    fun triggerVoiceOrTextSearch(): Boolean {
        val ctx = context ?: return false
        val def = MissaUniverses.byId(universeId)
        val universeTitle = ctx.getString(def.titleRes)
        val intent = buildVoiceSearchIntent(
            universeId = universeId,
            musicPrompt = ctx.getString(R.string.universe_voice_search_music_prompt),
            genericPrompt = ctx.getString(R.string.universe_voice_search_prompt, universeTitle)
        )
        val launched = runCatching {
            if (intent.resolveActivity(ctx.packageManager) != null) {
                voiceRecognizerLauncher.launch(intent)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        if (launched) return true

        // Fallback on stripped emulators without Speech Services: open & focus text search immediately
        if (showContextualFilterBar) {
            Toast.makeText(ctx, R.string.universe_voice_search_unavailable, Toast.LENGTH_SHORT).show()
            inlineFilterPanel?.isVisible = true
            syncVoiceSearchButtons()
            renderRecentSearchChips()
            searchInput?.let { input ->
                input.requestFocus()
                if (!MissaUiFactory.isTvLayoutMode()) {
                    val imm = ctx.getSystemService(Activity.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                }
            }
            return true
        }
        return false
    }

    /**
     * Fast-path for 500ms progress ticks: updates ONLY `MusicDeck`'s seekbar/clock via `PAYLOAD_MUSIC_PROGRESS`
     * without rebuilding catalog projections, category pills, or touching `PlayerView` / TV focus.
     */
    private fun tryApplyMusicProgressOnlyUpdate(nextState: MusicPlaybackState): Boolean {
        // Podcast en cours : Musiques n'affiche pas sa progression (voir renderScreen).
        if (nextState.track?.itemKind == MusicItemKind.PODCAST) return false
        val adapter = screenAdapter ?: return false
        val currentItems = adapter.currentList
        if (currentItems.isEmpty()) return false
        val oldDeck = currentItems.firstOrNull() as? UniverseListItem.MusicDeck ?: return false
        val isFav = nextState.track?.id?.let { DirectMusicPlayerManager.isFavorite(it) } == true
        val newDeck = UniverseListItem.MusicDeck(musicState = nextState, isFavoriteTrack = isFav)
        if (!UniverseScreenAdapter.isProgressOnlyMusicChange(oldDeck, newDeck)) {
            return false
        }
        if (oldDeck == newDeck) return true
        val updated = ArrayList<UniverseListItem>(currentItems.size)
        updated.add(newDeck)
        for (i in 1 until currentItems.size) {
            updated.add(currentItems[i])
        }
        adapter.submitList(updated)
        return true
    }

    private fun syncVoiceSearchButtons() {
        val panelVisible = inlineFilterPanel?.isVisible == true
        val available = showContextualFilterBar
        topVoiceSearchBtn?.isVisible = available && !panelVisible
        voiceSearchBtn?.isVisible = available && panelVisible
    }

    private fun resolveSearchBarToggleLabel(ctx: android.content.Context): String {
        if (currentSearchQuery.isNotBlank()) return currentSearchQuery
        return if (universeId == "music") {
            ctx.getString(R.string.universe_music_search_bar_label)
        } else {
            ctx.getString(R.string.universe_search_bar_label)
        }
    }

    private fun updateKidsPinButtonLabel() {
        val btn = kidsPinBtn ?: return
        if (!btn.isVisible) return
        val locked = MissaUiFactory.isKidsModeLocked()
        btn.setText(
            if (locked) R.string.universe_kids_pin_locked_badge
            else R.string.universe_kids_set_pin
        )
        MissaUiFactory.stylePillSelection(btn, locked)
    }

    private fun renderRecentSearchChips() {
        val container = recentSearchesContainer ?: return
        val scroll = recentSearchesScroll ?: return
        val recents = viewModel.getRecentSearches()
        scroll.isVisible = recents.isNotEmpty()
        container.removeAllViews()
        if (recents.isEmpty()) return

        val ctx = requireContext()
        for (term in recents) {
            val chip = MissaUiFactory.createPillButton(
                context = ctx,
                label = term,
                selected = term.equals(currentSearchQuery, ignoreCase = true),
                marginEndDp = 6
            ) {
                suppressSearchTextWatcher = true
                searchInput?.setText(term)
                suppressSearchTextWatcher = false
                submitInUniverseSearch(term)
            }
            container.addView(chip)
        }
        val clearChip = MissaUiFactory.createPillButton(
            context = ctx,
            label = ctx.getString(R.string.universe_clear_recent_searches),
            selected = false,
            marginEndDp = 0
        ) {
            viewModel.clearRecentSearches()
            renderRecentSearchChips()
        }
        container.addView(clearChip)
    }

    private fun setupMasterRecycler() {
        val ctx = requireContext()
        val isTv = MissaUiFactory.isTvLayoutMode()

        // SwipeRefreshLayout on mobile/tablet; disabled on TV where Menu/Refresh button is used (HOME-13)
        swipeRefresh?.apply {
            isEnabled = !isTv
            setColorSchemeColors(ctx.colorFromAttribute(R.attr.missaAccentPrimary))
            setProgressBackgroundColorSchemeColor(ctx.colorFromAttribute(R.attr.missaSurfaceElevated))
            setOnChildScrollUpCallback { _, _ ->
                val rv = masterRecycler ?: return@setOnChildScrollUpCallback false
                if (rv.canScrollVertically(-1)) return@setOnChildScrollUpCallback true
                val firstChild = rv.getChildAt(0) ?: return@setOnChildScrollUpCallback false
                rv.getChildAdapterPosition(firstChild) > 0 || firstChild.top < rv.paddingTop
            }
            setOnRefreshListener {
                onRefreshCatalog()
            }
        }

        val adapter = UniverseScreenAdapter(callbacks = this)
        screenAdapter = adapter

        masterRecycler?.apply {
            layoutManager = MissaVerticalUniverseLayoutManager(ctx)
            // PERF : la liste occupe tout l'écran (match_parent), sa taille ne dépend pas du
            // contenu -> pas de re-mesure du parent à chaque mise à jour. Quelques rangées
            // gardées prêtes en cache : remonter/redescendre à la télécommande ne re-crée pas
            // les rails ni ne recharge leurs images.
            setHasFixedSize(true)
            setItemViewCacheSize(if (isTv) 4 else 3)
            // Gentle fade item animator respecting system animation settings (HOME-02, THEME-08)
            itemAnimator = if (MissaUiFactory.areAnimationsEnabled(ctx)) {
                DefaultItemAnimator().apply {
                    supportsChangeAnimations = false
                    addDuration = 160L
                    removeDuration = 120L
                    moveDuration = 160L
                }
            } else {
                null
            }
            this.adapter = adapter

            // Smooth Hero banner restoration + top shell sync
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                private var lastVerticalScrollDy: Int = 0
                private var isHeroSnapping: Boolean = false

                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy != 0 && !isHeroSnapping) {
                        lastVerticalScrollDy = dy
                    }
                    if (!isTv && dy != 0) {
                        (activity as? MainActivity)?.onMissaContentScrolled(
                            dy = dy,
                            atTop = !recyclerView.canScrollVertically(-1)
                        )
                    }
                }

                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    if (newState != RecyclerView.SCROLL_STATE_IDLE) {
                        if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                            isHeroSnapping = false
                        }
                        return
                    }
                    if (isHeroSnapping) {
                        isHeroSnapping = false
                        return
                    }
                    val heroHolder = recyclerView.findViewHolderForAdapterPosition(0)
                        as? UniverseScreenAdapter.HeroCarouselHolder ?: return
                    val heroView = heroHolder.itemView
                    val snapDy = MissaTvFocusHelper.computeHeroBannerSnapDy(
                        heroTop = heroView.top,
                        heroBottom = heroView.bottom,
                        viewportTop = recyclerView.paddingTop,
                        lastScrollDy = lastVerticalScrollDy,
                        canScrollFurtherDown = recyclerView.canScrollVertically(1)
                    )
                    if (snapDy != 0 && recyclerView.canScrollVertically(if (snapDy > 0) 1 else -1)) {
                        isHeroSnapping = true
                        lastVerticalScrollDy = 0
                        recyclerView.smoothScrollBy(0, snapDy)
                    }
                }
            })

            // TV remote MENU key refreshes catalog; CH+/CH- zaps live channels (HOME-13, FLOW-02)
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_MENU -> {
                            onRefreshCatalog()
                            return@setOnKeyListener true
                        }
                        KeyEvent.KEYCODE_CHANNEL_UP -> if (zapLiveChannel(+1)) return@setOnKeyListener true
                        KeyEvent.KEYCODE_CHANNEL_DOWN -> if (zapLiveChannel(-1)) return@setOnKeyListener true
                    }
                }
                false
            }
        }
    }

    /** DOC-LIVE-01: a card that is a live stream (type, live platform url or live wording). */
    private fun isLiveCard(card: SearchResponse): Boolean =
        MediaUniverseClassifier.isDocumentaryLiveCandidate(
            effectiveOrRawType = card.type,
            title = card.name,
            url = card.url
        ) || MediaUniverseClassifier.isLiveStreamSignal(
            effectiveOrRawType = card.type,
            title = card.name,
            url = card.url
        )

    /**
     * Channel zapping targets: every channel of Live TV / Sports, and — DOC-LIVE-01 — the live
     * row of the Documentaires & Live tab so the remote control behaves the same everywhere.
     */
    private fun liveZapTargets(): List<SearchResponse> {
        val rows = lastProjection?.rows ?: return emptyList()
        return when (universeId) {
            "live_tv", "sports" -> rows.flatMap { it.items }
            "documentaries" -> rows.filter { it.id == MissaCategory.DOCS_LIVE.id }.flatMap { it.items }
            else -> emptyList()
        }.distinctBy { it.url }
    }

    private fun zapLiveChannel(delta: Int): Boolean {
        val allChannels = liveZapTargets()
        if (allChannels.isEmpty()) return false
        val lastUrl = viewModel.getLastLiveChannelUrl()
        val currentIdx = allChannels.indexOfFirst { it.url == lastUrl }.let { if (it < 0) 0 else it }
        val next = allChannels[(currentIdx + delta).mod(allChannels.size)]
        viewModel.recordLastLiveChannel(next)
        activity?.loadSearchResult(next, START_ACTION_RESUME_LATEST)
        return true
    }

    /**
     * 4.9.5 : univers Sports — bouton « Programme des matchs » (heures, logos, en direct).
     * Son texte indique les matchs en cours quand il y en a.
     */
    private fun setupSportsScheduleEntry(view: View) {
        // 4.9.8 : l'ancien bouton « Programme des matchs » est remplacé par les deux onglets.
        view.findViewById<MaterialButton>(R.id.universe_sports_schedule_btn)?.isVisible = false
        val tabs = view.findViewById<LinearLayout>(R.id.universe_sports_mode_tabs) ?: return
        val isSports = universeId == "sports"
        tabs.isVisible = isSports
        if (!isSports) return
        val goLive = {
            if (!findNavController().popBackStack(R.id.navigation_universe_sports, false)) {
                runCatching { findNavController().navigate(R.id.navigation_universe_sports) }
            }
        }
        MissaSportsTabs.build(tabs, MissaSportsTabs.Tab.STREAMS, 0, onLive = { goLive() }, onStreams = {})
        viewLifecycleOwner.lifecycleScope.launch {
            val matches = runCatching { MissaSportsSchedule.load() }.getOrDefault(emptyList())
            val live = matches.count { it.state == MissaSportsSchedule.State.LIVE }
            if (live > 0 && isAdded) {
                MissaSportsTabs.build(tabs, MissaSportsTabs.Tab.STREAMS, live, onLive = { goLive() }, onStreams = {})
            }
        }
    }

    /** ANR-01: coalesces bursts of invalidations into a single projection. */
    private fun renderScreen() {
        renderHandler.removeCallbacks(renderRunnable)
        renderHandler.postDelayed(renderRunnable, RENDER_COALESCE_MS)
    }

    private fun renderScreenInternal() {
        val ctx = context ?: return
        val snapshot = viewModel.catalogSnapshot.value ?: UnifiedCatalogSnapshot()
        // PERF A3 : la projection (tri + regroupement de ~2000 entrées) tourne maintenant
        // hors du Main. Le numéro de génération évite qu'une projection lancée avant un
        // changement de filtre n'écrase la suivante, arrivée plus vite.
        val generation = ++projectionGeneration
        val isDefaultView = searchOverrideEntries == null && currentSearchQuery.isBlank() &&
            selectedCategoryKey.isNullOrBlank() && selectedSources.isEmpty() && !showAllRows
        // 4.9.5 (audit TV) : en revenant sur un univers, l'écran restait noir 4 à 7 s le temps
        // de recalculer les rangées (box 512 Mo). La dernière mise en page de cet univers est
        // affichée tout de suite, puis remplacée par la nouvelle dès qu'elle est prête.
        if ((screenAdapter?.itemCount ?: 0) == 0 && isDefaultView) {
            viewModel.cachedProjection(universeId)?.let { applyProjection(it) }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val projection = viewModel.projectUniverseAsync(
                universeId = universeId,
                snapshot = snapshot,
                overrideEntries = searchOverrideEntries,
                searchQuery = currentSearchQuery,
                selectedCategoryKey = selectedCategoryKey,
                selectedSources = selectedSources,
                showAllRows = showAllRows,
                localizedContext = ctx
            )
            // Une projection plus récente est déjà partie, ou la vue a été détruite :
            // ce résultat n'est plus le bon.
            if (generation != projectionGeneration || !isAdded) return@launch
            if (isDefaultView) viewModel.rememberProjection(universeId, projection)
            applyProjection(projection)
        }
    }

    /** PERF A3 : tout ce qui suit touche des vues, donc reste sur le Main. */
    private fun applyProjection(projection: UniverseScreenProjection) {
        val ctx = context ?: return
        lastProjection = projection

        // 1. Update sticky category pills via DiffUtil (hidden on Home; shown in Films & dedicated universes)
        stickyFilterBar?.isVisible = showContextualFilterBar
        if (showContextualFilterBar) {
            val cats = projection.availableCategories
            val pillItems = ArrayList<CategoryFilterPillUi>()
            if (cats.size > 1) {
                pillItems.add(
                    CategoryFilterPillUi(
                        key = null,
                        label = ctx.getString(R.string.universe_all_categories),
                        selected = selectedCategoryKey.isNullOrBlank()
                    )
                )
                val inlineCats = cats.take(MAX_INLINE_CATEGORY_PILLS)
                for (c in inlineCats) {
                    pillItems.add(
                        CategoryFilterPillUi(
                            key = c.key,
                            label = c.shortLabel,
                            selected = selectedCategoryKey == c.key
                        )
                    )
                }
                if (cats.size > MAX_INLINE_CATEGORY_PILLS) {
                    val overflowSelected = selectedCategoryKey != null && inlineCats.none { it.key == selectedCategoryKey }
                    pillItems.add(
                        CategoryFilterPillUi(
                            key = "__more__",
                            label = ctx.getString(R.string.universe_more_categories),
                            selected = overflowSelected,
                            isOverflowMore = true
                        )
                    )
                }
            }
            categoryPillAdapter?.submitList(pillItems)
            categoryPillsRecycler?.isVisible = pillItems.isNotEmpty()

            // 2. Update multi-source pill button (HOME-08): hide when <= 1 source (e.g. Musiques -> YouTube only)
            val sources = projection.availableSources
            val showSourceFilter = MissaUiFactory.shouldShowSourceFilterPill(universeId, sources.size)
            sourceFilterBtn?.isVisible = showSourceFilter
            if (showSourceFilter) {
                sourceFilterBtn?.text = when {
                    selectedSources.isEmpty() -> ctx.getString(R.string.universe_all_sources, sources.size)
                    selectedSources.size == 1 -> ctx.getString(R.string.universe_single_source, selectedSources.first())
                    else -> ctx.getString(R.string.universe_multi_selected_sources, selectedSources.size)
                }
                sourceFilterBtn?.let { MissaUiFactory.stylePillSelection(it, selectedSources.isNotEmpty()) }
            }

            searchClearBtn?.isVisible = currentSearchQuery.isNotBlank() ||
                !selectedCategoryKey.isNullOrBlank() ||
                selectedSources.isNotEmpty()
            toggleFilterBtn?.let {
                MissaUiFactory.configureSearchTogglePill(
                    button = it,
                    elongated = !showSourceFilter,
                    label = resolveSearchBarToggleLabel(ctx),
                    selected = inlineFilterPanel?.isVisible == true || currentSearchQuery.isNotBlank()
                )
            }
        } else {
            inlineFilterPanel?.isVisible = false
        }

        syncVoiceSearchButtons()

        // 3. Build modular RecyclerView list items (HOME-01, HOME-02, HOME-05, HOME-06, HOME-07)
        val items = ArrayList<UniverseListItem>()
        // Appareil léger : carrousel immobile et vignettes réduites, comme l'économiseur.
        val dataSaver = MissaUiFactory.isDataSaverActive(ctx) || MissaDeviceProfile.isLowRam(ctx)

        // PODCASTS-03 : le lecteur audio n'apparaît dans l'univers Podcasts que lorsqu'un podcast
        // est en cours. Il laisse alors voir les épisodes de l'émission ouverte, exactement comme
        // Musiques laisse voir les titres d'un album.
        val liveState = DirectMusicPlayerManager.currentState()
        val podcastActive = liveState.track?.itemKind == MusicItemKind.PODCAST
        val playingPodcast = universeId == "podcasts" && podcastActive
        // Un lecteur par univers : un podcast en cours n'apparaît pas dans Musiques (le lecteur
        // de Musiques reste vide) ; lancer un titre ici arrête le podcast et prend le lecteur.
        val musicState = if (universeId == "music" && podcastActive) MusicPlaybackState() else liveState
        if (universeId == "music" || playingPodcast) {
            // Musiques puts the Sophisticated Studio MP3 & Live Clip Player Console directly at position 0,
            // followed immediately by the interactive Playlist / Album Tracklist whenever opened.
            val isFav = musicState.track?.id?.let { DirectMusicPlayerManager.isFavorite(it) } == true
            items.add(UniverseListItem.MusicDeck(musicState = musicState, isFavoriteTrack = isFav))
            if (musicState.isLoadingCollection ||
                (musicState.isPlaylistExpanded && musicState.queueTracks.isNotEmpty())
            ) {
                items.add(UniverseListItem.MusicPlaylistQueue(musicState = musicState))
            }
        } else if (projection.heroSlides.isNotEmpty()) {
            items.add(
                UniverseListItem.HeroCarousel(
                    universeId = universeId,
                    slides = projection.heroSlides,
                    updatedAtMs = projection.updatedAtMs,
                    dataSaverActive = dataSaver
                )
            )
        } else if (currentSearchQuery.isBlank() && !projection.isLoading &&
            // AUDIT H9: on the home page the ribbon pill already names the universe, so this
            // banner was a ~70px block reading "Accueil" above a page that opens on the hub
            // row, which carries its own heading. It is dropped rather than shrunk: the
            // title was pure duplication, and the space goes back to the content.
            universeId != "home"
        ) {
            // Compact universe title ONLY when Hero is absent (HOME-01: never duplicate title below Hero)
            items.add(
                UniverseListItem.CompactBanner(
                    definition = projection.definition,
                    isKidsLocked = MissaUiFactory.isKidsModeLocked()
                )
            )
        }

        if (universeId == "radio") {
            val radioState = DirectRadioPlayerManager.state.value ?: RadioPlaybackState()
            val isFav = radioState.station?.id?.let { DirectRadioPlayerManager.isFavorite(it) } == true
            items.add(UniverseListItem.RadioDeck(radioState = radioState, isFavoriteStation = isFav))
        }

        if (projection.resumeItems.isNotEmpty() && currentSearchQuery.isBlank()) {
            items.add(
                UniverseListItem.ResumeRow(
                    universeId = universeId,
                    items = projection.resumeItems
                )
            )
        }

        if (projection.hubShortcuts.isNotEmpty() && currentSearchQuery.isBlank()) {
            items.add(UniverseListItem.HubShortcutsRow(items = projection.hubShortcuts))
        }

        when {
            (projection.isLoading || isOnlineSearchInFlight) && projection.rows.isEmpty() -> {
                items.add(
                    UniverseListItem.ShimmerLoading(
                        loadedProviders = projection.loadedProvidersCount,
                        totalProviders = projection.totalProvidersCount
                    )
                )
            }
            projection.rows.isNotEmpty() -> {
                val activeMusicKey = DirectMusicPlayerManager.activePlaybackSyncSignature()
                lastObservedMusicSyncSig = activeMusicKey
                if (currentSearchQuery.isNotBlank()) {
                    for (row in projection.rows) {
                        if (row.renderAsGridInSearch) {
                            items.add(UniverseListItem.SearchGrid(row, activePlaybackKey = activeMusicKey))
                        } else {
                            items.add(UniverseListItem.CategoryRow(row, activePlaybackKey = activeMusicKey))
                        }
                    }
                } else {
                    for (row in projection.rows) {
                        items.add(UniverseListItem.CategoryRow(row, activePlaybackKey = activeMusicKey))
                    }
                    if (projection.hiddenRowCount > 0) {
                        items.add(UniverseListItem.ShowMoreRows(projection.hiddenRowCount))
                    }
                }
            }
            projection.emptyReason != null -> {
                items.add(
                    UniverseListItem.EmptyOrError(
                        reason = projection.emptyReason,
                        definition = projection.definition
                    )
                )
            }
        }

        screenAdapter?.submitList(items) {
            restoreUniverseFocusIfNeeded(items)
        }
    }

    /** Restores last focused row when returning to a previously visited universe on TV (NAV-02). */
    private fun restoreUniverseFocusIfNeeded(items: List<UniverseListItem>) {
        if (didRestoreUniverseFocus) return
        val memory = focusMemoryByUniverse[universeId] ?: return
        val idx = items.indexOfFirst { it.itemId == memory.rowKey }
        if (idx < 0) return
        val rv = masterRecycler ?: return
        didRestoreUniverseFocus = true
        // Télé et émulateur : le curseur est le moyen de navigation, un simple survol suffit à
        // mériter un retour. Ailleurs (téléphone, tablette au doigt) on ne revient que sur un
        // élément réellement ouvert, pour ne pas imposer un cadre de focus après un passage.
        val remembersAnOpening = memory.itemPosition >= 0 || memory.itemUrl.isNotBlank()
        if (!remembersAnOpening && !MissaUiFactory.isTvLayoutMode()) return
        tryFocusRememberedRow(rv, idx, memory, attempt = 0)
    }

    /**
     * Replace le sélecteur sur la rangée retenue, et **vérifie** qu'il y est bien arrivé.
     *
     * C'est là que le correctif précédent échouait encore : on demandait le focus sans jamais
     * contrôler le résultat. Quand la carte n'était pas encore affichée — ce qui arrive à
     * chaque retour du lecteur, la liste étant redessinée — la demande tombait dans le vide,
     * rien n'était focalisé dans le contenu, et Android posait alors le sélecteur sur le
     * premier élément focalisable de l'écran : la première pastille du ruban, contre le logo.
     */
    private fun tryFocusRememberedRow(
        rv: RecyclerView,
        idx: Int,
        memory: UniverseFocusMemory,
        attempt: Int
    ) {
        val step = Runnable {
            if (rv.findViewHolderForAdapterPosition(idx) == null) {
                rv.scrollToPosition(idx)
            }
            rv.post {
                val rowView = rv.findViewHolderForAdapterPosition(idx)?.itemView
                if (rowView != null && !focusRememberedCard(rowView, memory)) {
                    // La carte exacte n'est pas (ou plus) affichée : on vise la rangée.
                    focusFirstInView(rowView)
                }
                if (rv.findFocus() == null) {
                    if (attempt < FOCUS_RESTORE_MAX_ATTEMPTS) {
                        tryFocusRememberedRow(rv, idx, memory, attempt + 1)
                    } else {
                        focusFirstContentRow(rv)
                    }
                }
            }
        }
        rv.postDelayed(step, if (attempt == 0) 0L else FOCUS_RESTORE_RETRY_MS)
    }

    /** Premier élément focalisable de [view] — une rangée n'est pas focalisable, ses cartes si. */
    private fun focusFirstInView(view: View): Boolean =
        (firstFocusableDescendant(view) ?: view).requestFocus()

    /** Repli ultime : n'importe quelle rangée vaut mieux que le haut de l'écran. */
    private fun focusFirstContentRow(rv: RecyclerView) {
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i) ?: continue
            if (focusFirstInView(child)) return
        }
        rv.requestFocus()
    }

    private fun firstFocusableDescendant(view: View): View? {
        if (view.isFocusable && view.isShown) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                firstFocusableDescendant(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /**
     * Replace le sélecteur sur la carte exacte qui avait été ouverte, et pas seulement sur
     * la rangée qui la contient. Renvoie `false` si cette rangée n'a pas de rail interne :
     * l'appelant se rabat alors sur la rangée entière.
     */
    private fun focusRememberedCard(rowView: View, memory: UniverseFocusMemory): Boolean {
        if (memory.itemPosition < 0) return false
        val childRv = rowView.findViewById<RecyclerView>(R.id.row_child_recycler)
            ?: rowView.findViewById<RecyclerView>(R.id.search_grid_recycler)
            ?: rowView.findViewById<RecyclerView>(R.id.resume_recycler)
            ?: rowView.findViewById<RecyclerView>(R.id.hub_shortcuts_recycler)
            ?: return false
        val count = childRv.adapter?.itemCount ?: return false
        if (count == 0) return false
        var pos = memory.itemPosition
        // Si la rangée a été réordonnée entre-temps, le rang ne veut plus rien dire :
        // on retrouve la carte par son url.
        if (memory.itemUrl.isNotBlank()) {
            val current = (childRv.adapter as? BaseAdapter<*, *>)?.immutableCurrentList
            val byUrl = current?.indexOfFirst { (it as? SearchResponse)?.url == memory.itemUrl } ?: -1
            if (byUrl >= 0) pos = byUrl
        }
        pos = pos.coerceIn(0, count - 1)
        if (childRv.findViewHolderForAdapterPosition(pos) == null) {
            childRv.scrollToPosition(pos)
        }
        val card = childRv.findViewHolderForAdapterPosition(pos)?.itemView
        if (card != null && card.requestFocus()) return true
        // Le rail n'a pas encore disposé la carte : on retente juste après le défilement.
        childRv.post {
            val vh = childRv.findViewHolderForAdapterPosition(pos)
            if (vh?.itemView?.requestFocus() != true) {
                focusFirstInView(childRv)
            }
        }
        return true
    }

    private fun submitInUniverseSearch(
        query: String,
        hideIme: Boolean = true,
        recordRecent: Boolean = true
    ) {
        if (hideIme) hideKeyboard()
        val sanitized = MissaMusicProviders.sanitizeMusicQuery(query)
        val trimmed = sanitized.ifBlank { query.trim() }
        if (trimmed.isBlank()) {
            onResetAllFilters()
            return
        }
        currentSearchQuery = trimmed
        if (recordRecent) {
            viewModel.recordRecentSearch(trimmed)
            renderRecentSearchChips()
        }

        // First render immediate local matches across already-loaded catalog (or shimmer while YouTube search runs)
        searchOverrideEntries = null
        isOnlineSearchInFlight = true
        renderScreen()

        // Also query YouTube Audio / music servers, online radio directories & active background extensions progressively
        searchJob?.cancel()
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            isOnlineSearchInFlight = true
            loadingBar?.isVisible = true
            searchProgressText?.isVisible = true
            if (universeId == "music") {
                searchProgressText?.text = getString(R.string.missa_searching_music_youtube, trimmed)
            } else if (universeId == "kids") {
                searchProgressText?.text = getString(R.string.missa_searching_kids_youtube, trimmed)
            } else if (universeId == "documentaries") {
                searchProgressText?.text = getString(R.string.missa_searching_docs_youtube, trimmed)
            }
            try {
                val results = coroutineScope {
                    val radioJob = if (universeId == "radio" || universeId == "home") {
                        async { DirectRadioPlayerManager.searchStationsOnline(trimmed) }
                    } else {
                        null
                    }
                    val musicJob = if (universeId == "music" || universeId == "home") {
                        async { DirectMusicPlayerManager.searchTracksOnline(trimmed) }
                    } else {
                        null
                    }
                    val kidsJob = if (universeId == "kids") {
                        async { DirectKidsPlayerManager.searchVideosOnline(trimmed) }
                    } else {
                        null
                    }
                    val docsJob = if (universeId == "documentaries") {
                        async { DirectDocsPlayerManager.searchVideosOnline(trimmed) }
                    } else {
                        null
                    }
                    val podcastJob = if (universeId == "podcasts" || universeId == "home") {
                        async { DirectPodcastPlayerManager.searchShowsOnline(trimmed) }
                    } else {
                        null
                    }
                    val pluginResults = if (universeId == "music" || universeId == "radio" ||
                        universeId == "kids" || universeId == "podcasts" || universeId == "documentaries"
                    ) {
                        emptyList()
                    } else {
                        viewModel.searchUnified(trimmed) { done, total ->
                            view?.post {
                                if (isAdded) {
                                    searchProgressText?.isVisible = true
                                    searchProgressText?.text = getString(
                                        R.string.missa_searching_sources_progress,
                                        done,
                                        total
                                    )
                                }
                            }
                        }
                    }
                    radioJob?.await()
                    musicJob?.await()
                    kidsJob?.await()
                    docsJob?.await()
                    podcastJob?.await()
                    pluginResults
                }
                isOnlineSearchInFlight = false
                if (isAdded) {
                    if (results.isNotEmpty()) {
                        searchOverrideEntries = results
                    }
                    renderScreen()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                isOnlineSearchInFlight = false
                if (isAdded) renderScreen()
            } finally {
                isOnlineSearchInFlight = false
                if (isAdded) {
                    loadingBar?.isVisible = viewModel.catalogSnapshot.value?.isLoading == true
                    searchProgressText?.isVisible = false
                }
            }
        }
    }

    // --- UniverseScreenAdapter.Callbacks ---

    override fun onHeroPrimaryAction(slide: HeroBannerSlide) {
        val item = slide.card
        // NAV-02 : on retient la position pour revenir sur l'élément choisi au retour.
        focusMemoryByUniverse[universeId] = UniverseFocusMemory(rowKey = "hero_$universeId")
        if (item is DirectRadioSearchResponse) {
            DirectRadioPlayerManager.playDirectResponse(requireContext(), item)
            return
        }
        if (item is DirectMusicSearchResponse) {
            DirectMusicPlayerManager.playDirectResponse(requireContext(), item, collectVisibleMusicQueue(item))
            return
        }
        if (item is DirectPodcastSearchResponse) {
            openPodcastCard(item)
            return
        }
        // KIDS-02: Kids hero titles play as videos in the standard player.
        if (item is DirectKidsSearchResponse) {
            activity?.let { DirectKidsPlayerManager.playDirectResponse(it, item, collectVisibleVideoQueue(item)) }
            return
        }
        val preferred = viewModel.resolvePreferredCard(item, slide.allSources)
        if (universeId == "live_tv" || universeId == "sports" || isLiveCard(preferred)) {
            viewModel.recordLastLiveChannel(preferred)
        }
        activity?.loadSearchResult(preferred, START_ACTION_RESUME_LATEST)
    }

    /** 1-tap details screen using remembered preferred source (HOME-12). */
    override fun onHeroDetailsAction(slide: HeroBannerSlide) {
        val item = slide.card
        // NAV-02 : idem, l'écran doit se rouvrir sur la vignette choisie.
        focusMemoryByUniverse[universeId] = UniverseFocusMemory(rowKey = "hero_$universeId")
        if (item is DirectRadioSearchResponse) {
            DirectRadioPlayerManager.playDirectResponse(requireContext(), item)
            return
        }
        if (item is DirectMusicSearchResponse) {
            DirectMusicPlayerManager.playDirectResponse(requireContext(), item, collectVisibleMusicQueue(item))
            return
        }
        if (item is DirectPodcastSearchResponse) {
            openPodcastCard(item)
            return
        }
        if (item is DirectKidsSearchResponse) {
            activity?.let { DirectKidsPlayerManager.playDirectResponse(it, item, collectVisibleVideoQueue(item)) }
            return
        }
        val preferred = viewModel.resolvePreferredCard(item, slide.allSources)
        activity?.loadSearchResult(preferred)
    }

    override fun onNavigateUniverse(definition: UniverseDefinition) {
        (activity as? MainActivity)?.navigateToUniverseWithParentalGuard(definition) ?: run {
            if (findNavController().currentDestination?.id == definition.destinationId) return
            val options = NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setRestoreState(true)
                .setPopUpTo(R.id.navigation_home, inclusive = false, saveState = true)
                .build()
            runCatching {
                findNavController().navigate(definition.destinationId, null, options)
            }.onFailure { logError(it) }
        }
    }

    /**
     * PODCASTS-01 : ouvrir une émission déplie ses épisodes dans le lecteur ; ouvrir un épisode
     * le joue. C'est le même geste depuis une vignette ou depuis le bandeau du haut.
     */
    private fun openPodcastCard(card: DirectPodcastSearchResponse) {
        val ctx = context ?: return
        if (!card.isShow) {
            DirectPodcastPlayerManager.playEpisode(ctx, card.toEpisode())
            return
        }
        val showId = DirectPodcastPlayerManager.showIdFromScheme(card.url)
        val known = showId?.let { id ->
            DirectPodcastPlayerManager.snapshotShows().firstOrNull { it.id == id }
        }
        if (known != null) {
            DirectPodcastPlayerManager.playShow(ctx, known)
            return
        }
        // L'émission a quitté la mémoire : on la retrouve avant de l'ouvrir.
        viewLifecycleOwner.lifecycleScope.launch {
            // Réseau coupé ou réponse illisible : rien ne se passe, mais pas de plantage.
            val found = runCatching { showId?.let { DirectPodcastPlayerManager.findShow(it) } }.getOrNull()
            val liveCtx = context
            if (found != null && isAdded && liveCtx != null) {
                DirectPodcastPlayerManager.playShow(liveCtx, found)
            }
        }
    }

    override fun onCardClick(callback: SearchClickCallback) {
        if (callback.action == SEARCH_ACTION_FOCUSED) return
        val card = callback.card

        if (card is DirectRadioSearchResponse) {
            DirectRadioPlayerManager.playDirectResponse(requireContext(), card)
            return
        }

        if (card is DirectPodcastSearchResponse) {
            openPodcastCard(card)
            return
        }

        if (card is DirectKidsSearchResponse) {
            activity?.let { DirectKidsPlayerManager.playDirectResponse(it, card, collectVisibleVideoQueue(card)) }
            return
        }

        if (card is DirectMusicSearchResponse) {
            if (callback.action == SEARCH_ACTION_SHOW_METADATA) {
                val act = activity ?: return
                MissaUniverseDialogs.showMusicCatalogCardContextMenu(
                    activity = act,
                    card = card,
                    onPlayNow = {
                        DirectMusicPlayerManager.playDirectResponse(
                            requireContext(),
                            card,
                            collectVisibleMusicQueue(card)
                        )
                        if (universeId == "music") {
                            masterRecycler?.post { masterRecycler?.smoothScrollToPosition(0) }
                        }
                    },
                    onPlayNext = {
                        DirectMusicPlayerManager.playDirectResponseNext(requireContext(), card)
                    },
                    onAddToQueue = {
                        DirectMusicPlayerManager.appendDirectResponseToQueue(requireContext(), card)
                    },
                    onToggleFavorite = {
                        val trackKey = card.trackId.ifBlank { "music_${card.url.hashCode()}" }
                        val nowFav = DirectMusicPlayerManager.toggleFavorite(trackKey)
                        Toast.makeText(
                            requireContext(),
                            if (nowFav) R.string.universe_radio_favorite_toggle else R.string.universe_favorite_removed,
                            Toast.LENGTH_SHORT
                        ).show()
                        renderScreen()
                    },
                    onSearchArtist = { artistName ->
                        if (showContextualFilterBar) {
                            inlineFilterPanel?.isVisible = true
                            suppressSearchTextWatcher = true
                            searchInput?.setText(artistName)
                            suppressSearchTextWatcher = false
                            submitInUniverseSearch(artistName)
                        }
                    }
                )
            } else {
                DirectMusicPlayerManager.playDirectResponse(requireContext(), card, collectVisibleMusicQueue(card))
                if (universeId == "music") {
                    masterRecycler?.post {
                        masterRecycler?.smoothScrollToPosition(0)
                    }
                }
            }
            return
        }

        if (callback.action == SEARCH_ACTION_SHOW_METADATA) {
            // Long-press on Live TV / Sports / Documentaires & Live toggles Favorite channel (FLOW-02)
            if (universeId == "live_tv" || universeId == "sports" || isLiveCard(card)) {
                val nowFav = viewModel.toggleFavoriteLiveChannel(card.url)
                Toast.makeText(
                    requireContext(),
                    if (nowFav) R.string.universe_radio_favorite_toggle else R.string.universe_favorite_removed,
                    Toast.LENGTH_SHORT
                ).show()
                renderScreen()
                return
            }

            // Long-press on multi-source VOD card lets user pick & remember preferred source (HOME-12)
            val alternates = viewModel.getAlternateSourcesFor(card)
            if (alternates.size > 1) {
                MissaUniverseDialogs.showPreferredSourceChooser(
                    context = requireContext(),
                    primary = card,
                    sources = alternates
                ) { chosen, directPlay ->
                    viewModel.rememberPreferredSource(chosen)
                    if (directPlay) {
                        activity?.loadSearchResult(chosen, START_ACTION_RESUME_LATEST)
                    } else {
                        activity?.loadSearchResult(chosen)
                    }
                }
                return
            }
            SearchHelper.handleSearchClickCallback(callback)
            return
        }

        val def = MissaUniverses.byId(universeId)
        val preferred = viewModel.resolvePreferredCard(card)
        if (callback.action == SEARCH_ACTION_LOAD &&
            (def.directPlayOnClick || isLiveCard(card)) &&
            card !is DataStoreHelper.ResumeWatchingResult
        ) {
            if (universeId == "live_tv" || universeId == "sports" || isLiveCard(card)) {
                viewModel.recordLastLiveChannel(preferred)
            }
            activity?.loadSearchResult(preferred, START_ACTION_RESUME_LATEST)
            return
        }

        if (preferred !== card) {
            activity?.loadSearchResult(preferred)
        } else {
            SearchHelper.handleSearchClickCallback(callback)
        }
    }

    /** Single-item Resume removal on long-press with Undo Snackbar (HOME-11). */
    override fun onResumeSingleRemove(item: DataStoreHelper.ResumeWatchingResult) {
        val saved = viewModel.removeSingleResumeItem(item)
        val rootView = view ?: return
        val snackbar = Snackbar.make(rootView, R.string.universe_resume_removed, Snackbar.LENGTH_LONG)
        if (saved != null) {
            snackbar.setAction(R.string.universe_resume_undo) {
                viewModel.restoreResumeItem(saved)
            }
        }
        snackbar.show()
    }

    override fun onClearAllResume(items: List<DataStoreHelper.ResumeWatchingResult>) {
        val ctx = context ?: return
        AlertDialog.Builder(ctx)
            .setTitle(R.string.universe_resume_clear_all)
            .setMessage(R.string.universe_resume_clear_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                viewModel.clearResumeItems(items)
            }
            .show()
            .setDefaultFocus()
    }

    override fun onRowSeeAll(row: UniverseCategoryRow) {
        val act = activity ?: return
        MissaUniverseDialogs.showSeeAllGridSheet(act, row) { cb ->
            onCardClick(cb)
        }
    }

    override fun onExpandHiddenRows() {
        showAllRows = true
        renderScreen()
    }

    override fun onOpenOnboardingOrExtensions() {
        val ctx = context ?: return
        if (!MissaUiFactory.hasCompletedMissaOnboarding()) {
            MissaUniverseDialogs.showOnboardingWizard(
                context = ctx,
                // 4.9.8 : les extensions sont imposées par la configuration (écrans verrouillés) :
                // le bouton de la 3e étape ouvre « Aide et contact » (e-mail).
                onOpenExtensions = { activity?.let { com.lagradost.cloudstream3.ui.activation.MissaSupport.show(it) } },
                onFinished = { renderScreen() }
            )
        } else {
            navigateToExtensionsScreen()
        }
    }

    private fun navigateToExtensionsScreen() {
        runCatching {
            findNavController().navigate(R.id.navigation_settings_extensions)
        }.onFailure { logError(it) }
    }

    override fun onRefreshCatalog() {
        if (currentSearchQuery.isNotBlank()) {
            submitInUniverseSearch(currentSearchQuery)
            swipeRefresh?.isRefreshing = false
        } else {
            if (universeId == "music" || universeId == "home") {
                DirectMusicPlayerManager.forceRefreshCatalog()
            }
            if (universeId == "kids") {
                DirectKidsPlayerManager.forceRefreshCatalog()
            }
            if (universeId == "documentaries") {
                DirectDocsPlayerManager.forceRefreshCatalog()
            }
            // DATA-01 : radios et podcasts ne sont plus rechargés par ensureCatalogLoaded :
            // seulement quand on actualise leur propre univers (ou l'accueil).
            if (universeId == "radio" || universeId == "home") {
                lifecycleScope.launch {
                    runCatching { DirectRadioPlayerManager.refreshRemotePresetsIfNeeded(force = true) }
                }
            }
            if (universeId == "podcasts" || universeId == "home") {
                lifecycleScope.launch {
                    runCatching { DirectPodcastPlayerManager.refreshRemotePresetsIfNeeded(force = true) }
                }
            }
            viewModel.ensureCatalogLoaded(forceReload = true)
            if (universeId == "music") {
                swipeRefresh?.postDelayed({ swipeRefresh?.isRefreshing = false }, 900L)
            }
        }
    }

    override fun onResetAllFilters() {
        searchJob?.cancel()
        typingDebounceJob?.cancel()
        isOnlineSearchInFlight = false
        currentSearchQuery = ""
        searchOverrideEntries = null
        selectedCategoryKey = null
        selectedSources = emptySet()
        showAllRows = false
        suppressSearchTextWatcher = true
        searchInput?.setText("")
        suppressSearchTextWatcher = false
        searchProgressText?.isVisible = false
        hideKeyboard()
        renderScreen()
    }

    override fun onRadioTogglePlayPause() {
        DirectRadioPlayerManager.togglePlayPause(requireContext())
    }

    override fun onRadioPrevStation() {
        DirectRadioPlayerManager.previousStation(requireContext())
    }

    override fun onRadioNextStation() {
        DirectRadioPlayerManager.nextStation(requireContext())
    }

    override fun onRadioStop() {
        DirectRadioPlayerManager.stop()
    }

    override fun onRadioToggleFavorite() {
        val st = DirectRadioPlayerManager.state.value?.station ?: return
        DirectRadioPlayerManager.toggleFavorite(st.id)
        renderScreen()
    }

    override fun onRadioCycleSleepTimer() {
        val ctx = requireContext()
        val options = arrayOf(
            ctx.getString(R.string.universe_radio_sleep_off),
            ctx.getString(R.string.universe_radio_sleep_15),
            ctx.getString(R.string.universe_radio_sleep_30),
            ctx.getString(R.string.universe_radio_sleep_60)
        )
        val minutes = intArrayOf(0, 15, 30, 60)
        AlertDialog.Builder(ctx)
            .setTitle(R.string.universe_radio_sleep_timer)
            .setItems(options) { _, which ->
                val mins = minutes.getOrElse(which) { 0 }
                DirectRadioPlayerManager.scheduleSleepTimer(mins)
                if (mins > 0) {
                    Toast.makeText(
                        ctx,
                        ctx.getString(R.string.universe_radio_sleep_set, mins),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
            .setDefaultFocus()
    }

    override fun onRadioOpenCustomStreamDialog() {
        MissaUniverseDialogs.showCustomRadioStreamDialog(requireContext()) {
            renderScreen()
        }
    }

    /**
     * Enfants, Docs & Live : les vidéos à enchaîner après [selected]. D'abord la rangée qui
     * contient la vignette, puis toutes les autres vidéos affichées dans l'univers.
     */
    private fun collectVisibleVideoQueue(selected: DirectKidsSearchResponse): List<DirectKidsSearchResponse> {
        val rows = screenAdapter?.currentList.orEmpty().map { item ->
            when (item) {
                is UniverseListItem.CategoryRow -> item.row.items.filterIsInstance<DirectKidsSearchResponse>()
                is UniverseListItem.SearchGrid -> item.row.items.filterIsInstance<DirectKidsSearchResponse>()
                else -> emptyList()
            }
        }
        val ownRow = rows.firstOrNull { row -> row.any { it.url == selected.url } }.orEmpty()
        return (ownRow + rows.flatten()).distinctBy { it.url }
    }

    private fun collectVisibleMusicQueue(selected: DirectMusicSearchResponse): List<DirectMusicSearchResponse> {
        val selectedIsCollection = selected.itemKind == MusicItemKind.PLAYLIST ||
            selected.itemKind == MusicItemKind.ALBUM ||
            MissaMusicProviders.isYouTubePlaylistOrAlbumScheme(selected.url)
        if (selectedIsCollection) return listOf(selected)

        fun isPlayableSingle(card: DirectMusicSearchResponse): Boolean {
            return card.itemKind != MusicItemKind.PLAYLIST &&
                card.itemKind != MusicItemKind.ALBUM &&
                !MissaMusicProviders.isYouTubePlaylistOrAlbumScheme(card.url)
        }

        val adapterItems = screenAdapter?.currentList.orEmpty()
        for (item in adapterItems) {
            val rowItems = when (item) {
                is UniverseListItem.CategoryRow -> item.row.items
                is UniverseListItem.SearchGrid -> item.row.items
                else -> emptyList()
            }
            val musicRow = rowItems.filterIsInstance<DirectMusicSearchResponse>().filter(::isPlayableSingle)
            if (musicRow.any { it.url == selected.url }) {
                return musicRow
            }
        }
        return adapterItems.flatMap { item ->
            when (item) {
                is UniverseListItem.CategoryRow -> item.row.items.filterIsInstance<DirectMusicSearchResponse>()
                is UniverseListItem.SearchGrid -> item.row.items.filterIsInstance<DirectMusicSearchResponse>()
                else -> emptyList()
            }
        }.filter(::isPlayableSingle).distinctBy { it.url }
    }

    override fun onMusicTogglePlayPause() {
        DirectMusicPlayerManager.togglePlayPause(requireContext())
    }

    override fun onMusicPrevTrack() {
        DirectMusicPlayerManager.previousTrack(requireContext())
    }

    override fun onMusicNextTrack() {
        DirectMusicPlayerManager.nextTrack(requireContext())
    }

    override fun onMusicStop() {
        DirectMusicPlayerManager.stop()
    }

    override fun onMusicToggleShuffle() {
        val enabled = DirectMusicPlayerManager.toggleShuffle()
        Toast.makeText(
            requireContext(),
            if (enabled) R.string.universe_music_shuffle_on else R.string.universe_music_shuffle_off,
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onMusicCycleRepeat() {
        val mode = DirectMusicPlayerManager.cycleRepeatMode()
        val msgRes = when (mode) {
            MusicRepeatMode.OFF -> R.string.universe_music_repeat_off
            MusicRepeatMode.ALL -> R.string.universe_music_repeat_all
            MusicRepeatMode.ONE -> R.string.universe_music_repeat_one
        }
        Toast.makeText(requireContext(), msgRes, Toast.LENGTH_SHORT).show()
    }

    override fun onMusicSeekTo(positionMs: Long) {
        DirectMusicPlayerManager.seekTo(positionMs)
    }

    override fun onMusicToggleFavorite() {
        val tr = DirectMusicPlayerManager.currentState().track ?: return
        DirectMusicPlayerManager.toggleFavorite(tr.id)
        renderScreen()
    }

    override fun onMusicCycleSleepTimer() {
        val ctx = requireContext()
        val options = arrayOf(
            ctx.getString(R.string.universe_radio_sleep_off),
            ctx.getString(R.string.universe_radio_sleep_15),
            ctx.getString(R.string.universe_radio_sleep_30),
            ctx.getString(R.string.universe_radio_sleep_60)
        )
        val minutes = intArrayOf(0, 15, 30, 60)
        AlertDialog.Builder(ctx)
            .setTitle(R.string.universe_radio_sleep_timer)
            .setItems(options) { _, which ->
                val mins = minutes.getOrElse(which) { 0 }
                DirectMusicPlayerManager.scheduleSleepTimer(mins)
                if (mins > 0) {
                    Toast.makeText(
                        ctx,
                        ctx.getString(R.string.universe_radio_sleep_set, mins),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
            .setDefaultFocus()
    }

    override fun onMusicOpenServerDialog() {
        MissaUniverseDialogs.showMusicStyleOnboardingDialog(
            context = requireContext(),
            isInitialOnboarding = false
        ) {
            renderScreen()
        }
    }

    override fun onMusicToggleVideoClipMode() {
        onMusicSetVideoClipMode(!DirectMusicPlayerManager.currentState().videoClipModeEnabled)
    }

    override fun onMusicSetVideoClipMode(enabled: Boolean) {
        val ctx = requireContext()
        DirectMusicPlayerManager.setVideoClipMode(ctx, enabled)
        renderScreen()
        Toast.makeText(
            ctx,
            if (enabled) R.string.universe_music_mode_clip_toast else R.string.universe_music_mode_mp3_toast,
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onMusicTogglePlaylistDrawer() {
        DirectMusicPlayerManager.togglePlaylistExpanded()
        renderScreen()
    }

    override fun onMusicSelectQueueTrack(index: Int) {
        DirectMusicPlayerManager.playQueueIndex(requireContext(), index)
        masterRecycler?.post {
            masterRecycler?.smoothScrollToPosition(0)
        }
    }

    override fun onMusicMoveQueueTrack(fromIndex: Int, toIndex: Int) {
        DirectMusicPlayerManager.moveQueueTrack(fromIndex, toIndex)
    }

    override fun onMusicOpenQueueTrackMenu(
        index: Int,
        track: MusicTrackPreset,
        activeIndex: Int,
        queueSize: Int
    ) {
        val act = activity ?: return
        val isFav = DirectMusicPlayerManager.isFavorite(track.id)
        MissaUniverseDialogs.showMusicQueueTrackContextMenu(
            activity = act,
            index = index,
            track = track,
            activeIndex = activeIndex,
            queueSize = queueSize,
            isFavorite = isFav,
            onPlayNow = { idx ->
                onMusicSelectQueueTrack(idx)
            },
            onPlayNext = { preset ->
                DirectMusicPlayerManager.playTrackNext(requireContext(), preset)
            },
            onMoveTrack = { fromIdx, toIdx ->
                DirectMusicPlayerManager.moveQueueTrack(fromIdx, toIdx)
            },
            onToggleFavorite = { trackId ->
                val nowFav = DirectMusicPlayerManager.toggleFavorite(trackId)
                Toast.makeText(
                    requireContext(),
                    if (nowFav) R.string.universe_radio_favorite_toggle else R.string.universe_favorite_removed,
                    Toast.LENGTH_SHORT
                ).show()
                renderScreen()
            },
            onSearchArtist = { artistName ->
                if (showContextualFilterBar) {
                    inlineFilterPanel?.isVisible = true
                    suppressSearchTextWatcher = true
                    searchInput?.setText(artistName)
                    suppressSearchTextWatcher = false
                    submitInUniverseSearch(artistName)
                }
            },
            onRemoveFromQueue = { removeIdx ->
                DirectMusicPlayerManager.removeQueueTrackAt(requireContext(), removeIdx)
            }
        )
    }

    override fun onMusicClearUpcomingQueue() {
        if (DirectMusicPlayerManager.clearUpcomingQueue()) {
            Toast.makeText(
                requireContext(),
                R.string.universe_music_queue_cleared_toast,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onMusicOpenFullscreenClip() {
        val act = activity ?: return
        MissaUniverseDialogs.showFullscreenMusicClipDialog(activity = act) {
            renderScreen()
        }
    }

    override fun onContentItemFocused(rowKey: String) {
        val previous = focusMemoryByUniverse[universeId]
        // Une carte qui n'a fait que recevoir le focus ne doit pas effacer la position
        // précise retenue au moment du clic sur la même rangée.
        if (previous != null && previous.rowKey == rowKey) return
        focusMemoryByUniverse[universeId] = UniverseFocusMemory(rowKey = rowKey)
    }

    override fun onContentItemActivated(rowKey: String, itemUrl: String, itemPosition: Int) {
        focusMemoryByUniverse[universeId] = UniverseFocusMemory(
            rowKey = rowKey,
            itemUrl = itemUrl,
            itemPosition = itemPosition
        )
    }

    /** Moves TV D-pad focus into the contextual filter strip (in dedicated universes) or primary content (NAV-02). */
    fun requestPrimaryContentFocus(sourceView: View? = null): Boolean {
        val rv = masterRecycler ?: return false
        if (sourceView != null) {
            if (showContextualFilterBar && stickyFilterBar?.isVisible == true) {
                MissaTvFocusHelper.findAdjacentFocusableInContainer(
                    container = stickyFilterBar!!,
                    sourceView = sourceView,
                    direction = View.FOCUS_DOWN
                )?.let { if (it.requestFocus()) return true }
            }
            if (rv.isShown) {
                MissaTvFocusHelper.findAdjacentFocusableInContainer(
                    container = rv,
                    sourceView = sourceView,
                    direction = View.FOCUS_DOWN
                )?.let { if (it.requestFocus()) return true }
            }
        }
        val remembered = focusMemoryByUniverse[universeId]
        if (remembered != null) {
            val adapterItems = screenAdapter?.currentList.orEmpty()
            val idx = adapterItems.indexOfFirst { it.itemId == remembered.rowKey }
            if (idx >= 0) {
                val vh = rv.findViewHolderForAdapterPosition(idx)
                if (vh?.itemView?.requestFocus() == true) return true
            }
        }
        if (showContextualFilterBar && stickyFilterBar?.isVisible == true) {
            val pillsRv = categoryPillsRecycler
            if (pillsRv != null) {
                for (i in 0 until pillsRv.childCount) {
                    if (pillsRv.getChildAt(i)?.requestFocus() == true) return true
                }
            }
            if (sourceFilterBtn?.isVisible == true && sourceFilterBtn?.requestFocus() == true) return true
            if (toggleFilterBtn?.isVisible == true && toggleFilterBtn?.requestFocus() == true) return true
        }
        for (i in 0 until rv.childCount) {
            if (rv.getChildAt(i)?.requestFocus() == true) return true
        }
        return rv.requestFocus()
    }
}
