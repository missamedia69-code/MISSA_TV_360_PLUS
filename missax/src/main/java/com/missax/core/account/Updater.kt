package com.missax.core.account

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lagradost.cloudstream3.app
import com.missax.BuildConfig
import com.missax.R
import com.missax.XActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Mise à jour de l'appli depuis l'appli, comme MISSA TV 360 PLUS : le serveur (/api/version)
 * annonce la dernière version, l'appli prévient (fenêtre, notification), télécharge l'APK,
 * vérifie son empreinte SHA-256 et son identifiant (com.missax.tv), puis l'installe.
 *
 * MISSA X TV demande `version?app=missax` (canal à part, section 22.2) et n'accepte qu'un APK
 * rangé dans `jeux/app/missax/` ; après téléchargement, l'APK est refusé si son paquet n'est pas
 * com.missax.tv (MISSA TV 360 PLUS : autre appli, autre clé, jamais proposée ici).
 */
object Updater {
    private const val TAG = "MissaXUpdate"
    private const val PREFS = "missax_update"
    private const val CHANNEL = "updates"
    /** Seul paquet accepté par la mise à jour intégrée. */
    const val PACKAGE = "com.missax.tv"

    data class Info(val version: String, val versionCode: Int, val url: String, val sha256: String?, val bytes: Long, val notes: String)

    sealed interface Progress {
        data object Idle : Progress
        data class Downloading(val fraction: Float) : Progress
        data object Installing : Progress
        data class Failed(val reason: String) : Progress
    }

    /** Nouvelle version à proposer (fenêtre « Nouvelle version disponible »). */
    val available = mutableStateOf<Info?>(null)
    val progress = mutableStateOf<Progress>(Progress.Idle)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    suspend fun fetch(): Info? = withContext(Dispatchers.IO) {
        // Version de test (com.missax.tv.test) : l'appli publiée est une autre appli, elle ne
        // peut pas la remplacer. Rien n'est proposé.
        if (BuildConfig.APPLICATION_ID != PACKAGE) return@withContext null
        runCatching {
            val res = app.get(Licence.API_BASE + "version?app=missax", timeout = 15L)
            if (!res.isSuccessful) return@runCatching null
            val j = JSONObject(res.text)
            // APK du processeur de l'appareil s'il existe, sinon l'APK complet.
            val abi = Build.SUPPORTED_ABIS.firstNotNullOfOrNull { j.optJSONObject("abis")?.optJSONObject(it) }
            val url = (abi?.optString("url") ?: j.optString("url")).takeIf { isMissaxApk(it) } ?: return@runCatching null
            Info(
                j.optString("version"), j.optInt("versionCode"), url,
                (abi?.optString("sha256") ?: j.optString("sha256")).takeIf { Regex("^[a-f0-9]{64}$").matches(it) },
                abi?.optLong("bytes") ?: j.optLong("bytes"), j.optString("notes"),
            ).takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        }.getOrNull()
    }

    /** APK de MISSA X TV sur le site (jeux/app/missax/…), jamais celui de MISSA TV 360 PLUS (jeux/app/…). */
    fun isMissaxApk(url: String) = url.startsWith(com.missax.core.Content.SITE + "jeux/app/missax/") && url.endsWith(".apk")

    /** Vérification depuis l'appli ouverte (au plus toutes les 6 h). « Plus tard » : redemandé après 24 h. */
    suspend fun check(ctx: Context, force: Boolean = false): Info? {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (!force && now - p.getLong("lastCheck", 0) < 6 * 3600_000L) return available.value
        p.edit().putLong("lastCheck", now).apply()
        val info = fetch() ?: return null
        val postponed = p.getInt("laterCode", 0) == info.versionCode && now - p.getLong("laterAt", 0) < 24 * 3600_000L
        if (force || !postponed) withContext(Dispatchers.Main) { available.value = info }
        return info
    }

    fun later(ctx: Context) {
        available.value?.let { prefs(ctx).edit().putInt("laterCode", it.versionCode).putLong("laterAt", System.currentTimeMillis()).apply() }
        available.value = null
    }

    /** Télécharge, vérifie et installe [info]. */
    suspend fun install(ctx: Context, info: Info) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            // Autorisation « Sources inconnues » pour MISSA X TV : l'utilisateur l'accorde une fois.
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${ctx.packageName}".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            progress.value = Progress.Failed("permission")
            return@withContext
        }
        val file = File(ctx.cacheDir, "update.apk")
        try {
            progress.value = Progress.Downloading(0f)
            val digest = MessageDigest.getInstance("SHA-256")
            app.baseClient.newCall(Request.Builder().url(info.url).build()).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                val body = res.body
                val total = body.contentLength().takeIf { it > 0 } ?: info.bytes
                var done = 0L
                body.byteStream().use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            done += n
                            if (total > 0) progress.value = Progress.Downloading((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256 != null && sha != info.sha256) error("sha256")
            // Même appli (com.missax.tv) et plus récente : sinon on n'installe rien.
            @Suppress("DEPRECATION")
            val pkg = ctx.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            if (pkg?.packageName != PACKAGE || ctx.packageName != PACKAGE) error("package")
            @Suppress("DEPRECATION")
            if (pkg.versionCode <= BuildConfig.VERSION_CODE) error("version")
            progress.value = Progress.Installing
            val installer = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("missax.apk", 0, file.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, InstallReceiver::class.java), flags)
                session.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Mise à jour : ${e.message}")
            progress.value = Progress.Failed(e.message ?: "")
            file.delete()
        }
    }

    /** Résultat de l'installation : Android demande la confirmation de l'utilisateur. */
    class InstallReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                PackageInstaller.STATUS_SUCCESS -> progress.value = Progress.Idle
                else -> progress.value = Progress.Failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "")
            }
        }
    }

    fun notifyAvailable(ctx: Context, info: Info) {
        val p = prefs(ctx)
        if (p.getInt("notified", 0) == info.versionCode) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            ctx, 8, Intent(ctx, XActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ctx.getString(R.string.update_available, info.version))
            .setContentText(ctx.getString(R.string.update_tap))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(42, n) }
        p.edit().putInt("notified", info.versionCode).apply()
    }
}

/**
 * Signe de vie quotidien (même appli fermée), comme MISSA TV 360 PLUS : le serveur sait qu'un
 * appareil silencieux depuis 7 jours a probablement désinstallé l'appli. Profite du passage
 * pour chercher une nouvelle version de MISSA X TV (notification).
 */
class HeartbeatWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ok = runCatching {
            app.post(
                Licence.API_BASE + "ping",
                json = mapOf("deviceId" to Licence.deviceId(applicationContext), "version" to Licence.version),
                timeout = 15L,
            ).isSuccessful
        }.getOrDefault(false)
        Updater.fetch()?.let { Updater.notifyAvailable(applicationContext, it) }
        if (ok) Result.success() else Result.retry()
    }

    companion object {
        fun schedule(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<HeartbeatWorker>(24, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniquePeriodicWork("missax_heartbeat", ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }
    }
}
