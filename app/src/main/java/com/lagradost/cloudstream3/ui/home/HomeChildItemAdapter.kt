package com.lagradost.cloudstream3.ui.home

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import androidx.viewbinding.ViewBinding
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.databinding.HomeRemoveGridBinding
import com.lagradost.cloudstream3.databinding.HomeRemoveGridExpandedBinding
import com.lagradost.cloudstream3.databinding.HomeResultGridBinding
import com.lagradost.cloudstream3.databinding.HomeResultGridExpandedBinding
import com.lagradost.cloudstream3.ui.BaseAdapter
import com.lagradost.cloudstream3.ui.BaseDiffCallback
import com.lagradost.cloudstream3.ui.ViewHolderState
import com.lagradost.cloudstream3.ui.newSharedPool
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_LOAD
import com.lagradost.cloudstream3.ui.search.SearchClickCallback
import com.lagradost.cloudstream3.ui.search.SearchResultBuilder
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.UIHelper.isBottomLayout
import com.lagradost.cloudstream3.utils.UIHelper.toPx

class HomeScrollViewHolderState(view: ViewBinding) : ViewHolderState<Boolean>(view) {
    // very shitty that we cant store the state when the view clears,
    // but this is because the focus clears before the view is removed
    // so we have to manually store it
    var wasFocused: Boolean = false
    override fun save(): Boolean = wasFocused
    override fun restore(state: Boolean) {
        if (state) {
            wasFocused = false
            // only refocus if tv
            if (isLayout(TV or EMULATOR)) {
                itemView.requestFocus()
            }
        }
    }
}

class ResumeItemAdapter(
    nextFocusUp: Int? = null,
    nextFocusDown: Int? = null,
    clickCallback: (SearchClickCallback) -> Unit,
    private val removeCallback: (View) -> Unit,
) : HomeChildItemAdapter(
    id = "resumeAdapter".hashCode(),
    nextFocusUp = nextFocusUp,
    nextFocusDown = nextFocusDown,
    clickCallback = clickCallback
) {
    // As there is no popup on TV we instead use the footer to clear
    override val footers = if (isLayout(TV or EMULATOR)) 1 else 0

    override fun onCreateFooter(parent: ViewGroup): ViewHolderState<Boolean> {
        val expanded = parent.context.isBottomLayout()
        val inflater = LayoutInflater.from(parent.context)
        val binding = if (expanded) HomeRemoveGridExpandedBinding.inflate(
            inflater,
            parent,
            false
        ) else HomeRemoveGridBinding.inflate(inflater, parent, false)
        return HomeScrollViewHolderState(binding)
    }

    override fun onClearView(holder: ViewHolderState<Boolean>) {
        // Clear the image, idk if this saves ram or not, but I guess?
        clearImage(holder.view.root.findViewById(R.id.imageView))
    }

    override fun onBindFooter(holder: ViewHolderState<Boolean>) {
        this.applyBinding(holder, false)
        when (val binding = holder.view) {
            is HomeRemoveGridBinding -> {
                updateLayoutParms(binding.backgroundCard, setWidth, setHeight)
            }

            is HomeRemoveGridExpandedBinding -> {
                updateLayoutParms(binding.backgroundCard, setWidth, setHeight)
            }
        }
        holder.itemView.apply {
            if (isLayout(TV or EMULATOR) && MainActivity.ANIMATED_OUTLINE) {
                foreground = null
            }
            if (isLayout(TV or EMULATOR)) {
                isFocusableInTouchMode = true
                isFocusable = true
            }
            nextFocusUp?.let {
                nextFocusUpId = it
            }
            nextFocusDown?.let {
                nextFocusDownId = it
            }

            setOnClickListener { v ->
                removeCallback.invoke(v ?: return@setOnClickListener)
            }
        }
    }
}

/** Remember to set `updatePosterSize` to cache the poster size,
 * otherwise the width and height is unset */
open class HomeChildItemAdapter(
    id: Int,
    var nextFocusUp: Int? = null,
    var nextFocusDown: Int? = null,
    var clickCallback: (SearchClickCallback) -> Unit,
) :
    BaseAdapter<SearchResponse, Boolean>(
        id, diffCallback = BaseDiffCallback(
            itemSame = { a, b ->
                a.url == b.url && a.name == b.name
            },
            contentSame = { a, b ->
                a == b
            })
    ) {
    var hasNext: Boolean = false
    var forceFocusOutline: Boolean = false
    var isHorizontal: Boolean = false
        set(value) {
            field = value
            updateCachedPosterSize()
        }

    private fun updateCachedPosterSize() {
        setWidth = if (!isHorizontal) minPosterSize else landscapeWidth
        setHeight = if (!isHorizontal) maxPosterSize else landscapeHeight
    }

    init {
        updateCachedPosterSize()
    }

    protected var setWidth = 0
    protected var setHeight = 0

    override fun onCreateContent(parent: ViewGroup): ViewHolderState<Boolean> {
        val expanded = parent.context.isBottomLayout()
        val inflater = LayoutInflater.from(parent.context)
        val binding = if (expanded) HomeResultGridExpandedBinding.inflate(
            inflater,
            parent,
            false
        ) else HomeResultGridBinding.inflate(inflater, parent, false)
        return HomeScrollViewHolderState(binding)
    }

    companion object {
        // The vast majority of the lag comes from creating the view
        // This simply shares the views between all HomeChildItemAdapter
        val sharedPool =
            newSharedPool { setMaxRecycledViews(CONTENT, 20) }

        /** Affiche portrait (2:3) : largeur et hauteur en pixels. */
        var minPosterSize: Int = 0
        var maxPosterSize: Int = 0

        /** Carte paysage (16:9) : largeur et hauteur en pixels. */
        var landscapeWidth: Int = 0
        var landscapeHeight: Int = 0

        /** Largeur d'écran (dp) pour laquelle les tailles ont été calculées. */
        @Volatile
        private var sizedForWidthDp: Int = -1

        /**
         * Tailles des cartes, calculées d'après la largeur de l'écran pour que l'accueil soit
         * régulier : sur téléphone, environ 3,4 affiches ou 2,3 cartes paysage par largeur
         * d'écran ; sur tablette, 6,4 et 4,4. Les affiches gardent le rapport 2:3, les cartes
         * paysage le 16:9 des vignettes vidéo. Sur TV, les tailles d'origine (vues de loin).
         * Le réglage « taille des affiches » ajoute 10 % par cran.
         */
        fun updatePosterSize(context: Context, value: Int? = null) {
            val scale = value ?: PreferenceManager.getDefaultSharedPreferences(context)
                ?.getInt(context.getString(R.string.poster_size_key), 0) ?: 0
            // Scale by +10% per step
            val mul = 1.0f + scale * 0.1f
            val config = context.resources.configuration
            sizedForWidthDp = config.screenWidthDp
            val density = context.resources.displayMetrics.density
            val portraitDp: Float
            val landscapeDp: Float
            if (isLayout(TV or EMULATOR)) {
                // 4.9.8 : tuiles plus petites (8 à 9 affiches par rangée au lieu de 7).
                portraitDp = 100f
                landscapeDp = 160f
            } else {
                val tablet = config.smallestScreenWidthDp >= 600
                val usable = (config.screenWidthDp - 24).coerceAtLeast(280).toFloat()
                // 4.9.8 : tuiles plus petites : 4,2 affiches (au lieu de 3,4) et 2,8 cartes
                // paysage (au lieu de 2,3) par largeur de téléphone ; 7,6 et 5,2 sur tablette.
                portraitDp = (usable / (if (tablet) 7.6f else 4.2f)).coerceIn(80f, 150f)
                landscapeDp = (usable / (if (tablet) 5.2f else 2.8f)).coerceIn(130f, 240f)
            }
            minPosterSize = (portraitDp * density * mul).toInt()
            maxPosterSize = (portraitDp * 1.5f * density * mul).toInt()
            landscapeWidth = (landscapeDp * density * mul).toInt()
            landscapeHeight = if (isLayout(TV or EMULATOR)) {
                (100f * density * mul).toInt()
            } else {
                (landscapeDp * 9f / 16f * density * mul).toInt()
            }
        }

        /** Recalcule les tailles si la largeur d'écran a changé (rotation, retour du lecteur). */
        fun ensurePosterSizeFor(context: Context): Boolean {
            if (minPosterSize > 0 && sizedForWidthDp == context.resources.configuration.screenWidthDp) return false
            updatePosterSize(context)
            return true
        }

        fun updateLayoutParms(layout: FrameLayout, width: Int, height: Int) {
            val params = layout.layoutParams
            if (params.height == height && params.width == width) return

            params.width = width
            params.height = height

            layout.layoutParams = params
        }

        fun updateFixedWidth(view: View, width: Int) {
            if (width <= 0) return
            val params = view.layoutParams ?: return
            if (params.width == width) return
            params.width = width
            view.layoutParams = params
        }
    }

    protected fun applyBinding(holder: ViewHolderState<Boolean>, isFirstItem: Boolean) {
        if (ensurePosterSizeFor(holder.itemView.context) || setWidth <= 0 || setHeight <= 0 ||
            setWidth != (if (isHorizontal) landscapeWidth else minPosterSize)
        ) {
            updateCachedPosterSize()
        }
        if (isLayout(TV or EMULATOR) && MainActivity.ANIMATED_OUTLINE) {
            val hasFloatingOutlineInWindow = !forceFocusOutline &&
                holder.itemView.rootView?.findViewById<View>(R.id.focus_outline) != null
            if (hasFloatingOutlineInWindow) {
                holder.itemView.foreground = null
            } else if (holder.itemView.foreground == null) {
                holder.itemView.foreground =
                    ContextCompat.getDrawable(holder.itemView.context, R.drawable.outline_drawable)
            }
        }
        when (val binding = holder.view) {
            is HomeResultGridBinding -> {
                updateLayoutParms(binding.backgroundCard, setWidth, setHeight)
            }

            is HomeResultGridExpandedBinding -> {
                updateLayoutParms(binding.backgroundCard, setWidth, setHeight)
                // Constrain title label to exact poster width so every card column stays strictly aligned
                updateFixedWidth(binding.imageText, setWidth)
            }
        }
    }

    override fun onBindContent(
        holder: ViewHolderState<Boolean>,
        item: SearchResponse,
        position: Int
    ) {
        applyBinding(holder, position == 0)

        SearchResultBuilder.bind(
            clickCallback = { click ->
                // ok, so here we hijack the callback to fix the focus
                when (click.action) {
                    SEARCH_ACTION_LOAD -> (holder as? HomeScrollViewHolderState)?.wasFocused = true
                }
                clickCallback(click)
            },
            item,
            position,
            holder.itemView,
            nextFocusUp,
            nextFocusDown
        )

        holder.itemView.tag = position
    }
}
