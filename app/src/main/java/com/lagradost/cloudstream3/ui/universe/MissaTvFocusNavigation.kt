package com.lagradost.cloudstream3.ui.universe

import android.content.Context
import android.graphics.Rect
import android.view.FocusFinder
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.lagradost.cloudstream3.R
import kotlin.math.abs

/**
 * Pure math & layout helpers for deterministic, strictly adjacent cell-to-cell D-Pad navigation
 * across horizontal rails, vertical category lists, player bars, and multi-column media grids.
 */
internal object MissaTvFocusHelper {

    // -----------------------------------------------------------------------------------
    // NAV-PERF : appui long sur une flèche de la télécommande.
    //
    // Android répète la touche environ toutes les 50 ms. Sur une box TV modeste, chaque
    // déplacement (recherche du focus dans les rangées imbriquées + défilement + rendu)
    // prend souvent plus longtemps : les répétitions s'empilent dans la file d'événements
    // et, une fois la touche relâchée, le sélecteur continue d'avancer tout seul pendant
    // une demi-seconde ou plus. On écarte donc :
    //  - les répétitions arrivées en retard (déjà vieilles quand on les traite) ;
    //  - les répétitions trop rapprochées, pour garder un rythme régulier que l'écran
    //    peut suivre.
    // Le premier appui n'est JAMAIS écarté : un appui court bouge toujours d'un cran.
    // -----------------------------------------------------------------------------------

    /** Écart minimal entre deux déplacements répétés (≈ 11 cases par seconde). */
    const val DPAD_REPEAT_MIN_INTERVAL_MS = 90L

    /** Au-delà, une répétition est périmée : l'utilisateur l'a envoyée il y a trop longtemps. */
    const val DPAD_REPEAT_STALE_MS = 140L

    /**
     * Vrai pendant un appui long sur une flèche. Les défilements passent alors en mode
     * immédiat : une animation lancée à chaque cran serait interrompue par la suivante et
     * ferait trembler la liste.
     */
    @Volatile
    var isFastNavigating: Boolean = false

    /**
     * Faut-il ignorer cette répétition de flèche ? Fonction pure (testée en JVM).
     * [eventTime] et [now] sur la même horloge (SystemClock.uptimeMillis).
     */
    fun shouldDropDpadRepeat(
        repeatCount: Int,
        eventTime: Long,
        now: Long,
        lastHandledMoveTime: Long
    ): Boolean {
        if (repeatCount <= 0) return false
        if (now - eventTime > DPAD_REPEAT_STALE_MS) return true
        return lastHandledMoveTime > 0L && eventTime - lastHandledMoveTime < DPAD_REPEAT_MIN_INTERVAL_MS
    }

    /**
     * Computes the horizontal scroll delta (`dx`) for a horizontal rail so that:
     * 1. Cards already completely inside `[leftEdge, rightEdge]` do NOT scroll (`dx = 0`),
     *    keeping column X coordinates strictly static across adjacent rows.
     * 2. Cards clipped on the left snap cleanly to `leftEdge`.
     * 3. Cards clipped on the right step by exact `childWidth` column multiples so the
     *    newly revealed card lands in the rightmost full column (`leftEdge + (visibleCols - 1) * childWidth`),
     *    preserving pixel-aligned vertical columns with neighboring rows.
     */
    fun computeAlignedHorizontalScrollDx(
        leftEdge: Int,
        rightEdge: Int,
        childLeft: Int,
        childRight: Int,
        childWidth: Int
    ): Int {
        val safeWidth = childWidth.coerceAtLeast(1)
        val usableWidth = (rightEdge - leftEdge).coerceAtLeast(1)
        val visibleCols = (usableWidth / safeWidth).coerceAtLeast(1)
        return when {
            childLeft < leftEdge -> childLeft - leftEdge
            childRight > rightEdge -> {
                val alignedRightColLeft = leftEdge + (visibleCols - 1) * safeWidth
                childLeft - alignedRightColLeft
            }
            else -> 0
        }
    }

    /**
     * Computes the vertical snap delta (`dy`) when scrolling comes to rest (`SCROLL_STATE_IDLE`)
     * while the top Hero banner (`position == 0`) is partially clipped (`heroTop < viewportTop && heroBottom > viewportTop`):
     * - Scrolling UP (`lastScrollDy < 0`) ALWAYS restores the full Hero banner cleanly to `viewportTop` (`heroTop - viewportTop < 0`).
     * - Scrolling DOWN (`lastScrollDy > 0`) on a page that can scroll further down (`canScrollFurtherDown == true`)
     *   cleanly tucks the banner out of the way (`heroBottom - viewportTop > 0`) once more than 35% has been scrolled past,
     *   or restores it to `viewportTop` on tiny accidental nudges (`>= 65%` still visible).
     * - On short pages (`canScrollFurtherDown == false`) after scrolling down, returns `0` so bottom content remains reachable,
     *   and restores the banner to `viewportTop` as soon as the user scrolls back up (`lastScrollDy < 0`).
     */
    fun computeHeroBannerSnapDy(
        heroTop: Int,
        heroBottom: Int,
        viewportTop: Int,
        lastScrollDy: Int,
        canScrollFurtherDown: Boolean = true
    ): Int {
        if (heroTop >= viewportTop || heroBottom <= viewportTop) return 0
        val heroHeight = (heroBottom - heroTop).coerceAtLeast(1)
        val visibleHeight = (heroBottom - viewportTop).coerceAtLeast(0)

        if (lastScrollDy < 0) {
            return heroTop - viewportTop
        }
        if (!canScrollFurtherDown) {
            return 0
        }
        return if (visibleHeight * 100 >= heroHeight * 65) {
            heroTop - viewportTop
        } else {
            heroBottom - viewportTop
        }
    }

    /**
     * Computes the next adapter position inside a uniform `spanCount` grid without ever
     * wrapping horizontally from the end of one row to the start of another, and while
     * keeping the exact same column index (`col = fromPos % spanCount`) during vertical moves.
     *
     * Returns:
     * - `-1` when focus should escape upward (top row + `FOCUS_UP`) or downward when `trapBottomEdge == false`.
     * - `fromPos` when focus should stay anchored at a horizontal border (or bottom border when `trapBottomEdge == true`).
     * - `0 until itemCount` target adapter position otherwise.
     */
    fun computeUniformGridNextPosition(
        fromPos: Int,
        itemCount: Int,
        spanCount: Int,
        direction: Int,
        isRtl: Boolean = false,
        trapBottomEdge: Boolean = false
    ): Int {
        if (itemCount <= 0 || fromPos !in 0 until itemCount) return -1
        val spans = spanCount.coerceAtLeast(1)
        val effectiveDir = if (isRtl) {
            when (direction) {
                View.FOCUS_RIGHT -> View.FOCUS_LEFT
                View.FOCUS_LEFT -> View.FOCUS_RIGHT
                else -> direction
            }
        } else {
            direction
        }

        val col = fromPos % spans
        return when (effectiveDir) {
            View.FOCUS_RIGHT -> {
                if (col + 1 >= spans || fromPos + 1 >= itemCount) fromPos else fromPos + 1
            }
            View.FOCUS_LEFT -> {
                if (col == 0) fromPos else fromPos - 1
            }
            View.FOCUS_UP -> {
                val target = fromPos - spans
                if (target < 0) -1 else target
            }
            View.FOCUS_DOWN -> {
                val currentRow = fromPos / spans
                val lastRow = (itemCount - 1) / spans
                if (currentRow >= lastRow) {
                    if (trapBottomEdge) fromPos else -1
                } else {
                    (fromPos + spans).coerceAtMost(itemCount - 1)
                }
            }
            else -> -1
        }
    }

    /**
     * Picks the index of the candidate center X closest to [targetCenterX].
     */
    fun pickClosestHorizontalIndex(candidateCentersX: List<Int>, targetCenterX: Int): Int {
        if (candidateCentersX.isEmpty()) return -1
        var bestIdx = 0
        var bestDist = abs(candidateCentersX[0] - targetCenterX)
        for (i in 1 until candidateCentersX.size) {
            val d = abs(candidateCentersX[i] - targetCenterX)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    /**
     * Picks the index of the candidate horizontal interval `[left, right]` that is most
     * directly adjacent to `[focusedLeft, focusedRight]`:
     * 1. Candidates that horizontally overlap `[focusedLeft, focusedRight]` win first,
     *    ranked by largest overlap and tie-broken by closest center X.
     * 2. If no candidate overlaps horizontally, picks the candidate with the smallest
     *    horizontal gap / center distance.
     */
    fun pickBestAdjacentIndex(
        candidateBounds: List<Pair<Int, Int>>,
        focusedLeft: Int,
        focusedRight: Int
    ): Int {
        if (candidateBounds.isEmpty()) return -1
        val fCenter = (focusedLeft + focusedRight) / 2
        var bestOverlapIdx = -1
        var bestOverlapPx = 0
        var bestOverlapCenterDist = Int.MAX_VALUE

        var bestGapIdx = 0
        var bestGapPx = Int.MAX_VALUE
        var bestGapCenterDist = Int.MAX_VALUE

        for (i in candidateBounds.indices) {
            val (cLeft, cRight) = candidateBounds[i]
            val cCenter = (cLeft + cRight) / 2
            val centerDist = abs(cCenter - fCenter)
            val overlap = minOf(focusedRight, cRight) - maxOf(focusedLeft, cLeft)
            if (overlap > 0) {
                if (overlap > bestOverlapPx ||
                    (overlap == bestOverlapPx && centerDist < bestOverlapCenterDist)
                ) {
                    bestOverlapPx = overlap
                    bestOverlapCenterDist = centerDist
                    bestOverlapIdx = i
                }
            } else {
                val gap = -overlap
                if (gap < bestGapPx || (gap == bestGapPx && centerDist < bestGapCenterDist)) {
                    bestGapPx = gap
                    bestGapCenterDist = centerDist
                    bestGapIdx = i
                }
            }
        }
        return if (bestOverlapIdx >= 0) bestOverlapIdx else bestGapIdx
    }

    fun screenCenterX(view: View, tmpLoc: IntArray = IntArray(2)): Int {
        view.getLocationOnScreen(tmpLoc)
        return tmpLoc[0] + view.width / 2
    }

    fun screenHorizontalBounds(view: View, tmpLoc: IntArray = IntArray(2)): Pair<Int, Int> {
        view.getLocationOnScreen(tmpLoc)
        return tmpLoc[0] to (tmpLoc[0] + view.width.coerceAtLeast(1))
    }

    /**
     * Collects visible leaf-level focusable controls inside [container] (excluding full-screen or
     * scrolling wrapper `ViewGroup`s) and returns the cell in the nearest vertical band (`topmost`
     * for [View.FOCUS_DOWN], `bottommost` for [View.FOCUS_UP]) most directly aligned with [sourceView].
     */
    fun findAdjacentFocusableInContainer(
        container: View,
        sourceView: View,
        direction: Int
    ): View? {
        val raw = ArrayList<View>()
        container.addFocusables(raw, direction, View.FOCUSABLES_ALL)
        val candidates = raw.filter { v ->
            v !== sourceView &&
                v.isShown &&
                v.width > 0 &&
                v.height > 0 &&
                !isWrapperContainer(v)
        }
        if (candidates.isEmpty()) return null
        val tmp = IntArray(2)
        val (fLeft, fRight) = screenHorizontalBounds(sourceView, tmp)
        return pickNearestBandAdjacentView(candidates, direction, fLeft, fRight, tmp)
    }

    internal fun isWrapperContainer(view: View): Boolean {
        if (view is RecyclerView ||
            view is android.widget.ScrollView ||
            view is android.widget.HorizontalScrollView ||
            view is androidx.core.widget.NestedScrollView ||
            view is androidx.fragment.app.FragmentContainerView ||
            view is androidx.swiperefreshlayout.widget.SwipeRefreshLayout ||
            view.id == R.id.missa_radio_mini_player
        ) {
            return true
        }
        return false
    }

    internal fun pickNearestBandAdjacentView(
        views: List<View>,
        direction: Int,
        focusedLeft: Int,
        focusedRight: Int,
        tmpLoc: IntArray = IntArray(2)
    ): View? {
        if (views.isEmpty()) return null
        data class MeasuredView(
            val view: View,
            val left: Int,
            val right: Int,
            val top: Int,
            val bottom: Int
        )
        val measured = views.map { v ->
            v.getLocationOnScreen(tmpLoc)
            MeasuredView(
                view = v,
                left = tmpLoc[0],
                right = tmpLoc[0] + v.width.coerceAtLeast(1),
                top = tmpLoc[1],
                bottom = tmpLoc[1] + v.height.coerceAtLeast(1)
            )
        }
        val anchorY = if (direction == View.FOCUS_DOWN) {
            measured.minOf { it.top }
        } else {
            measured.maxOf { it.bottom }
        }
        val bandTolerancePx = 56
        val inBand = measured.filter { mv ->
            if (direction == View.FOCUS_DOWN) {
                abs(mv.top - anchorY) <= bandTolerancePx
            } else {
                abs(mv.bottom - anchorY) <= bandTolerancePx
            }
        }.ifEmpty { measured }

        val idx = pickBestAdjacentIndex(
            candidateBounds = inBand.map { it.left to it.right },
            focusedLeft = focusedLeft,
            focusedRight = focusedRight
        )
        return inBand.getOrNull(idx)?.view
    }

    /**
     * Chains deterministic horizontal `nextFocusLeftId` / `nextFocusRightId` across a list of
     * visible controls on a bar/deck so lateral D-Pad presses step strictly cell-by-cell without
     * stalling on wide spacers or jumping out to neighboring rows.
     */
    fun chainHorizontalFocusRing(
        controls: List<View>,
        clampStart: Boolean = true,
        clampEnd: Boolean = true
    ) {
        val visible = controls.filter { it.isShown && it.isFocusable }
        if (visible.isEmpty()) return
        for (v in visible) {
            if (v.id == View.NO_ID) {
                v.id = View.generateViewId()
            }
        }
        for (i in visible.indices) {
            val cur = visible[i]
            cur.nextFocusLeftId = when {
                i > 0 -> visible[i - 1].id
                clampStart -> cur.id
                else -> View.NO_ID
            }
            cur.nextFocusRightId = when {
                i < visible.lastIndex -> visible[i + 1].id
                clampEnd -> cur.id
                else -> View.NO_ID
            }
        }
    }

    fun isDescendantOf(child: View?, ancestor: View?): Boolean {
        if (child == null || ancestor == null) return false
        var cur: View? = child
        while (cur != null) {
            if (cur === ancestor) return true
            cur = cur.parent as? View
        }
        return false
    }

    enum class FocusSearchOutcome {
        RETURN_TARGET,
        RETURN_FOCUSED_ONLY,
        REQUEST_TARGET_AND_RETURN_FOCUSED,
        RETURN_NULL
    }

    fun resolveFocusSearchOutcome(
        sameAsFocused: Boolean,
        focusedStillAttached: Boolean,
        targetValidAndAttached: Boolean
    ): FocusSearchOutcome {
        if (sameAsFocused) return FocusSearchOutcome.RETURN_FOCUSED_ONLY
        if (!focusedStillAttached) {
            return if (targetValidAndAttached) {
                FocusSearchOutcome.REQUEST_TARGET_AND_RETURN_FOCUSED
            } else {
                FocusSearchOutcome.RETURN_FOCUSED_ONLY
            }
        }
        return if (targetValidAndAttached) {
            FocusSearchOutcome.RETURN_TARGET
        } else {
            FocusSearchOutcome.RETURN_NULL
        }
    }

    /**
     * Prevents `IllegalArgumentException: parameter must be a descendant of this view` in
     * Android's `ViewRootImpl$ViewPostImeInputStage.performFocusNavigation` and
     * `RecyclerView.focusSearch` whenever synchronous `scrollBy(...)` inside
     * `onInterceptFocusSearch` recycles/detaches [focused] (or [target]) from the window root:
     *
     * 1. If [focused] was detached from `decorRoot` during scrolling:
     *    - Directly focuses [target] (when valid & attached to `decorRoot`),
     *    - Returns [focused] (`result === focused`, non-null), which causes BOTH
     *      `RecyclerView.focusSearch` (`if (result != null) return result`) AND
     *      `ViewRootImpl.performFocusNavigation` (`if (v != null && v != focused)`) to exit
     *      immediately without calling `offsetDescendantRectToMyCoords` on the detached [focused]!
     * 2. If [focused] is still attached, returns [target] only when [target] is also attached to
     *    `decorRoot` (otherwise `null`).
     */
    fun safeFocusSearchReturn(
        containerView: View?,
        focused: View,
        target: View?,
        direction: Int = View.FOCUS_DOWN
    ): View? {
        if (target === focused) return focused
        val decorRoot = containerView?.rootView ?: focused.rootView
        val focusedStillAttached = focused.isAttachedToWindow && isDescendantOf(focused, decorRoot)
        val targetValidAndAttached = target != null &&
            target.isAttachedToWindow &&
            isDescendantOf(target, decorRoot)

        return when (
            resolveFocusSearchOutcome(
                sameAsFocused = false,
                focusedStillAttached = focusedStillAttached,
                targetValidAndAttached = targetValidAndAttached
            )
        ) {
            FocusSearchOutcome.REQUEST_TARGET_AND_RETURN_FOCUSED -> {
                target?.requestFocus(direction)
                focused
            }
            FocusSearchOutcome.RETURN_FOCUSED_ONLY -> focused
            FocusSearchOutcome.RETURN_TARGET -> target
            FocusSearchOutcome.RETURN_NULL -> null
        }
    }
}

/**
 * Column-aligned [GridLayoutManager] for MISSA TV 360 PLUS (`Voir tout` sheet, in-universe
 * and search grids).
 *
 * - Never wraps horizontally across row boundaries (`DPAD_LEFT` at col 0 / `DPAD_RIGHT` at col `N-1`).
 * - Preserves exact `spanIndex` column on `DPAD_UP` / `DPAD_DOWN`, including grids with full-span headers.
 * - Pre-scrolls off-screen target rows synchronously so AndroidX `onFocusSearchFailed` never jumps
 *   the cursor to column 0 or column `spanCount - 1`.
 */
class MissaAlignedGridLayoutManager(
    context: Context,
    spanCount: Int,
    var trapBottomEdge: Boolean = false,
    var leftBorderEscapeProvider: (() -> View?)? = null,
    var topBorderEscapeProvider: ((View) -> View?)? = null,
    /**
     * Révéler la tuile focalisée par un défilement immédiat, et seulement si elle dépasse.
     * Par défaut, RecyclerView anime un défilement en plus de celui déjà fait par la
     * recherche de focus : les deux se superposent et la grille « saccade ».
     */
    var instantReveal: Boolean = false
) : GridLayoutManager(context, spanCount) {

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean
    ): Boolean {
        if (!instantReveal) return super.requestChildRectangleOnScreen(parent, child, rect, immediate, focusedChildVisible)
        val top = parent.paddingTop
        val bottom = parent.height - parent.paddingBottom
        val childTop = getDecoratedTop(child)
        val childBottom = getDecoratedBottom(child)
        val dy = when {
            childTop < top -> childTop - top
            childBottom > bottom -> childBottom - bottom
            else -> 0
        }
        if (dy == 0) return false
        parent.scrollBy(0, dy)
        return true
    }

    private var attachedRecyclerView: RecyclerView? = null

    override fun onAttachedToWindow(view: RecyclerView?) {
        super.onAttachedToWindow(view)
        attachedRecyclerView = view
    }

    override fun onDetachedFromWindow(view: RecyclerView?, recycler: RecyclerView.Recycler?) {
        attachedRecyclerView = null
        super.onDetachedFromWindow(view, recycler)
    }

    override fun onInterceptFocusSearch(focused: View, direction: Int): View? {
        val rawTarget = computeInterceptedGridFocusTarget(focused, direction)
        return MissaTvFocusHelper.safeFocusSearchReturn(attachedRecyclerView, focused, rawTarget, direction)
    }

    private fun computeInterceptedGridFocusTarget(focused: View, direction: Int): View? {
        if (itemCount <= 0) return null
        val itemView = findContainingItemView(focused) ?: return null
        val fromPos = getPosition(itemView)
        if (fromPos == RecyclerView.NO_POSITION) return null

        val spans = spanCount.coerceAtLeast(1)
        val effectiveDir = if (isLayoutRTL) {
            when (direction) {
                View.FOCUS_RIGHT -> View.FOCUS_LEFT
                View.FOCUS_LEFT -> View.FOCUS_RIGHT
                else -> direction
            }
        } else {
            direction
        }

        val lookup = spanSizeLookup
        val currentSpanIndex = lookup.getSpanIndex(fromPos, spans)
        val currentSpanSize = lookup.getSpanSize(fromPos)
        val currentGroup = lookup.getSpanGroupIndex(fromPos, spans)

        when (effectiveDir) {
            View.FOCUS_LEFT -> {
                if (currentSpanIndex == 0) {
                    val escape = leftBorderEscapeProvider?.invoke()
                        ?.takeIf { it.isShown && it.isFocusable }
                    return escape ?: itemView
                }
                val prevPos = fromPos - 1
                if (prevPos < 0 || lookup.getSpanGroupIndex(prevPos, spans) != currentGroup) {
                    return itemView
                }
                return resolveAndFocusPosition(prevPos, itemView, verticalDelta = 0)
            }

            View.FOCUS_RIGHT -> {
                if (currentSpanIndex + currentSpanSize >= spans || fromPos + 1 >= itemCount) {
                    return itemView
                }
                val nextPos = fromPos + 1
                if (lookup.getSpanGroupIndex(nextPos, spans) != currentGroup) {
                    return itemView
                }
                return resolveAndFocusPosition(nextPos, itemView, verticalDelta = 0)
            }

            View.FOCUS_UP -> {
                val targetPos = findPositionInAdjacentGroup(
                    fromPos = fromPos,
                    targetSpanIndex = currentSpanIndex,
                    spans = spans,
                    step = -1
                )
                if (targetPos < 0) {
                    topBorderEscapeProvider?.invoke(itemView)
                        ?.takeIf { it.isShown && it.isFocusable }
                        ?.let { return it }
                    return null
                }
                return resolveAndFocusPosition(targetPos, itemView, verticalDelta = -1)
            }

            View.FOCUS_DOWN -> {
                val targetPos = findPositionInAdjacentGroup(
                    fromPos = fromPos,
                    targetSpanIndex = currentSpanIndex,
                    spans = spans,
                    step = +1
                )
                if (targetPos < 0) {
                    return if (trapBottomEdge) itemView else null
                }
                return resolveAndFocusPosition(targetPos, itemView, verticalDelta = +1)
            }
        }
        return null
    }

    override fun onFocusSearchFailed(
        focused: View,
        focusDirection: Int,
        recycler: RecyclerView.Recycler,
        state: RecyclerView.State
    ): View? {
        return onInterceptFocusSearch(focused, focusDirection)
    }

    /**
     * Finds the adapter position in the immediate next (`step = +1`) or previous (`step = -1`)
     * grid row (`spanGroupIndex`) covering or closest to [targetSpanIndex].
     */
    internal fun findPositionInAdjacentGroup(
        fromPos: Int,
        targetSpanIndex: Int,
        spans: Int,
        step: Int
    ): Int {
        val lookup = spanSizeLookup
        val startGroup = lookup.getSpanGroupIndex(fromPos, spans)
        var cursor = fromPos + step
        var targetGroup: Int? = null
        var bestPos = -1
        var bestDist = Int.MAX_VALUE

        while (cursor in 0 until itemCount) {
            val g = lookup.getSpanGroupIndex(cursor, spans)
            if (g == startGroup) {
                cursor += step
                continue
            }
            if (targetGroup == null) {
                targetGroup = g
            }
            if (g != targetGroup) break

            val sIdx = lookup.getSpanIndex(cursor, spans)
            val sSize = lookup.getSpanSize(cursor)
            if (targetSpanIndex in sIdx until (sIdx + sSize)) {
                return cursor
            }
            val dist = minOf(abs(targetSpanIndex - sIdx), abs(targetSpanIndex - (sIdx + sSize - 1)))
            if (dist < bestDist) {
                bestDist = dist
                bestPos = cursor
            }
            cursor += step
        }
        return bestPos
    }

    private fun isSelectableGridChild(view: View): Boolean {
        if (view.isFocusable) return true
        // Skip non-interactive section headers while allowing clickable cards in Emulator/touch mode
        if (view.isClickable) {
            view.isFocusable = true
            view.isFocusableInTouchMode = true
            return true
        }
        return false
    }

    private fun resolveAndFocusPosition(
        targetPos: Int,
        fallbackItemView: View,
        verticalDelta: Int
    ): View? {
        val rv = attachedRecyclerView
        findViewByPosition(targetPos)?.let { existing ->
            if (isSelectableGridChild(existing)) {
                if (rv != null && verticalDelta != 0) {
                    ensureGridRowVisible(rv, existing)
                }
                return existing
            }
        }

        if (rv != null && verticalDelta != 0) {
            val stepPx = (getDecoratedMeasuredHeight(fallbackItemView).coerceAtLeast(120)) * verticalDelta
            var attempts = 0
            while (findViewByPosition(targetPos) == null && attempts < 4) {
                if (!rv.canScrollVertically(verticalDelta)) break
                rv.scrollBy(0, stepPx)
                attempts++
            }
            findViewByPosition(targetPos)?.let { revealed ->
                if (isSelectableGridChild(revealed)) {
                    ensureGridRowVisible(rv, revealed)
                    return revealed
                }
                // Target position was a non-focusable section header row (e.g., a section header):
                // step one more group in the same vertical direction, or escape upward if at group 0.
                val lookup = spanSizeLookup
                val spans = spanCount.coerceAtLeast(1)
                val targetSpan = lookup.getSpanIndex(getPosition(fallbackItemView).coerceAtLeast(0), spans)
                val afterHeader = findPositionInAdjacentGroup(targetPos, targetSpan, spans, verticalDelta)
                if (afterHeader < 0 && verticalDelta < 0) {
                    topBorderEscapeProvider?.invoke(fallbackItemView)
                        ?.takeIf { it.isShown && it.isFocusable }
                        ?.let { return it }
                    return null
                }
                if (afterHeader in 0 until itemCount) {
                    if (findViewByPosition(afterHeader) == null && rv.canScrollVertically(verticalDelta)) {
                        rv.scrollBy(0, stepPx)
                    }
                    findViewByPosition(afterHeader)?.takeIf { isSelectableGridChild(it) }?.let {
                        ensureGridRowVisible(rv, it)
                        return it
                    }
                }
            }
        }
        return fallbackItemView
    }

    private fun ensureGridRowVisible(rv: RecyclerView, item: View) {
        val topLimit = rv.paddingTop + 8
        val bottomLimit = rv.height - rv.paddingBottom - 8
        val itemTop = getDecoratedTop(item)
        val itemBottom = getDecoratedBottom(item)
        val dy = when {
            itemTop < topLimit -> itemTop - topLimit
            itemBottom > bottomLimit -> itemBottom - bottomLimit
            else -> 0
        }
        if (dy != 0) {
            rv.scrollBy(0, dy)
        }
    }
}

/**
 * Strictly adjacent cell-to-cell vertical [LinearLayoutManager] for universe & search master lists
 * (`MediaUniverseFragment` and `SearchFragment`).
 *
 * Guarantees that pressing `DPAD_DOWN` / `DPAD_UP` always correlates cursor movement to the
 * immediately adjacent cell directly below or above the currently focused cell's live screen
 * horizontal bounds `[focusedLeft, focusedRight]`.
 */
class MissaVerticalUniverseLayoutManager(
    context: Context
) : LinearLayoutManager(context, VERTICAL, false) {

    private var attachedRecyclerView: RecyclerView? = null
    private val tmpLoc = IntArray(2)

    /**
     * Breathing room left above and below a row that had to be framed back into the
     * viewport. Small on purpose: it is a margin, not a scroll zone (see below).
     */
    private val frameMargin: Int

    init {
        frameMargin = (8 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
    }

    override fun onAttachedToWindow(view: RecyclerView?) {
        super.onAttachedToWindow(view)
        attachedRecyclerView = view
    }

    override fun onDetachedFromWindow(view: RecyclerView?, recycler: RecyclerView.Recycler?) {
        attachedRecyclerView = null
        super.onDetachedFromWindow(view, recycler)
    }

    override fun onInterceptFocusSearch(focused: View, direction: Int): View? {
        val rv = attachedRecyclerView
        if (direction != View.FOCUS_DOWN && direction != View.FOCUS_UP) {
            val delegated = super.onInterceptFocusSearch(focused, direction)
            return MissaTvFocusHelper.safeFocusSearchReturn(rv, focused, delegated, direction)
        }
        if (rv == null) return null
        val rowView = findContainingItemView(focused)
            ?: return MissaTvFocusHelper.safeFocusSearchReturn(rv, focused, null, direction)
        val currentRowPos = getPosition(rowView)
        if (currentRowPos == RecyclerView.NO_POSITION) {
            return MissaTvFocusHelper.safeFocusSearchReturn(rv, focused, null, direction)
        }

        val resolved = computeInterceptedVerticalTarget(rv, rowView, currentRowPos, focused, direction)
        return MissaTvFocusHelper.safeFocusSearchReturn(rv, focused, resolved, direction)
    }

    private fun computeInterceptedVerticalTarget(
        rv: RecyclerView,
        rowView: View,
        currentRowPos: Int,
        focused: View,
        direction: Int
    ): View? {
        val (focusedLeft, focusedRight) = MissaTvFocusHelper.screenHorizontalBounds(focused, tmpLoc)

        // 1. Check intra-row vertical navigation first (decks, hero controls, embedded grids/tracklists, or header buttons)
        findIntraRowVerticalTarget(rv, rowView, focused, direction, focusedLeft, focusedRight)?.let { intra ->
            ensureDescendantVisibleVertically(rv, intra, focused)
            return intra
        }

        // 2. Scan adjacent top-level rows in masterRecycler strictly one row at a time
        val step = if (direction == View.FOCUS_DOWN) +1 else -1
        var candidatePos = currentRowPos + step
        while (candidatePos in 0 until itemCount) {
            val nextRowView = bringRowIntoViewport(rv, candidatePos, step, focused)
            if (nextRowView != null) {
                val alignedTarget = findAlignedTargetInRow(nextRowView, direction, focusedLeft, focusedRight)
                if (alignedTarget != null) {
                    ensureDescendantVisibleVertically(rv, alignedTarget, focused)
                    return alignedTarget
                }
            }
            candidatePos += step
        }

        // 3. Top/bottom boundary handling
        return if (direction == View.FOCUS_UP) {
            // If Row 0 (Hero banner / top console) is still partially clipped above the viewport,
            // reveal it completely to `top = 0` before leaving `masterRecycler`!
            if (currentRowPos == 0) {
                val topHiddenDelta = getDecoratedTop(rowView) - rv.paddingTop
                if (topHiddenDelta < -4 && rv.canScrollVertically(-1)) {
                    rv.scrollBy(0, topHiddenDelta)
                    return focused
                }
            } else if (rv.canScrollVertically(-1)) {
                rv.scrollToPosition(0)
            }
            // Escape cleanly upward to the adjacent cell in sticky filter bar or top navigation bar
            val root = rv.rootView as? ViewGroup
            val stickyBar = root?.findViewById<View>(R.id.universe_sticky_filter_bar)
            if (stickyBar != null && stickyBar.isShown) {
                MissaTvFocusHelper.findAdjacentFocusableInContainer(stickyBar, focused, View.FOCUS_UP)
                    ?.let { return it }
            }
            val topShell = root?.findViewById<View>(R.id.missa_top_shell)
            if (topShell != null && topShell.isShown) {
                MissaTvFocusHelper.findAdjacentFocusableInContainer(topShell, focused, View.FOCUS_UP)
                    ?.let { return it }
            }
            null
        } else {
            // At the bottom-most row: step down into the adjacent cell of the persistent Radio/Music bar if visible
            val root = rv.rootView as? ViewGroup
            val miniPlayer = root?.findViewById<View>(R.id.missa_radio_mini_player)
            if (miniPlayer != null && miniPlayer.isShown) {
                MissaTvFocusHelper.findAdjacentFocusableInContainer(miniPlayer, focused, View.FOCUS_DOWN)
                    ?: focused
            } else {
                focused
            }
        }
    }

    override fun onFocusSearchFailed(
        focused: View,
        focusDirection: Int,
        recycler: RecyclerView.Recycler,
        state: RecyclerView.State
    ): View? {
        if (focusDirection == View.FOCUS_DOWN || focusDirection == View.FOCUS_UP) {
            return onInterceptFocusSearch(focused, focusDirection)
        }
        return super.onFocusSearchFailed(focused, focusDirection, recycler, state)
    }

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean
    ): Boolean {
        val pos = getPosition(child)
        val topLimit = parent.paddingTop
        // 4.9.5 (audit TV) : le mini-lecteur (radio / musique) recouvre le bas de la liste. Sa
        // hauteur est retirée de la zone visible, sinon la rangée choisie finissait dessous.
        val bottomLimit = parent.height - parent.paddingBottom - bottomObstruction(parent)

        // Whenever focus lands on Row 0 (HeroCarousel / MusicDeck / CompactBanner),
        // ALWAYS restore Row 0 completely to `top = paddingTop` so the banner is never half-hidden!
        if (pos == 0) {
            val dy = getDecoratedTop(child) - topLimit
            if (dy < 0 && parent.canScrollVertically(-1)) {
                if (immediate || MissaTvFocusHelper.isFastNavigating) parent.scrollBy(0, dy) else parent.smoothScrollBy(0, dy)
                return true
            }
        } else if (pos > 0) {
            // Ensure the entire focused row (including its section title header) is cleanly framed,
            // and avoid leaving Row 0 awkwardly cut in half when scrolling down if vertical range permits.
            val rowTop = getDecoratedTop(child)
            val rowBottom = getDecoratedBottom(child)
            val rowHeight = rowBottom - rowTop
            val viewportHeight = (bottomLimit - topLimit).coerceAtLeast(1)
            val fitsWithMargin = rowHeight <= viewportHeight - 2 * frameMargin

            // AUDIT (2026-11-05): the framework asks every parent to reveal the newly focused
            // view, so this runs on a DPAD_LEFT/RIGHT press too, not only up and down. The old
            // test was `rowTop < topLimit + 8`, which also caught a row sitting fully visible
            // inside that 8px band: each press then nudged the whole page by a few pixels, up
            // or down, although nothing was hidden. Only a row really cut by the viewport may
            // move the page now; a row that fits and is visible stays exactly where it is.
            // 4.9.5 (audit TV) : une rangée qui descend dans le dernier tiers de l'écran remonte
            // vers le haut (à ~1/5 de la hauteur) : on voit ce qui suit, au lieu d'une rangée
            // collée en bas avec le titre de la suivante caché.
            val lowerBand = bottomLimit - viewportHeight / 3
            val inLowerBand = fitsWithMargin && rowBottom > lowerBand && rowTop > topLimit + viewportHeight / 5
            if (fitsWithMargin && rowTop >= topLimit && rowBottom <= bottomLimit && !inLowerBand) {
                return false
            }

            var dy = when {
                fitsWithMargin && rowTop < topLimit -> rowTop - (topLimit + frameMargin)
                inLowerBand -> rowTop - (topLimit + viewportHeight / 5)
                fitsWithMargin && rowBottom > bottomLimit -> rowBottom - (bottomLimit - frameMargin)
                else -> 0
            }

            val heroView = findViewByPosition(0)
            if (heroView != null && heroView.findViewById<View>(R.id.hero_viewpager) != null) {
                val hTop = getDecoratedTop(heroView)
                val hBottom = getDecoratedBottom(heroView)
                if (hTop < topLimit && hBottom > topLimit && parent.canScrollVertically(1)) {
                    val tuckHeroDy = hBottom - topLimit
                    if (rowTop - tuckHeroDy >= topLimit) {
                        dy = maxOf(dy, tuckHeroDy)
                    }
                }
            }

            if (dy != 0 && parent.canScrollVertically(if (dy > 0) 1 else -1)) {
                if (immediate || MissaTvFocusHelper.isFastNavigating) parent.scrollBy(0, dy) else parent.smoothScrollBy(0, dy)
                return true
            }
        }
        return super.requestChildRectangleOnScreen(parent, child, rect, immediate, focusedChildVisible)
    }

    /** Hauteur du bas de la liste cachée par le mini-lecteur, 0 s'il n'est pas affiché. */
    private fun bottomObstruction(rv: RecyclerView): Int {
        val mini = (rv.rootView as? ViewGroup)?.findViewById<View>(R.id.missa_radio_mini_player)
        if (mini == null || !mini.isShown) return 0
        val rvLoc = IntArray(2)
        val miniLoc = IntArray(2)
        rv.getLocationOnScreen(rvLoc)
        mini.getLocationOnScreen(miniLoc)
        val rvBottom = rvLoc[1] + rv.height
        return (rvBottom - miniLoc[1]).coerceIn(0, rv.height / 3)
    }

    private fun findIntraRowVerticalTarget(
        masterRv: RecyclerView,
        rowView: View,
        focused: View,
        direction: Int,
        focusedLeft: Int,
        focusedRight: Int
    ): View? {
        // Case A: Focused is a row header action button (`Voir tout` / `Tout effacer` / `Masquer`)
        if (focused.id == R.id.row_see_all_button ||
            focused.id == R.id.resume_clear_all_btn ||
            focused.id == R.id.music_playlist_close_btn
        ) {
            if (direction == View.FOCUS_DOWN) {
                val childRv = findPrimaryChildRecycler(rowView)
                if (childRv != null) {
                    return pickAlignedCardFromChildRecycler(childRv, direction, focusedLeft, focusedRight)
                }
            }
            // For FOCUS_UP on header button, return null so Step 2 moves to the row above
            return null
        }

        // Case B: Focused is inside a child RecyclerView of this row
        val containingChildRv = findAncestorChildRecycler(focused, rowView)
        if (containingChildRv != null) {
            val lm = containingChildRv.layoutManager
            if (lm is LinearLayoutManager && lm.orientation == HORIZONTAL) {
                // When pressing UP from a card directly beneath this row's `Voir tout` / `Tout effacer` button,
                // visit that adjacent header button; all other columns step straight to the row above.
                if (direction == View.FOCUS_UP) {
                    findOverlappingRowHeaderButton(rowView, focusedLeft, focusedRight)?.let { return it }
                }
                return null
            }
            if (lm is MissaAlignedGridLayoutManager) {
                val itemView = lm.findContainingItemView(focused) ?: return null
                val fromPos = lm.getPosition(itemView)
                if (fromPos == RecyclerView.NO_POSITION) return null
                val spans = lm.spanCount.coerceAtLeast(1)
                val spanIdx = lm.spanSizeLookup.getSpanIndex(fromPos, spans)
                val step = if (direction == View.FOCUS_DOWN) +1 else -1
                val nextGridPos = lm.findPositionInAdjacentGroup(fromPos, spanIdx, spans, step)
                if (nextGridPos !in 0 until lm.itemCount) return null
                lm.findViewByPosition(nextGridPos)?.let { return it }
                val stepY = itemView.height.coerceAtLeast(140) * step
                if (masterRv.canScrollVertically(step)) {
                    masterRv.scrollBy(0, stepY)
                }
                return lm.findViewByPosition(nextGridPos)
            }
            if (lm is LinearLayoutManager && lm.orientation == VERTICAL) {
                val itemView = lm.findContainingItemView(focused) ?: return null
                val fromPos = lm.getPosition(itemView)
                if (fromPos == RecyclerView.NO_POSITION) return null
                val step = if (direction == View.FOCUS_DOWN) +1 else -1
                val nextPos = fromPos + step
                if (nextPos !in 0 until lm.itemCount) {
                    if (direction == View.FOCUS_UP) {
                        findOverlappingRowHeaderButton(rowView, focusedLeft, focusedRight)?.let { return it }
                    }
                    return null
                }
                lm.findViewByPosition(nextPos)?.let { return it }
                val stepY = itemView.height.coerceAtLeast(64) * step
                if (containingChildRv.canScrollVertically(step)) {
                    containingChildRv.scrollBy(0, stepY)
                } else if (masterRv.canScrollVertically(step)) {
                    masterRv.scrollBy(0, stepY)
                }
                return lm.findViewByPosition(nextPos)
            }
        }

        // Case C: Composite non-rail rows (HeroCarousel, MusicDeck, RadioDeck, EmptyOrError)
        if (rowView is ViewGroup && findPrimaryChildRecycler(rowView) == null) {
            focused.getLocationOnScreen(tmpLoc)
            val focusedTop = tmpLoc[1]
            val focusedBottom = focusedTop + focused.height

            val candidates = ArrayList<View>()
            rowView.addFocusables(candidates, direction, View.FOCUSABLES_ALL)
            val directionalCandidates = candidates.filter { cand ->
                if (cand === focused || !cand.isShown || MissaTvFocusHelper.isWrapperContainer(cand)) {
                    return@filter false
                }
                cand.getLocationOnScreen(tmpLoc)
                val cTop = tmpLoc[1]
                val cBottom = cTop + cand.height
                if (direction == View.FOCUS_DOWN) {
                    cTop >= focusedBottom - 8
                } else {
                    cBottom <= focusedTop + 8
                }
            }
            if (directionalCandidates.isNotEmpty()) {
                return MissaTvFocusHelper.pickNearestBandAdjacentView(
                    views = directionalCandidates,
                    direction = direction,
                    focusedLeft = focusedLeft,
                    focusedRight = focusedRight,
                    tmpLoc = tmpLoc
                )
            }
            val ff = FocusFinder.getInstance().findNextFocus(rowView, focused, direction)
            if (ff != null && ff !== focused && !MissaTvFocusHelper.isWrapperContainer(ff)) {
                return ff
            }
        }
        return null
    }

    private fun findOverlappingRowHeaderButton(
        rowView: View,
        focusedLeft: Int,
        focusedRight: Int
    ): View? {
        if (rowView !is ViewGroup) return null
        val headerIds = intArrayOf(
            R.id.row_see_all_button,
            R.id.resume_clear_all_btn,
            R.id.music_playlist_close_btn
        )
        for (id in headerIds) {
            val btn = rowView.findViewById<View>(id) ?: continue
            if (!btn.isShown || !btn.isFocusable || btn.width <= 0) continue
            val (bLeft, bRight) = MissaTvFocusHelper.screenHorizontalBounds(btn, tmpLoc)
            val overlap = minOf(focusedRight, bRight) - maxOf(focusedLeft, bLeft)
            if (overlap > 0) {
                return btn
            }
        }
        return null
    }

    private fun bringRowIntoViewport(
        rv: RecyclerView,
        targetPos: Int,
        step: Int,
        focused: View
    ): View? {
        val incrementalStepPx = 96 * step
        var attempts = 0
        while (findViewByPosition(targetPos) == null && attempts < 8) {
            if (!rv.canScrollVertically(step)) break
            rv.scrollBy(0, incrementalStepPx)
            attempts++
        }
        val rowView = findViewByPosition(targetPos) ?: return null
        val topLimit = rv.paddingTop
        val bottomLimit = rv.height - rv.paddingBottom
        val rowTop = getDecoratedTop(rowView)
        val rowBottom = getDecoratedBottom(rowView)
        val minRevealPx = minOf((rowBottom - rowTop).coerceAtLeast(1), 96)

        // Reveal just enough of `targetPos` during focusSearch so its child cards are laid out,
        // without unnecessarily pushing `focused` out of the RecyclerView before focus handoff.
        val dy = when {
            targetPos == 0 && step < 0 && rowTop < topLimit -> rowTop - topLimit
            step > 0 && rowTop > bottomLimit - minRevealPx -> rowTop - (bottomLimit - minRevealPx)
            step < 0 && rowBottom < topLimit + minRevealPx -> rowBottom - (topLimit + minRevealPx)
            else -> 0
        }
        if (dy != 0 && rv.canScrollVertically(step)) {
            val maxSafeDy = computeMaxScrollKeepingFocusedAttached(rv, focused, dy)
            if (maxSafeDy != 0) {
                rv.scrollBy(0, maxSafeDy)
            }
        }
        return findViewByPosition(targetPos) ?: rowView
    }

    private fun computeMaxScrollKeepingFocusedAttached(
        rv: RecyclerView,
        focused: View,
        desiredDy: Int
    ): Int {
        val focusedRow = findContainingItemView(focused) ?: return desiredDy
        return if (desiredDy > 0) {
            // Keep at least 16px of focusedRow inside viewport if possible
            val safeMax = (getDecoratedBottom(focusedRow) - rv.paddingTop - 16).coerceAtLeast(0)
            if (safeMax > 0) minOf(desiredDy, safeMax) else desiredDy
        } else {
            val safeMin = (getDecoratedTop(focusedRow) - (rv.height - rv.paddingBottom - 16)).coerceAtMost(0)
            if (safeMin < 0) maxOf(desiredDy, safeMin) else desiredDy
        }
    }

    private fun ensureDescendantVisibleVertically(rv: RecyclerView, target: View, focused: View) {
        val rect = Rect(0, 0, target.width, target.height)
        if (MissaTvFocusHelper.isDescendantOf(target, rv)) {
            rv.offsetDescendantRectToMyCoords(target, rect)
            val topMargin = rv.paddingTop + 12
            val bottomMargin = rv.height - rv.paddingBottom - 12
            val dy = when {
                rect.top < topMargin -> rect.top - topMargin
                rect.bottom > bottomMargin -> rect.bottom - bottomMargin
                else -> 0
            }
            if (dy != 0) {
                val safeDy = computeMaxScrollKeepingFocusedAttached(rv, focused, dy)
                if (safeDy != 0) {
                    rv.scrollBy(0, safeDy)
                }
            }
        }
    }

    private fun findAlignedTargetInRow(
        rowView: View,
        direction: Int,
        focusedLeft: Int,
        focusedRight: Int
    ): View? {
        // When entering from ABOVE in the far-right column directly over `Voir tout` / `Tout effacer`,
        // visit that immediately adjacent header button first; all other columns land directly on the aligned card.
        if (direction == View.FOCUS_DOWN) {
            findOverlappingRowHeaderButton(rowView, focusedLeft, focusedRight)?.let { return it }
        }
        val childRv = findPrimaryChildRecycler(rowView)
        if (childRv != null && childRv.isShown) {
            pickAlignedCardFromChildRecycler(childRv, direction, focusedLeft, focusedRight)?.let { return it }
        }
        if (rowView is ViewGroup) {
            val focusables = ArrayList<View>()
            rowView.addFocusables(focusables, direction, View.FOCUSABLES_ALL)
            val valid = focusables.filter {
                it.isShown &&
                    !MissaTvFocusHelper.isWrapperContainer(it) &&
                    it.id != R.id.row_see_all_button &&
                    it.id != R.id.resume_clear_all_btn
            }.ifEmpty {
                focusables.filter { it.isShown && !MissaTvFocusHelper.isWrapperContainer(it) }
            }
            return MissaTvFocusHelper.pickNearestBandAdjacentView(
                views = valid,
                direction = direction,
                focusedLeft = focusedLeft,
                focusedRight = focusedRight,
                tmpLoc = tmpLoc
            )
        }
        return rowView.takeIf { it.isFocusable && it.isShown }
    }

    private fun pickAlignedCardFromChildRecycler(
        childRv: RecyclerView,
        direction: Int,
        focusedLeft: Int,
        focusedRight: Int
    ): View? {
        val lm = childRv.layoutManager ?: return null
        val visibleCards = ArrayList<View>(lm.childCount)
        for (i in 0 until lm.childCount) {
            val child = lm.getChildAt(i) ?: continue
            if (!child.isShown) continue
            if (!child.isFocusable && child.isClickable) {
                child.isFocusable = true
                child.isFocusableInTouchMode = true
            }
            if (child.isFocusable) {
                visibleCards.add(child)
            }
        }
        if (visibleCards.isEmpty()) return null
        return if (lm is GridLayoutManager || (lm is LinearLayoutManager && lm.orientation == VERTICAL)) {
            MissaTvFocusHelper.pickNearestBandAdjacentView(
                views = visibleCards,
                direction = direction,
                focusedLeft = focusedLeft,
                focusedRight = focusedRight,
                tmpLoc = tmpLoc
            )
        } else {
            val bounds = visibleCards.map { MissaTvFocusHelper.screenHorizontalBounds(it, tmpLoc) }
            val idx = MissaTvFocusHelper.pickBestAdjacentIndex(bounds, focusedLeft, focusedRight)
            visibleCards.getOrNull(idx)
        }
    }

    private fun findPrimaryChildRecycler(rowView: View): RecyclerView? {
        if (rowView is RecyclerView) return rowView
        if (rowView !is ViewGroup) return null
        val knownIds = intArrayOf(
            R.id.row_child_recycler,
            R.id.resume_recycler,
            R.id.hub_shortcuts_recycler,
            R.id.search_grid_recycler,
            R.id.music_playlist_tracks_recycler,
            R.id.home_child_recyclerview
        )
        for (id in knownIds) {
            rowView.findViewById<RecyclerView>(id)?.let { return it }
        }
        for (i in 0 until rowView.childCount) {
            val c = rowView.getChildAt(i)
            if (c is RecyclerView) return c
        }
        return null
    }

    private fun findAncestorChildRecycler(view: View, stopAtRowView: View): RecyclerView? {
        var cur: View? = view
        while (cur != null && cur !== stopAtRowView) {
            if (cur is RecyclerView) return cur
            cur = cur.parent as? View
        }
        return null
    }

    private fun isDescendantOf(child: View, ancestor: View): Boolean {
        var cur: View? = child
        while (cur != null) {
            if (cur === ancestor) return true
            cur = cur.parent as? View
        }
        return false
    }
}
