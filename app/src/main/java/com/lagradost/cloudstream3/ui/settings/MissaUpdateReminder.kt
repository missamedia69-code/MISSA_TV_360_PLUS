package com.lagradost.cloudstream3.ui.settings

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.AppContextUtils.createNotificationChannel
import com.lagradost.cloudstream4.AppSettings
import org.json.JSONObject

/**
 * 4.9.6 : rappels de mise à jour, sans insister.
 *
 *  - À l'ouverture, quand une nouvelle version existe, la fenêtre « Mise à jour » s'affiche
 *    **une seule fois** pour cette version (voir MainActivityScreen) ; ensuite l'appli ne la
 *    remontre plus d'elle-même.
 *  - Les rappels suivants viennent de l'administrateur : « Relancer le rappel » dans MISSA
 *    Admin. L'appareil pas à jour reçoit alors **une notification** (au signe de vie quotidien,
 *    sous 24 h) et la fenêtre réapparaît **une fois** à la prochaine ouverture.
 */
object MissaUpdateReminder {
    private const val PREFS = "missa_update_reminder"
    private const val CHANNEL_ID = "missa_updates"
    private const val NOTIFICATION_ID = 4_906

    /** Ouverture depuis la notification : chercher la mise à jour tout de suite. */
    const val EXTRA_CHECK_UPDATE = "missa_check_update"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Réponse du signe de vie quotidien (`update` : version, versionCode, reminderAt, important).
     * Notifie si une version plus récente existe et que c'est le moment.
     */
    fun onServerHint(ctx: Context, update: JSONObject?, allowNotify: Boolean = true) {
        update ?: return
        val code = update.optLong("versionCode")
        val version = update.optString("version")
        val reminderAt = update.optLong("reminderAt")
        val important = update.optBoolean("important")
        val p = prefs(ctx)
        p.edit {
            putLong("latestCode", code)
            putLong("reminderAt", reminderAt)
            putBoolean("important", important)
        }
        if (!allowNotify || code <= BuildConfig.VERSION_CODE || version.isBlank()) return
        val now = System.currentTimeMillis()
        // Seulement quand l'administrateur a lancé un rappel qu'on n'a pas encore montré.
        if (reminderAt <= 0L || reminderAt <= p.getLong("notifiedReminderAt", 0L)) return
        if (notify(ctx, version, important)) {
            p.edit {
                putLong("notifiedAt", now)
                putLong("notifiedReminderAt", reminderAt)
                // La prochaine ouverture cherche la mise à jour sans attendre le délai habituel.
                putBoolean("checkNext", true)
            }
        }
    }

    private fun notify(ctx: Context, version: String, important: Boolean): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        ctx.createNotificationChannel(
            CHANNEL_ID,
            ctx.getString(R.string.missa_update_channel),
            ctx.getString(R.string.missa_update_channel_desc)
        )
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_CHECK_UPDATE, true)
        } ?: return false
        val pending = PendingIntent.getActivity(
            ctx, NOTIFICATION_ID, open,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val title = ctx.getString(
            if (important) R.string.missa_update_notif_title_important else R.string.missa_update_notif_title,
            version
        )
        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_cloudstream_monochrome_big)
            .setContentTitle(title)
            .setContentText(ctx.getString(R.string.missa_update_notif_text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(if (important) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, notification)
        true
    }.getOrDefault(false)

    /**
     * À l'ouverture, avant la recherche automatique : si l'administrateur a lancé un rappel
     * depuis la dernière fois, on efface « déjà proposée » pour que la fenêtre réapparaisse une
     * fois, et la recherche part tout de suite. Sinon rien : l'appli n'insiste pas.
     */
    fun beforeAutoCheck(ctx: Context): Boolean {
        val p = prefs(ctx)
        val reminderAt = p.getLong("reminderAt", 0L)
        val outdated = p.getLong("latestCode", 0L) > BuildConfig.VERSION_CODE
        val newReminder = reminderAt > p.getLong("handledReminderAt", 0L)
        val fromNotification = p.getBoolean("checkNext", false)
        if (!newReminder && !fromNotification) return false
        p.edit {
            putLong("handledReminderAt", reminderAt)
            putBoolean("checkNext", false)
        }
        if (!outdated) return false
        runCatching { AppSettings(ctx).updates.skipUpdate.set("") }
        return true
    }
}
