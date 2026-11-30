package com.lagradost.cloudstream3.ui.activation

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import qrcode.QRCode

/**
 * « Aide et contact » : l'utilisateur écrit au responsable PAR E-MAIL, et la réponse lui
 * revient par e-mail (4.9.8, choix du responsable : plus de messages envoyés au serveur depuis
 * l'application, donc rien à protéger ni à surveiller de ce côté).
 *
 * L'e-mail est prérempli : sujet selon le motif choisi, et en bas du message le code de
 * l'appareil, la version et le modèle, pour comprendre le problème sans aller-retour.
 * Sur une télévision, où il n'y a souvent pas d'application e-mail, un QR code ouvre le même
 * e-mail prérempli sur le téléphone de l'utilisateur ; l'adresse est aussi affichée en clair.
 *
 * Accessible depuis Paramètres, le menu principal et l'écran de fin d'essai ou de blocage.
 */
object MissaSupport {
    /** Adresse e-mail publique de l'assistance (page Contact du site). */
    const val SUPPORT_EMAIL = "missamedia69@gmail.com"

    private val categories = listOf(
        R.string.missa_support_cat_problem,
        R.string.missa_support_cat_payment,
        R.string.missa_support_cat_content,
        R.string.missa_support_cat_suggestion,
        R.string.missa_support_cat_other,
    )

    private fun deviceCode(activity: Activity): String? =
        MissaLicence.snapshot(activity)?.code?.takeIf { it.isNotBlank() }

    private fun model(): String = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { !it.isNullOrBlank() }.distinct().joinToString(" ")

    /** Corps de l'e-mail : place pour le message, puis les informations de l'appareil. Fonction PURE. */
    internal fun emailBody(code: String?, version: String, model: String, android: String): String = buildString {
        append("\n\n\n---\n")
        code?.let { append("Code : ").append(it).append('\n') }
        append("Version : ").append(version).append('\n')
        append("Appareil : ").append(model).append('\n')
        append("Android : ").append(android).append('\n')
    }

    /** Lien mailto: prérempli (sujet et corps encodés). Fonction PURE. */
    internal fun mailtoUri(subject: String, body: String): String =
        "mailto:$SUPPORT_EMAIL?subject=" + Uri.encode(subject) + "&body=" + Uri.encode(body)

    private fun isTv(context: Context): Boolean =
        runCatching {
            context.packageManager.hasSystemFeature("android.software.leanback") ||
                context.packageManager.hasSystemFeature("android.hardware.type.television")
        }.getOrDefault(false)

    fun show(activity: Activity) {
        val density = activity.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val code = deviceCode(activity)
        val tv = isTv(activity)

        val intro = TextView(activity).apply {
            text = activity.getString(R.string.missa_support_intro_email, SUPPORT_EMAIL) +
                (code?.let { "\n" + activity.getString(R.string.missa_support_your_code, it) } ?: "")
        }
        val group = RadioGroup(activity).apply {
            orientation = RadioGroup.VERTICAL
            setPadding(0, (8 * density).toInt(), 0, 0)
        }
        categories.forEachIndexed { i, label ->
            group.addView(RadioButton(activity).apply {
                id = 0x5100 + i
                text = activity.getString(label)
                isChecked = i == 0
                minHeight = (48 * density).toInt()
            })
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(intro)
            addView(group)
        }

        fun currentMailto(): String {
            val index = (group.checkedRadioButtonId - 0x5100).coerceIn(0, categories.lastIndex)
            val subject = "MISSA TV 360 PLUS · " + activity.getString(categories[index])
            return mailtoUri(subject, emailBody(code, BuildConfig.VERSION_NAME, model(), Build.VERSION.RELEASE ?: ""))
        }

        // Télévision : QR code de l'e-mail prérempli, à scanner avec le téléphone.
        val qr = ImageView(activity).apply {
            val size = (200 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = (8 * density).toInt()
            }
            contentDescription = activity.getString(R.string.missa_support_scan)
        }
        val qrHint = TextView(activity).apply {
            text = activity.getString(R.string.missa_support_scan)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        fun renderQr() {
            try {
                qr.setImageBitmap(
                    QRCode.ofSquares().withColor(Color.BLACK).withBackgroundColor(Color.WHITE)
                        .build(currentMailto()).render().nativeImage() as Bitmap
                )
            } catch (e: Throwable) {
                logError(e)
            }
        }
        if (tv) {
            box.addView(qr)
            box.addView(qrHint)
            renderQr()
            group.setOnCheckedChangeListener { _, _ -> renderQr() }
        }

        AlertDialog.Builder(activity)
            .setTitle(R.string.missa_support_title)
            .setView(ScrollView(activity).apply { addView(box) })
            .setPositiveButton(R.string.missa_support_write_email) { _, _ -> openEmail(activity, currentMailto()) }
            .setNeutralButton(R.string.missa_support_copy_email) { _, _ -> copyEmail(activity) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun copyEmail(activity: Activity) {
        runCatching {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("e-mail", SUPPORT_EMAIL))
        }
        Toast.makeText(activity, activity.getString(R.string.missa_support_email_copied, SUPPORT_EMAIL), Toast.LENGTH_LONG).show()
    }

    private fun openEmail(activity: Activity, mailto: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_SENDTO, mailto.toUri()))
        } catch (e: Exception) {
            // Pas d'application e-mail (fréquent sur TV) : l'adresse est copiée et affichée.
            logError(e)
            copyEmail(activity)
        }
    }
}
