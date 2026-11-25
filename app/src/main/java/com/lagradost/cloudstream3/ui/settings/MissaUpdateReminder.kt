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
 * 4.9.6 : rappels de mise à jour.
 *
 * Avant, la fenêtre « Mise à jour » n'apparaissait qu'à l'ouverture de l'appli, et « Ignorer »
 * la faisait taire pour toujours (jusqu'à la version suivante). Beaucoup d'appareils restaient
 * donc sur d'anciennes versions. Maintenant :
 *  - **notification** quand une version plus récente existe, même si l'appli n'est pas ouverte
 *    (signe de vie quotidien, [com.lagradost.cloudstream3.ui.activation.MissaHeartbeatWorker]) :
 *    au plus une fois tous les [NOTIFY_EVERY_MS] ;
 *  - **« Ignorer » ne dure que [SKIP_LASTS_MS]** : la fenêtre revient ensuite ;
 *  - **rappel lancé depuis MISSA Admin** : nouvelle notification tout de suite et fenêtre
 *    réaffichée à la prochaine ouverture, même après « Ignorer ». Rappel « important » : la
 *    fenêtre revient à chaque ouverture (au plus toutes les [IMPORTANT_EVERY_MS]).
 */
object MissaUpdateReminder {
    private const val PREFS = "missa_update_reminder"
    private const val CHANNEL_ID = "missa_updates"
    private const val NOTIFICATION_ID = 4_906

    private const val NOTIFY_EVERY_MS = 3L * 24 * 60 * 60 * 1000
    private const val SKIP_LASTS_MS = 3L * 24 * 60 * 60 * 1000
    private const val IMPORTANT_EVERY_MS = 2L * 60 * 60 * 1000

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
        val newReminder = reminderAt > p.getLong("notifiedReminderAt", 0L)
        val due = now - p.getLong("notifiedAt", 0L) >= NOTIFY_EVERY_MS
        if (!newReminder && !due) return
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
     * À l'ouverture, avant la recherche automatique : remet à zéro « Ignorer » s'il date de plus
     * de [SKIP_LASTS_MS] ou si un rappel a été lancé depuis, et dit si la recherche doit partir
     * tout de suite (sans attendre le délai de 6 h / 24 h).
     */
    fun beforeAutoCheck(ctx: Context): Boolean {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        val settings = runCatching { AppSettings(ctx) }.getOrNull()
        val skip = settings?.updates?.skipUpdate?.get().orEmpty()
        var force = p.getBoolean("checkNext", false)

        // Date à laquelle « Ignorer » a été choisi (vue à la première ouverture qui suit).
        if (skip != p.getString("skipSeen", "")) {
            p.edit { putString("skipSeen", skip); putLong("skipSeenAt", now) }
        }
        val reminderAt = p.getLong("reminderAt", 0L)
        val newReminder = reminderAt > p.getLong("handledReminderAt", 0L)
        val outdated = p.getLong("latestCode", 0L) > BuildConfig.VERSION_CODE
        val important = p.getBoolean("important", false) && outdated
        if (skip.isNotEmpty() && (newReminder || important || now - p.getLong("skipSeenAt", now) >= SKIP_LASTS_MS)) {
            settings?.updates?.skipUpdate?.set("")
            p.edit { putString("skipSeen", ""); putLong("skipSeenAt", now) }
        }
        if (newReminder) {
            p.edit { putLong("handledReminderAt", reminderAt) }
            if (outdated) force = true
        }
        if (important && now - p.getLong("importantShownAt", 0L) >= IMPORTANT_EVERY_MS) {
            p.edit { putLong("importantShownAt", now) }
            force = true
        }
        if (force) p.edit { putBoolean("checkNext", false) }
        return force
    }
}
