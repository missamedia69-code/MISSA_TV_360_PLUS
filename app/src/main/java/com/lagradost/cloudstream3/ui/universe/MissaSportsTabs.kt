package com.lagradost.cloudstream3.ui.universe

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute

/**
 * 4.9.8 : les deux onglets de l'univers Sport, identiques sur ses deux écrans :
 * « Matchs en direct » (programme des matchs, avec les matchs en cours) et « Toutes les
 * diffusions » (chaînes et contenus des extensions de sport).
 *
 * Avant, l'univers s'ouvrait sur le programme et « Toutes les diffusions » n'était qu'un
 * petit bouton texte en haut à droite : un simple utilisateur ne le voyait pas.
 */
object MissaSportsTabs {

    enum class Tab { LIVE, STREAMS }

    /**
     * Remplit [container] avec les deux onglets, [selected] mis en avant. [liveCount] > 0
     * ajoute le nombre de matchs en cours au premier. Toucher l'onglet déjà affiché ne fait rien.
     */
    fun build(
        container: LinearLayout,
        selected: Tab,
        liveCount: Int,
        onLive: () -> Unit,
        onStreams: () -> Unit,
    ) {
        val ctx = container.context
        val d = ctx.resources.displayMetrics.density
        container.removeAllViews()
        container.background = GradientDrawable().apply {
            cornerRadius = 999f
            setColor(ctx.colorFromAttribute(R.attr.missaSurfaceElevated))
            setStroke((1 * d).toInt(), ctx.colorFromAttribute(R.attr.missaStrokeSubtle))
        }
        val inset = (3 * d).toInt()
        container.setPadding(inset, inset, inset, inset)

        fun segment(label: String, on: Boolean, click: () -> Unit) = TextView(ctx).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            minHeight = (36 * d).toInt()
            setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0)
            isFocusable = true
            isClickable = true
            isSelected = on
            contentDescription = label
            background = GradientDrawable().apply {
                cornerRadius = 999f
                setColor(if (on) ctx.colorFromAttribute(R.attr.missaAccentPrimary) else 0)
            }
            setTextColor(
                if (on) ctx.colorFromAttribute(R.attr.missaOnAccentPrimary)
                else ctx.colorFromAttribute(R.attr.textColor)
            )
            setOnClickListener { if (!on) click() }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        val liveLabel = if (liveCount > 0) ctx.getString(R.string.missa_sports_tab_live_n, liveCount)
        else ctx.getString(R.string.missa_sports_tab_live)
        container.addView(segment(liveLabel, selected == Tab.LIVE, onLive))
        container.addView(segment(ctx.getString(R.string.missa_sports_all_streams), selected == Tab.STREAMS, onStreams))
    }
}
