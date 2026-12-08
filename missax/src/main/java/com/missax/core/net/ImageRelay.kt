package com.missax.core.net

import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Images (affiches, bannières, logos) : si le serveur d'une image ne répond pas depuis le réseau
 * de l'appareil (opérateur qui le bloque, coupure, page HTML à la place de l'image), l'image est
 * redemandée via un relais d'images public (wsrv.nl), qui la télécharge de son côté.
 * Une fois qu'un serveur a échoué, ses images passent directement par le relais jusqu'au
 * prochain lancement. Affiches vides chez un utilisateur alors que tout s'affiche ailleurs.
 */
object ImageRelay : Interceptor {
    private const val TAG = "MissaXImages"
    private const val RELAY = "https://wsrv.nl/"
    private val failing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (request.method != "GET" || url.host == "wsrv.nl" || url.host.endsWith("missatv.pages.dev")) return chain.proceed(request)
        if (url.host in failing) return chain.proceed(relayed(request))
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (chain.call().isCanceled()) throw e
            fail(url.host, e.javaClass.simpleName)
            return chain.proceed(relayed(request))
        }
        val type = response.header("Content-Type").orEmpty()
        val bad = response.code == 403 || response.code == 429 || response.code >= 500 ||
            (response.isSuccessful && type.startsWith("text/"))
        if (!bad) return response
        response.close()
        fail(url.host, "HTTP ${response.code} $type")
        return chain.proceed(relayed(request))
    }

    private fun fail(host: String, why: String) {
        if (failing.add(host)) {
            Log.w(TAG, "$host injoignable ($why) : images via le relais")
            com.missax.core.account.CrashReports.noteImageHost(host, why)
        }
    }

    private fun relayed(request: Request): Request = request.newBuilder()
        .url(RELAY.toHttpUrl().newBuilder().addQueryParameter("url", request.url.toString()).build())
        .removeHeader("Referer")
        .removeHeader("Origin")
        .build()
}
