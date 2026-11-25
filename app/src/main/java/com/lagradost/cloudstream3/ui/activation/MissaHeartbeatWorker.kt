package com.lagradost.cloudstream3.ui.activation

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lagradost.cloudstream3.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Signe de vie quotidien, même quand l'application n'est pas ouverte.
 *
 * Android ne prévient personne quand une application est désinstallée. Sans ce signe de vie,
 * le serveur ne sait d'un appareil que la dernière fois qu'on a ouvert l'appli. Avec lui, un
 * appareil silencieux depuis plus de 7 jours a très probablement désinstallé l'application
 * (page /admin/ du site). Envoie seulement l'empreinte de l'appareil (déjà utilisée pour
 * l'essai et l'abonnement) et le numéro de version ; une fois par jour, sur réseau seulement.
 */
class MissaHeartbeatWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("deviceId", MissaLicence.deviceId(applicationContext))
                .put("version", BuildConfig.VERSION_NAME)
                .toString()
                .toByteArray(Charsets.UTF_8)
            val conn = URL(PING_URL).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15_000
                conn.readTimeout = 15_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body) }
                val ok = conn.responseCode in 200..299
                // 4.9.6 : la réponse dit s'il existe une version plus récente → notification.
                if (ok) runCatching {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    com.lagradost.cloudstream3.ui.settings.MissaUpdateReminder.onServerHint(
                        applicationContext, JSONObject(text).optJSONObject("update")
                    )
                }
                ok
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false).let { ok -> if (ok) Result.success() else Result.retry() }
    }

    companion object {
        private const val PING_URL = "https://missatv.pages.dev/api/ping"
        private const val WORK_NAME = "missa_heartbeat"

        /** Programme le signe de vie (une fois par jour, avec réseau). Sans effet s'il existe déjà. */
        fun schedule(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<MissaHeartbeatWorker>(24, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }
    }
}
