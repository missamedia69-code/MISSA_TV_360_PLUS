package com.lagradost.cloudstream3.ui.universe

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ui.quicksearch.QuickSearchFragment
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.universe.MissaSportsSchedule.Match
import com.lagradost.cloudstream3.ui.universe.MissaSportsSchedule.Sport
import com.lagradost.cloudstream3.ui.universe.MissaSportsSchedule.State
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 4.9.5 : univers Sports = programme des matchs.
 *
 * En haut, « Toutes les diffusions » (les rangées de vidéos des extensions) et Actualiser ;
 * puis le choix du sport et de l'état en petites pastilles ; un carrousel « À la une » de cartes
 * moyennes qui défile tout seul ; puis les matchs jour par jour.
 *
 * Chaque match est relié à ses diffusions (extensions Sports et TV Direct, voir
 * [MediaUniverseViewModel.matchSportsStreams]) : « ▶ Regarder » lance directement la meilleure,
 * même avant le coup d'envoi (page d'attente de la source) ; un appui long propose les autres.
 */
class SportsScheduleFragment : Fragment() {

    private enum class Filter { ALL, LIVE, UPCOMING, WITH_LINK, FINISHED }

    private sealed class Row {
        data class Featured(val matches: List<Match>) : Row()
        data class Header(val text: String) : Row()
        data class Item(val match: Match) : Row()
    }

    private val viewModel: MediaUniverseViewModel by activityViewModels()

    private var all: List<Match> = emptyList()
    private var streams: Map<String, MediaUniverseViewModel.SportsStreamMatch> = emptyMap()
    private var selectedSport: Sport? = null
    private var selectedFilter = Filter.ALL
    private var tvMode = false
    private var loadJob: Job? = null
    private var linkJob: Job? = null
    private var lastIndexedEntries: Any? = null

    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var statusView: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var tabs: LinearLayout
    private lateinit var filters: LinearLayout
    private lateinit var headerRow: View
    private var modeTabs: LinearLayout? = null

    /** 4.9.8 : onglets « Matchs en direct » / « Toutes les diffusions » (MissaSportsTabs). */
    private fun buildModeTabs() {
        val box = modeTabs ?: return
        MissaSportsTabs.build(
            box,
            MissaSportsTabs.Tab.LIVE,
            liveCount = all.count { it.state == State.LIVE },
            onLive = {},
            onStreams = { runCatching { findNavController().navigate(R.id.navigation_sports_streams) } },
        )
    }
    private lateinit var filtersScroll: View
    private lateinit var grid: GridLayoutManager
    private val adapter = ScheduleAdapter()

    private val tickHandler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (adapter.itemCount > 0) adapter.notifyItemRangeChanged(0, adapter.itemCount)
            tickHandler.postDelayed(this, 30_000L)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_sports_schedule, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tvMode = isLayout(TV or EMULATOR)
        swipe = view.findViewById(R.id.sports_swipe_refresh)
        statusView = view.findViewById(R.id.sports_status)
        recycler = view.findViewById(R.id.sports_recycler)
        tabs = view.findViewById(R.id.sports_tabs)
        filters = view.findViewById(R.id.sports_filters)
        headerRow = view.findViewById(R.id.sports_header_row)
        filtersScroll = view.findViewById(R.id.sports_filters_scroll)

        // Une colonne sur téléphone en hauteur ; deux (ou trois) sur écran large ou à l'horizontale.
        // Le carrousel « À la une » et les titres de jour prennent toute la largeur.
        grid = GridLayoutManager(requireContext(), columns())
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if (adapter.isFullWidth(position)) grid.spanCount else 1
        }
        recycler.layoutManager = grid
        recycler.itemAnimator = null
        recycler.adapter = adapter

        swipe.isEnabled = !tvMode
        // Actualiser : programme ET liens (extensions de sport et de TV relues tout de suite).
        swipe.setOnRefreshListener { refreshAll() }
        view.findViewById<View>(R.id.sports_refresh_btn).setOnClickListener { refreshAll() }
        modeTabs = view.findViewById(R.id.sports_mode_tabs)
        buildModeTabs()

        // Les diffusions viennent du catalogue des extensions : on le charge s'il ne l'est pas,
        // et on refait le lien match ↔ diffusion à chaque nouvelle version du catalogue.
        viewModel.onUniverseVisible("sports")
        viewModel.catalogSnapshot.observe(viewLifecycleOwner) { snap ->
            if (snap.entries !== lastIndexedEntries) {
                lastIndexedEntries = snap.entries
                relink()
            }
        }

        all = MissaSportsSchedule.cached()
        buildChips()
        render()
        load(force = false)
    }

    override fun onResume() {
        super.onResume()
        tickHandler.removeCallbacks(tick)
        tickHandler.postDelayed(tick, 30_000L)
    }

    override fun onPause() {
        tickHandler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        linkJob?.cancel()
        tickHandler.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }

    /** Peu de hauteur (téléphone à l'horizontale) : toutes les pastilles sur une seule ligne. */
    private fun compactHeight(): Boolean {
        val cfg = resources.configuration
        return !tvMode && cfg.orientation == Configuration.ORIENTATION_LANDSCAPE && cfg.screenHeightDp in 1 until 480
    }

    private fun columns(): Int {
        val w = resources.configuration.screenWidthDp
        return when {
            w >= 1100 -> 3
            w >= 600 -> 2
            else -> 1
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!isAdded || view == null) return
        grid.spanCount = columns()
        // Cartes recréées à la nouvelle largeur (carrousel « À la une »).
        recycler.adapter = null
        recycler.adapter = adapter
        buildChips()
        render()
    }

    private fun refreshAll() {
        load(force = true)
        viewModel.onUniverseVisible("sports")
        viewModel.ensureCatalogLoaded(forceReload = true)
    }

    private fun load(force: Boolean) {
        loadJob?.cancel()
        if (all.isEmpty()) showStatus(getString(R.string.missa_sports_loading))
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                val result = runCatching { MissaSportsSchedule.load(force) }.getOrDefault(all)
                if (!isAdded) return@launch
                swipe.isRefreshing = false
                all = result
                relink()
                if (all.isEmpty()) showStatus(getString(R.string.missa_sports_error))
                if (all.none { it.state == State.LIVE }) break
                delay(2 * 60_000L)
            }
        }
    }

    /** Relie chaque match à ses diffusions, en arrière-plan. */
    private fun relink() {
        linkJob?.cancel()
        val matches = all
        linkJob = viewLifecycleOwner.lifecycleScope.launch {
            val links = withContext(Dispatchers.Default) {
                val index = viewModel.sportsStreamIndex()
                matches.associate { it.id to viewModel.matchSportsStreams(it, index) }
            }
            if (!isAdded) return@launch
            streams = links
            buildChips()
            render()
        }
    }

    private fun showStatus(text: String) {
        statusView.text = text
        statusView.isVisible = true
    }

    private fun linksOf(m: Match): List<SearchResponse> = streams[m.id]?.streams.orEmpty()

    // --- Pastilles ---

    private fun sportLabel(sport: Sport?): String = getString(
        when (sport) {
            null -> R.string.missa_sports_tab_all
            Sport.FOOTBALL -> R.string.missa_sports_tab_football
            Sport.BASKET -> R.string.missa_sports_tab_basket
            Sport.COMBAT -> R.string.missa_sports_tab_combat
            Sport.MOTORS -> R.string.missa_sports_tab_f1
        }
    )

    /** Petite pastille (34 dp) : jaune si choisie, sinon surface discrète. */
    private fun chip(label: String, selected: Boolean, onClick: () -> Unit): TextView {
        val ctx = requireContext()
        val d = resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = (34 * d).toInt()
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
            maxLines = 1
            isFocusable = true
            isClickable = true
            background = GradientDrawable().apply {
                cornerRadius = 999f
                if (selected) {
                    setColor(ctx.colorFromAttribute(R.attr.missaAccentPrimary))
                } else {
                    setColor(ctx.colorFromAttribute(R.attr.missaSurfaceElevated))
                    setStroke((1 * d).toInt(), ctx.colorFromAttribute(R.attr.missaStrokeSubtle))
                }
            }
            setTextColor(
                if (selected) ctx.colorFromAttribute(R.attr.missaOnAccentPrimary)
                else ctx.colorFromAttribute(R.attr.textColor)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, (34 * d).toInt()
            ).apply { marginEnd = (8 * d).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun buildChips() {
        if (!isAdded) return
        val compact = compactHeight()
        headerRow.isVisible = !compact
        buildModeTabs()
        // 4.9.8 : deux menus déroulants (« Sport » et « Statut ») sur une seule ligne, au lieu
        // de deux rangées de pastilles qui encombraient l'écran.
        filtersScroll.isVisible = false
        filters.removeAllViews()
        tabs.removeAllViews()
        val present = all.map { it.sport }.toSet()
        if (selectedSport != null && selectedSport !in present) selectedSport = null
        val sports = listOf<Sport?>(null) + Sport.entries.filter { it in present }
        tabs.addView(dropdown(
            getString(R.string.missa_sports_menu_sport, sportLabel(selectedSport)),
            selectedSport != null,
            sports.map { sportLabel(it) },
            sports.indexOf(selectedSport),
        ) { index ->
            selectedSport = sports[index]
            buildChips()
            render()
        })

        val ofSport = all.filter { selectedSport == null || it.sport == selectedSport }
        val counts = mapOf(
            Filter.ALL to ofSport.size,
            Filter.LIVE to ofSport.count { it.state == State.LIVE },
            Filter.UPCOMING to ofSport.count { it.state == State.UPCOMING },
            Filter.WITH_LINK to ofSport.count { linksOf(it).isNotEmpty() },
            Filter.FINISHED to ofSport.count { it.state == State.FINISHED },
        )
        val labels = mapOf(
            Filter.ALL to R.string.missa_sports_filter_all,
            Filter.LIVE to R.string.missa_sports_filter_live,
            Filter.UPCOMING to R.string.missa_sports_filter_upcoming,
            Filter.WITH_LINK to R.string.missa_sports_filter_streams,
            Filter.FINISHED to R.string.missa_sports_filter_finished,
        )
        // Statuts vides cachés (sauf « Tous » et celui choisi).
        val filtersShown = Filter.entries.filter { f -> f == Filter.ALL || f == selectedFilter || counts.getValue(f) > 0 }
        tabs.addView(dropdown(
            getString(R.string.missa_sports_menu_status, getString(labels.getValue(selectedFilter), counts.getValue(selectedFilter))),
            selectedFilter != Filter.ALL,
            filtersShown.map { getString(labels.getValue(it), counts.getValue(it)) },
            filtersShown.indexOf(selectedFilter),
        ) { index ->
            selectedFilter = filtersShown[index]
            buildChips()
            render()
        })

        // Accès direct aux matchs en cours, s'il y en a.
        val liveNow = counts.getValue(Filter.LIVE)
        if (liveNow > 0 && selectedFilter != Filter.LIVE) {
            tabs.addView(chip("● " + getString(R.string.missa_sports_filter_live, liveNow), false) {
                selectedFilter = Filter.LIVE
                buildChips()
                render()
            })
        }
        if (compact) {
            tabs.addView(separator())
            tabs.addView(chip(getString(R.string.missa_sports_all_streams), false) {
                runCatching { findNavController().navigate(R.id.navigation_sports_streams) }
            })
            tabs.addView(chip("⟳", false) { refreshAll() }.apply {
                contentDescription = getString(R.string.missa_sports_refresh)
            })
        }
    }

    /**
     * 4.9.8 : bouton qui ouvre une liste de choix (sport, statut). Plus net que des pastilles,
     * et une seule touche « OK » à la télécommande pour ouvrir la liste.
     */
    private fun dropdown(
        label: String,
        active: Boolean,
        options: List<String>,
        checked: Int,
        onPick: (Int) -> Unit,
    ): TextView = chip("$label  ▾", active) {
        val ctx = context ?: return@chip
        androidx.appcompat.app.AlertDialog.Builder(ctx)
            .setSingleChoiceItems(options.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                onPick(which)
            }
            .show()
    }

    /** Petit trait vertical entre deux groupes de pastilles. */
    private fun separator(): View {
        val d = resources.displayMetrics.density
        return View(requireContext()).apply {
            setBackgroundColor(requireContext().colorFromAttribute(R.attr.missaStrokeSubtle))
            layoutParams = LinearLayout.LayoutParams((1 * d).toInt(), (20 * d).toInt()).apply {
                marginEnd = (8 * d).toInt()
                gravity = Gravity.CENTER_VERTICAL
            }
        }
    }

    // --- Liste ---

    private fun render() {
        if (!isAdded) return
        val ofSport = all.filter { selectedSport == null || it.sport == selectedSport }
        val visible = ofSport.filter {
            when (selectedFilter) {
                Filter.ALL -> true
                Filter.LIVE -> it.state == State.LIVE
                Filter.UPCOMING -> it.state == State.UPCOMING
                Filter.WITH_LINK -> linksOf(it).isNotEmpty()
                Filter.FINISHED -> it.state == State.FINISHED
            }
        }
        val rows = ArrayList<Row>()
        // À la une : en direct d'abord, puis ceux qui ont un lien, puis les grandes compétitions.
        if (selectedFilter != Filter.FINISHED) {
            val featured = ofSport
                .filter { it.state != State.FINISHED && (it.competitionRank <= 12 || linksOf(it).isNotEmpty()) }
                .sortedWith(
                    compareBy<Match> { if (it.state == State.LIVE) 0 else 1 }
                        .thenBy { if (linksOf(it).isNotEmpty()) 0 else 1 }
                        .thenBy { it.startMs / 3_600_000L / 12 }
                        .thenBy { it.competitionRank }
                ).take(8)
            if (featured.isNotEmpty()) rows.add(Row.Featured(featured))
        }

        val today = getString(R.string.missa_sports_today)
        val tomorrow = getString(R.string.missa_sports_tomorrow)
        val yesterday = getString(R.string.missa_sports_yesterday)
        val ordered = visible.sortedWith(
            compareBy<Match> { if (selectedFilter == Filter.FINISHED) -it.startMs / 86_400_000L else 0L }
                .thenBy { it.startMs / 86_400_000L }
                .thenBy { if (it.state == State.LIVE) 0 else 1 }
                .thenBy { if (linksOf(it).isNotEmpty()) 0 else 1 }
                .thenBy { it.competitionRank }
                .thenBy { it.startMs }
        )
        var lastDay: String? = null
        for (m in ordered) {
            val day = MissaSportsSchedule.dayLabel(m.startMs, today, tomorrow, yesterday)
            if (day != lastDay) {
                rows.add(Row.Header(day.replaceFirstChar { it.titlecase() }))
                lastDay = day
            }
            rows.add(Row.Item(m))
        }
        if (all.isNotEmpty()) {
            statusView.isVisible = visible.isEmpty()
            if (visible.isEmpty()) statusView.text = getString(R.string.missa_sports_empty)
        }
        adapter.submit(rows)
    }

    // --- Ouvrir un match ---

    /** Lance la meilleure diffusion ; sans lien sûr, propose les possibles ou une recherche. */
    private fun openMatch(match: Match) {
        val act = activity ?: return
        val found = streams[match.id]
        val list = found?.streams.orEmpty()
        when {
            list.isNotEmpty() && found?.bothTeams == true -> play(list.first())
            list.isNotEmpty() -> chooseStream(match, list, getString(R.string.missa_sports_possible_streams))
            else -> AlertDialog.Builder(act)
                .setTitle(R.string.missa_sports_no_stream_title)
                .setMessage(getString(R.string.missa_sports_no_stream, matchLabel(match)))
                .setPositiveButton(R.string.missa_sports_search) { _, _ ->
                    QuickSearchFragment.pushSearch(act, match.home?.shortName ?: match.title ?: match.competition)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun chooseStream(match: Match, list: List<SearchResponse>, title: String = getString(R.string.missa_sports_choose_stream)) {
        val act = activity ?: return
        if (list.isEmpty()) {
            openMatch(match)
            return
        }
        AlertDialog.Builder(act)
            .setTitle(title)
            .setItems(list.map { "${it.name}\n${it.apiName}" }.toTypedArray()) { _, which -> play(list[which]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun play(card: SearchResponse) {
        val act = activity ?: return
        viewModel.recordLastLiveChannel(card)
        act.loadSearchResult(card, START_ACTION_RESUME_LATEST)
    }

    private fun matchLabel(m: Match): String =
        if (m.isTeamMatch) "${m.home!!.name} – ${m.away!!.name}" else (m.title ?: m.competition)

    // --- Textes et styles ---

    private fun stateText(m: Match): String = when (m.state) {
        State.LIVE -> m.clock?.let { getString(R.string.missa_sports_live_clock, it) } ?: getString(R.string.missa_sports_live)
        State.FINISHED -> getString(R.string.missa_sports_finished)
        State.UPCOMING -> {
            val min = MissaSportsSchedule.minutesUntil(m)
            when {
                min <= 0 -> getString(R.string.missa_sports_soon)
                min < 60 -> getString(R.string.missa_sports_in_minutes, min)
                min < 48 * 60 -> getString(R.string.missa_sports_in_hours, (min / 60).toInt(), (min % 60).toInt())
                else -> MissaSportsSchedule.dayLabel(
                    m.startMs, getString(R.string.missa_sports_today),
                    getString(R.string.missa_sports_tomorrow), getString(R.string.missa_sports_yesterday)
                )
            }
        }
    }

    private fun pillBg(color: Int) = GradientDrawable().apply {
        cornerRadius = 999f
        setColor(color)
    }

    private fun styleState(view: TextView, m: Match, onDark: Boolean) {
        val ctx = view.context
        val (bg, fg) = when (m.state) {
            State.LIVE -> ctx.colorFromAttribute(R.attr.missaAccentLive) to ctx.colorFromAttribute(R.attr.missaOnAccentLive)
            State.UPCOMING -> (if (onDark) Color.argb(110, 0, 0, 0) else ctx.colorFromAttribute(R.attr.missaSurfaceFocused)) to
                (if (onDark) Color.WHITE else ctx.colorFromAttribute(R.attr.missaAccentNavigation))
            State.FINISHED -> (if (onDark) Color.argb(110, 0, 0, 0) else ctx.colorFromAttribute(R.attr.missaSurfaceFocused)) to
                (if (onDark) Color.WHITE else ctx.colorFromAttribute(R.attr.grayTextColor))
        }
        view.background = pillBg(bg)
        view.setTextColor(fg)
        view.text = stateText(m)
    }

    /** « ▶ Regarder » (vert) si une diffusion est reliée, sinon « Lien bientôt » (discret). */
    private fun styleWatch(view: TextView, m: Match, onDark: Boolean) {
        val ctx = view.context
        val links = linksOf(m)
        val sure = streams[m.id]?.bothTeams == true
        if (m.state == State.FINISHED && links.isEmpty()) {
            view.isVisible = false
            return
        }
        view.isVisible = true
        if (links.isNotEmpty()) {
            view.text = if (sure && links.size > 1) getString(R.string.missa_sports_watch_n, links.size)
            else getString(R.string.missa_sports_watch)
            view.background = pillBg(ctx.colorFromAttribute(R.attr.missaAccentSuccess))
            view.setTextColor(Color.BLACK)
        } else {
            view.text = getString(R.string.missa_sports_no_link)
            view.background = pillBg(if (onDark) Color.argb(110, 0, 0, 0) else ctx.colorFromAttribute(R.attr.missaSurfaceFocused))
            view.setTextColor(if (onDark) Color.WHITE else ctx.colorFromAttribute(R.attr.grayTextColor))
        }
    }

    private fun centerText(m: Match): String =
        if (m.state != State.UPCOMING && m.home?.score != null && m.away?.score != null) {
            "${m.home.score} - ${m.away.score}"
        } else "VS"

    private fun bindClicks(view: View, m: Match) {
        view.setOnClickListener { openMatch(m) }
        view.setOnLongClickListener {
            val links = linksOf(m)
            if (links.isNotEmpty()) chooseStream(m, links) else openMatch(m)
            true
        }
    }

    // --- Adaptateurs ---

    private inner class ScheduleAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Row> = emptyList()

        fun submit(newRows: List<Row>) {
            rows = newRows
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = rows.size

        fun isFullWidth(position: Int): Boolean = rows.getOrNull(position) !is Row.Item

        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            is Row.Featured -> 0
            is Row.Header -> 1
            is Row.Item -> 2
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                0 -> FeaturedVH(inflater.inflate(R.layout.item_sports_featured_row, parent, false))
                1 -> object : RecyclerView.ViewHolder(inflater.inflate(R.layout.item_sports_day_header, parent, false)) {}
                else -> MatchVH(inflater.inflate(R.layout.item_sports_match, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Featured -> (holder as FeaturedVH).bind(row.matches)
                is Row.Header -> (holder.itemView as TextView).text = row.text
                is Row.Item -> (holder as MatchVH).bind(row.match)
            }
        }
    }

    private inner class MatchVH(view: View) : RecyclerView.ViewHolder(view) {
        private val compLogo: ImageView = view.findViewById(R.id.sports_match_comp_logo)
        private val comp: TextView = view.findViewById(R.id.sports_match_comp)
        private val time: TextView = view.findViewById(R.id.sports_match_time)
        private val teams: View = view.findViewById(R.id.sports_match_teams)
        private val homeLogo: ImageView = view.findViewById(R.id.sports_match_home_logo)
        private val home: TextView = view.findViewById(R.id.sports_match_home)
        private val center: TextView = view.findViewById(R.id.sports_match_center)
        private val away: TextView = view.findViewById(R.id.sports_match_away)
        private val awayLogo: ImageView = view.findViewById(R.id.sports_match_away_logo)
        private val title: TextView = view.findViewById(R.id.sports_match_title)
        private val state: TextView = view.findViewById(R.id.sports_match_state)
        private val watch: TextView = view.findViewById(R.id.sports_match_watch)

        fun bind(m: Match) {
            MissaTeamBadge.bindCompetition(compLogo, m.competitionLogo)
            comp.text = if (selectedSport == null) "${sportLabel(m.sport)} · ${m.competition}" else m.competition
            time.text = MissaSportsSchedule.timeText(m)
            teams.isVisible = m.isTeamMatch
            title.isVisible = !m.isTeamMatch
            if (m.isTeamMatch) {
                MissaTeamBadge.bind(homeLogo, m.home!!.name, m.home.logo, m.home.color)
                MissaTeamBadge.bind(awayLogo, m.away!!.name, m.away.logo, m.away.color)
                home.text = m.home.shortName
                away.text = m.away.shortName
                center.text = centerText(m)
            } else {
                title.text = m.title ?: m.competition
            }
            styleState(state, m, onDark = false)
            styleWatch(watch, m, onDark = false)
            itemView.contentDescription = "${m.competition}, ${matchLabel(m)}, ${time.text}, ${state.text}, ${watch.text}"
            bindClicks(itemView, m)
        }
    }

    private inner class FeaturedVH(view: View) : RecyclerView.ViewHolder(view) {
        private val list: RecyclerView = view.findViewById(R.id.sports_featured_recycler)
        private val inner = FeaturedAdapter()
        private val autoHandler = Handler(Looper.getMainLooper())
        private var lastTouchMs = 0L
        private val autoScroll = object : Runnable {
            override fun run() {
                val lm = list.layoutManager as? LinearLayoutManager
                val count = inner.itemCount
                if (lm != null && count > 1 && !list.hasFocus() &&
                    System.currentTimeMillis() - lastTouchMs > 8_000L && list.isAttachedToWindow
                ) {
                    val first = lm.findFirstCompletelyVisibleItemPosition().coerceAtLeast(lm.findFirstVisibleItemPosition())
                    list.smoothScrollToPosition((first + 1) % count)
                }
                autoHandler.postDelayed(this, 6_000L)
            }
        }

        init {
            list.layoutManager = LinearLayoutManager(view.context, LinearLayoutManager.HORIZONTAL, false)
            list.adapter = inner
            if (!tvMode) PagerSnapHelper().attachToRecyclerView(list)
            list.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
                override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                    lastTouchMs = System.currentTimeMillis()
                    return false
                }
            })
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    autoHandler.removeCallbacks(autoScroll)
                    autoHandler.postDelayed(autoScroll, 6_000L)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    autoHandler.removeCallbacks(autoScroll)
                }
            })
        }

        fun bind(matches: List<Match>) = inner.submit(matches)
    }

    private inner class FeaturedAdapter : RecyclerView.Adapter<FeaturedCardVH>() {
        private var items: List<Match> = emptyList()

        fun submit(list: List<Match>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FeaturedCardVH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_sports_featured_card, parent, false)
            // Carte moyenne : ~78 % de la largeur sur téléphone (la suivante dépasse), 300 dp au plus.
            val dm = parent.resources.displayMetrics
            val width = (parent.width.takeIf { it > 0 } ?: dm.widthPixels) * 0.78f
            v.layoutParams = v.layoutParams.apply { this.width = minOf(width.toInt(), (300 * dm.density).toInt()) }
            return FeaturedCardVH(v)
        }

        override fun onBindViewHolder(holder: FeaturedCardVH, position: Int) = holder.bind(items[position])
    }

    private inner class FeaturedCardVH(view: View) : RecyclerView.ViewHolder(view) {
        private val bg: View = view.findViewById(R.id.sports_featured_bg)
        private val compLogo: ImageView = view.findViewById(R.id.sports_featured_comp_logo)
        private val comp: TextView = view.findViewById(R.id.sports_featured_comp)
        private val state: TextView = view.findViewById(R.id.sports_featured_state)
        private val teams: View = view.findViewById(R.id.sports_featured_teams)
        private val homeLogo: ImageView = view.findViewById(R.id.sports_featured_home_logo)
        private val home: TextView = view.findViewById(R.id.sports_featured_home)
        private val center: TextView = view.findViewById(R.id.sports_featured_center)
        private val time: TextView = view.findViewById(R.id.sports_featured_time)
        private val awayLogo: ImageView = view.findViewById(R.id.sports_featured_away_logo)
        private val away: TextView = view.findViewById(R.id.sports_featured_away)
        private val title: TextView = view.findViewById(R.id.sports_featured_title)
        private val watch: TextView = view.findViewById(R.id.sports_featured_watch)

        fun bind(m: Match) {
            val base = itemView.context.colorFromAttribute(R.attr.missaSurfaceElevated)
            val c1 = darken(m.home?.color ?: base)
            val c2 = darken(m.away?.color ?: base)
            bg.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2))
            MissaTeamBadge.bindCompetition(compLogo, m.competitionLogo)
            comp.text = m.competition
            teams.isVisible = m.isTeamMatch
            title.isVisible = !m.isTeamMatch
            if (m.isTeamMatch) {
                MissaTeamBadge.bind(homeLogo, m.home!!.name, m.home.logo, m.home.color)
                MissaTeamBadge.bind(awayLogo, m.away!!.name, m.away.logo, m.away.color)
                home.text = m.home.shortName
                away.text = m.away.shortName
                center.text = centerText(m)
                time.text = MissaSportsSchedule.timeText(m)
            } else {
                title.text = m.title ?: m.competition
            }
            styleState(state, m, onDark = true)
            styleWatch(watch, m, onDark = true)
            itemView.contentDescription = "${m.competition}, ${matchLabel(m)}, ${state.text}, ${watch.text}"
            bindClicks(itemView, m)
        }

        private fun darken(color: Int): Int = ColorUtils.blendARGB(color, Color.BLACK, 0.5f)
    }
}
