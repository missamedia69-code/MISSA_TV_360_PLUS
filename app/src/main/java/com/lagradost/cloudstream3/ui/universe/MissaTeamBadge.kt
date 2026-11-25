package com.lagradost.cloudstream3.ui.universe

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import coil3.request.error
import coil3.request.placeholder
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import java.text.Normalizer
import java.util.Locale

/**
 * 4.9.5 : écusson de remplacement pour une équipe sans logo (initiales sur un rond coloré).
 *
 * Avant, un club sans logo chez ESPN (beaucoup de clubs africains : CR Belouizdad, AS Douanes…)
 * gardait l'image de la carte recyclée juste avant : un match Belouizdad – Douanes s'affichait
 * avec les logos de Galatasaray et d'Aston Villa. Maintenant l'image est toujours remplacée :
 * par le vrai logo s'il existe et se charge, sinon par ces initiales.
 */
class MissaTeamBadge(private val initials: String, color: Int?) : Drawable() {

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // Couleur du club si elle est connue et pas « vide » (noir ou blanc), sinon gris.
        val c = color?.takeIf { it != Color.BLACK && it != Color.WHITE && Color.alpha(it) > 0 } ?: 0xFF3A3F4B.toInt()
        this.color = ColorUtils.blendARGB(c, Color.BLACK, 0.15f)
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = 0x55FFFFFF
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val r = minOf(b.width(), b.height()) / 2f
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        canvas.drawCircle(cx, cy, r, bg)
        ring.strokeWidth = r * 0.07f
        canvas.drawCircle(cx, cy, r - ring.strokeWidth / 2, ring)
        text.textSize = r * (if (initials.length >= 3) 0.62f else 0.78f)
        val y = cy - (text.descent() + text.ascent()) / 2
        canvas.drawText(initials, cx, y, text)
    }

    override fun setAlpha(alpha: Int) {
        bg.alpha = alpha
        text.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bg.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private val noise = setOf("fc", "cf", "sc", "ac", "as", "cr", "us", "rc", "cs", "afc", "club", "de", "la", "le", "les", "du", "the")

        /** « CR Belouizdad » → « CRB », « Douanes » → « DOU », « Paris Saint-Germain » → « PSG ». */
        fun initialsOf(name: String): String {
            val clean = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            val words = clean.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotBlank() }
            if (words.isEmpty()) return "?"
            val significant = words.filter { it.lowercase(Locale.ROOT) !in noise }
            return when {
                words.size >= 2 && significant.size >= 2 -> significant.take(3).joinToString("") { it.take(1) }
                // « CR Belouizdad » → CRB ; « Azam FC » → AZA (le mot utile vient en premier).
                significant.size == 1 && words.size >= 2 && words.first() != significant.first() ->
                    (words.first().take(if (words.first().length <= 3) words.first().length else 1) +
                        significant.first().take(1)).take(3)
                else -> (significant.firstOrNull() ?: words.first()).take(3)
            }.uppercase(Locale.ROOT)
        }

        /**
         * Affiche le logo d'une équipe : l'écusson d'initiales tout de suite (efface l'image de la
         * carte recyclée), puis le vrai logo s'il existe et se charge.
         */
        fun bind(view: ImageView, name: String, logo: String?, color: Int?) {
            val badge = MissaTeamBadge(initialsOf(name), color)
            view.setImageDrawable(badge)
            val url = logo?.takeIf { it.startsWith("http") }
            if (url == null) return
            view.loadImage(url) {
                placeholder(badge)
                error(badge)
            }
        }

        /** Logo d'une compétition : rien (pas l'image d'une autre carte) s'il manque ou échoue. */
        fun bindCompetition(view: ImageView, logo: String?) {
            view.setImageDrawable(null)
            val url = logo?.takeIf { it.startsWith("http") } ?: return
            view.loadImage(url) {
                error(null as Drawable?)
            }
        }
    }
}
