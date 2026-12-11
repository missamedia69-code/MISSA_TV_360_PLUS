package com.lagradost.cloudstream3.network

import android.content.Context
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.nicehttp.Requests
import com.lagradost.nicehttp.ignoreAllSSLErrors
import okhttp3.Cache
import okhttp3.Headers
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import java.io.File

// Backwards compatible constructor, mark as deprecated later
fun Requests.initClient(context: Context) {
    this.baseClient = buildDefaultClient(context)
}

/** Only use ignoreSSL if you know what you are doing*/
fun Requests.initClient(context: Context, ignoreSSL: Boolean = false) {
    this.baseClient = buildDefaultClient(context, ignoreSSL)
}

// Backwards compatible constructor, mark as deprecated later
fun buildDefaultClient(context: Context): OkHttpClient {
    return buildDefaultClient(context, false)
}

/**
 * Client HTTP partagé par l'application et les extensions : cache disque de 50 Mio et DNS
 * sécurisé Cloudflare (contourne les blocages des fournisseurs d'accès), avec repli
 * automatique sur le DNS de l'appareil (ResilientDns).
 */
fun buildDefaultClient(context: Context, ignoreSSL: Boolean = false): OkHttpClient {
    return OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        // Sans délais, une requête d'extension (liens, recherche) pouvait rester bloquée à vie.
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .apply { if (ignoreSSL) ignoreAllSSLErrors() }
        .cache(Cache(File(context.cacheDir, "http_cache"), 50L * 1024L * 1024L))
        .addCloudFlareDns()
        .build()
}

private val DEFAULT_HEADERS = mapOf("user-agent" to USER_AGENT)

/**
 * Set headers > Set cookies > Default headers > Default Cookies
 */
fun getHeaders(
    headers: Map<String, String>,
    cookie: Map<String, String>
): Headers {
    val cookieMap =
        if (cookie.isNotEmpty()) mapOf(
            "Cookie" to cookie.entries.joinToString(" ") {
                "${it.key}=${it.value};"
            }) else mapOf()
    val tempHeaders = (DEFAULT_HEADERS + headers + cookieMap)
    return tempHeaders.toHeaders()
}
