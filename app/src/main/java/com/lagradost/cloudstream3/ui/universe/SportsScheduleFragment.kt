package com.lagradost.cloudstream3.ui.universe

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.quicksearch.QuickSearchFragment
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.universe.MissaSportsSchedule.Match
import com.lagradost.cloudstream3.ui.universe.MissaSportsSchedule.Sport
import com.lagradost.cloudstream3.ui.universe.MissaSportsSchedule.State
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 4.9.5 : programme des matchs de l'univers Sports.
 *
 * En haut, un carrousel « À la une » de grandes cartes (matchs en direct, puis les prochains
 * des compétitions les plus suivies) qui défile tout seul. Dessous, le choix du sport et de
 * l'état (tous, en direct, à venir, terminés), puis les matchs jour par jour : compétition,
 * heure locale, équipes avec leurs logos, score, minute de jeu ou temps restant avant le début.
 *
 * Un appui sur un match cherche sa diffusion dans les extensions (voir
 * [MediaUniverseViewModel.findSportsStreams]).
 */
class SportsScheduleFragment : Fragment() {

    private enum class Filter { ALL, LIVE, UPCOMING, FINISHED }

    private sealed class Row {
        data class Featured(val matches: List<Match>) : Row()
        data class Header(val text: String) : Row()
        data class Item(val match: Match) : Row()
    }

    private val viewModel: MediaUniverseViewModel by activityViewModels()

    private var all: List<Match> = emptyList()
    private var selectedSport: Sport? = null
    private var selectedFilter = Filter.ALL
    private var tvMode = false
    private var loadJob: Job? = null

    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var statusView: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var tabs: LinearLayout
    private lateinit var filters: LinearLayout
    private val adapter = ScheduleAdapter()

    private val tickHandler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            // Temps restant et minute de jeu remis à jour toutes les 30 s.
            if (adapter.itemCount > 0) adapter.notifyItemRangeChanged(0, adapter.itemCount, PAYLOAD_TICK)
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

        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.itemAnimator = null
        recycler.adapter = adapter

        swipe.isEnabled = !tvMode
        swipe.setOnRefreshListener { load(force = true) }
        view.findViewById<MaterialButton>(R.id.sports_refresh_btn).setOnClickListener { load(force = true) }

        all = MissaSportsSchedule.cached()
        buildTabs()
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
        tickHandler.removeCallbacksAndMessages(null)
        super.onDestroyView()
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
                buildTabs()
                render()
                if (all.isEmpty()) showStatus(getString(R.string.missa_sports_error))
                // Matchs en cours : score et minute de jeu relus toutes les 2 min.
                if (all.none { it.state == State.LIVE }) break
                delay(2 * 60_000L)
            }
        }
    }

    private fun showStatus(text: String) {
        statusView.text = text
        statusView.isVisible = true
    }

    // --- Onglets et filtres ---

    private fun sportLabel(sport: Sport?): String = getString(
        when (sport) {
            null -> R.string.missa_sports_tab_all
            Sport.FOOTBALL -> R.string.missa_sports_tab_football
            Sport.BASKET -> R.string.missa_sports_tab_basket
            Sport.COMBAT -> R.string.missa_sports_tab_combat
            Sport.MOTORS -> R.string.missa_sports_tab_f1
        }
    )

    private fun pill(label: String, selected: Boolean, onClick: () -> Unit): MaterialButton =
        MissaUiFactory.createPillButton(requireContext(), label, selected, marginEndDp = 8, onClick = onClick).apply {
            tag = "missa_pill"
            isFocusable = true
        }

    private fun buildTabs() {
        val ctx = context ?: return
        tabs.removeAllViews()
        val present = all.map { it.sport }.toSet()
        val sports = listOf<Sport?>(null) + Sport.entries.filter { it in present }
        if (selectedSport != null && selectedSport !in present) selectedSport = null
        sports.forEach { sport ->
            tabs.addView(pill(sportLabel(sport), sport == selectedSport) {
                selectedSport = sport
                buildTabs()
                render()
            })
        }
        buildFilters(ctx)
    }

    private fun buildFilters(ctx: android.content.Context) {
        filters.removeAllViews()
        val ofSport = all.filter { selectedSport == null || it.sport == selectedSport }
        val counts = mapOf(
            Filter.ALL to ofSport.size,
            Filter.LIVE to ofSport.count { it.state == State.LIVE },
            Filter.UPCOMING to ofSport.count { it.state == State.UPCOMING },
            Filter.FINISHED to ofSport.count { it.state == State.FINISHED },
        )
        val labels = mapOf(
            Filter.ALL to R.string.missa_sports_filter_all,
            Filter.LIVE to R.string.missa_sports_filter_live,
            Filter.UPCOMING to R.string.missa_sports_filter_upcoming,
            Filter.FINISHED to R.string.missa_sports_filter_finished,
        )
        Filter.entries.forEach { f ->
            filters.addView(pill(ctx.getString(labels.getValue(f), counts.getValue(f)), f == selectedFilter) {
                selectedFilter = f
                buildFilters(ctx)
                render()
            })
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
                Filter.FINISHED -> it.state == State.FINISHED
            }
        }
        val rows = ArrayList<Row>()
        // À la une : en direct d'abord, puis les prochains des compétitions les plus suivies.
        val featured = (ofSport.filter { it.state == State.LIVE }.sortedBy { it.competitionRank } +
            ofSport.filter { it.state == State.UPCOMING && it.competitionRank <= 12 }
                .sortedWith(compareBy<Match> { it.startMs / 3_600_000L / 12 }.thenBy { it.competitionRank })
            ).distinctBy { it.id }.take(8)
        if (featured.isNotEmpty() && selectedFilter != Filter.FINISHED) rows.add(Row.Featured(featured))

        // Jour par jour ; dans un jour, compétitions les plus suivies d'abord, puis l'heure.
        val today = getString(R.string.missa_sports_today)
        val tomorrow = getString(R.string.missa_sports_tomorrow)
        val yesterday = getString(R.string.missa_sports_yesterday)
        val ordered = visible.sortedWith(
            compareBy<Match> { if (selectedFilter == Filter.FINISHED) -it.startMs / 86_400_000L else 0L }
                .thenBy { it.startMs / 86_400_000L }
                .thenBy { if (it.state == State.LIVE) 0 else 1 }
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
        statusView.isVisible = visible.isEmpty() && all.isNotEmpty()
        if (visible.isEmpty() && all.isNotEmpty()) statusView.text = getString(R.string.missa_sports_empty)
        if (all.isNotEmpty()) statusView.isVisible = visible.isEmpty()
        adapter.submit(rows)
    }

    // --- Ouvrir un match ---

    private fun openMatch(match: Match) {
        val act = activity ?: return
        val streams = viewModel.findSportsStreams(match)
        when {
            streams.size == 1 -> act.loadSearchResult(streams.first())
            streams.size > 1 -> AlertDialog.Builder(act)
                .setTitle(R.string.missa_sports_choose_stream)
                .setItems(streams.map { "${it.name}  ·  ${it.apiName}" }.toTypedArray()) { _, which ->
                    act.loadSearchResult(streams[which])
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            else -> AlertDialog.Builder(act)
                .setTitle(R.string.missa_sports_no_stream_title)
                .setMessage(getString(R.string.missa_sports_no_stream, matchLabel(match)))
                .setPositiveButton(R.string.missa_sports_search) { _, _ ->
                    QuickSearchFragment.pushSearch(act, match.home?.name ?: match.title ?: match.competition)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun matchLabel(m: Match): String =
        if (m.isTeamMatch) "${m.home!!.name} – ${m.away!!.name}" else (m.title ?: m.competition)

    // --- Textes d'état ---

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

    private fun styleStatePill(view: TextView, m: Match, onDark: Boolean) {
        val ctx = view.context
        val (bg, fg) = when (m.state) {
            State.LIVE -> ctx.colorFromAttribute(R.attr.missaAccentLive) to ctx.colorFromAttribute(R.attr.missaOnAccentLive)
            State.UPCOMING -> (if (onDark) Color.argb(110, 0, 0, 0) else ctx.colorFromAttribute(R.attr.missaSurfaceFocused)) to
                (if (onDark) Color.WHITE else ctx.colorFromAttribute(R.attr.missaAccentNavigation))
            State.FINISHED -> (if (onDark) Color.argb(110, 0, 0, 0) else ctx.colorFromAttribute(R.attr.missaSurfaceFocused)) to
                (if (onDark) Color.WHITE else ctx.colorFromAttribute(R.attr.grayTextColor))
        }
        view.background = GradientDrawable().apply {
            cornerRadius = 999f
            setColor(bg)
        }
        view.setTextColor(fg)
        view.text = stateText(m)
    }

    private fun centerText(m: Match): String =
        if (m.state != State.UPCOMING && m.home?.score != null && m.away?.score != null) {
            "${m.home.score} - ${m.away.score}"
        } else "VS"

    private fun competitionLine(m: Match): String = "${sportLabel(m.sport)} | ${m.competition}"

    // --- Adaptateurs ---

    private inner class ScheduleAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Row> = emptyList()

        fun submit(newRows: List<Row>) {
            rows = newRows
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = rows.size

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

        fun bind(m: Match) {
            compLogo.loadImage(m.competitionLogo)
            comp.text = competitionLine(m)
            time.text = MissaSportsSchedule.timeText(m)
            teams.isVisible = m.isTeamMatch
            title.isVisible = !m.isTeamMatch
            if (m.isTeamMatch) {
                homeLogo.loadImage(m.home!!.logo)
                awayLogo.loadImage(m.away!!.logo)
                home.text = m.home.name
                away.text = m.away.name
                center.text = centerText(m)
            } else {
                title.text = m.title ?: m.competition
            }
            styleStatePill(state, m, onDark = false)
            itemView.contentDescription = "${competitionLine(m)}, ${matchLabel(m)}, ${time.text}, ${state.text}"
            itemView.setOnClickListener { openMatch(m) }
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
                // Défilement automatique toutes les 6 s, sauf pendant que l'utilisateur s'en sert.
                if (lm != null && count > 1 && !list.hasFocus() &&
                    System.currentTimeMillis() - lastTouchMs > 8_000L && list.isAttachedToWindow
                ) {
                    val next = (lm.findFirstCompletelyVisibleItemPosition().coerceAtLeast(lm.findFirstVisibleItemPosition()) + 1) % count
                    list.smoothScrollToPosition(next)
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
            // Grande carte : ~85 % de la largeur sur téléphone, 420 dp au plus.
            val dm = parent.resources.displayMetrics
            val width = (parent.width.takeIf { it > 0 } ?: dm.widthPixels) * 0.85f
            v.layoutParams = v.layoutParams.apply { this.width = minOf(width.toInt(), (420 * dm.density).toInt()) }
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

        fun bind(m: Match) {
            // Fond aux couleurs des deux équipes, assombri pour que le texte blanc reste lisible.
            val base = itemView.context.colorFromAttribute(R.attr.missaSurfaceElevated)
            val c1 = darken(m.home?.color ?: base)
            val c2 = darken(m.away?.color ?: base)
            bg.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2))
            compLogo.loadImage(m.competitionLogo)
            comp.text = m.competition
            teams.isVisible = m.isTeamMatch
            title.isVisible = !m.isTeamMatch
            if (m.isTeamMatch) {
                homeLogo.loadImage(m.home!!.logo)
                awayLogo.loadImage(m.away!!.logo)
                home.text = m.home.name
                away.text = m.away.name
                center.text = centerText(m)
                time.text = MissaSportsSchedule.timeText(m)
            } else {
                title.text = m.title ?: m.competition
            }
            styleStatePill(state, m, onDark = true)
            itemView.contentDescription = "${m.competition}, ${matchLabel(m)}, ${state.text}"
            itemView.setOnClickListener { openMatch(m) }
        }

        private fun darken(color: Int): Int = ColorUtils.blendARGB(color, Color.BLACK, 0.45f)
    }

    companion object {
        private const val PAYLOAD_TICK = "tick"
    }
}
