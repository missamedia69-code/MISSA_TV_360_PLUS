package com.missax.core.net

import android.content.Context
import com.missax.core.account.Licence
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import org.json.JSONObject

/**
 * Tout ce que MISSA X TV envoie au serveur MISSA (section 22.1), en un seul endroit, posé sur
 * le client HTTP partagé (extensions, images, licence, mises à jour) :
 *  - `/api/…` : `?app=missax` dans l'adresse et `"app":"missax"` dans les corps JSON ;
 *  - contenus `/tv/`, `/extensions/`, `/jeux/`, `/game/` : en-tête `X-Missa-Token` reçu de
 *    `/api/licence` (renouvelé quand il lui reste moins de 5 min ; il vaut 12 h).
 * Après l'arrêt de MISSA TV 360 PLUS, le serveur refuse les contenus sans jeton (401).
 */
object MissaServer : Interceptor {
    const val HOST = "missatv.pages.dev"
    const val APP = "missax"
    const val TOKEN_HEADER = "X-Missa-Token"
    private val CONTENT = listOf("/tv/", "/extensions/", "/jeux/", "/game/")
    private val JSON = "application/json; charset=utf-8".toMediaType()

    @Volatile private var appContext: Context? = null
    @Volatile private var lastRefreshTry = 0L
    private val refreshLock = Any()

    fun init(context: Context) { appContext = context.applicationContext }

    fun isContent(path: String) = CONTENT.any { path.startsWith(it) }

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (!req.url.host.equals(HOST, ignoreCase = true)) return chain.proceed(req)
        val path = req.url.encodedPath
        val sent = when {
            path.startsWith("/api/") -> tagApi(req)
            isContent(path) && req.header(TOKEN_HEADER) == null ->
                token()?.let { req.newBuilder().header(TOKEN_HEADER, it).build() } ?: req
            else -> req
        }
        val res = chain.proceed(sent)
        report(path, sent, res.code)
        return res
    }

    private val reported = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Journal de contrôle (section 22.1) : genre de requête, app=missax / jeton présent (oui ou
     * non, jamais sa valeur), code HTTP. Une ligne par genre, puis seulement les refus.
     */
    private fun report(path: String, req: Request, code: Int) {
        val kind = "/" + path.trimStart('/').substringBefore('/') + "/" +
            (if (path.startsWith("/api/")) path.removePrefix("/api/").substringBefore('/') else "")
        if (!reported.add(kind) && code != 401 && code != 403) return
        val detail = if (path.startsWith("/api/")) "app=" + req.url.queryParameter("app")
        else "jeton=" + (if (req.header(TOKEN_HEADER) != null) "oui" else "non")
        android.util.Log.i("MissaXNet", "$kind $detail → HTTP $code")
    }

    /** `app=missax` dans l'adresse, et dans le corps quand c'est un objet JSON. */
    private fun tagApi(req: Request): Request {
        val url = if (req.url.queryParameter("app") == APP) req.url
        else req.url.newBuilder().setQueryParameter("app", APP).build()
        val b = req.newBuilder().url(url)
        val body = req.body
        if (body != null && (body.contentType()?.subtype == "json" || req.method == "POST")) {
            runCatching {
                val buf = Buffer().also { body.writeTo(it) }
                val text = buf.readUtf8()
                if (text.trimStart().startsWith("{")) {
                    val o = JSONObject(text)
                    if (o.optString("app") != APP) {
                        o.put("app", APP)
                        b.method(req.method, o.toString().toRequestBody(body.contentType() ?: JSON))
                    }
                }
            }
        }
        return b.build()
    }

    /**
     * Jeton valable, sinon une demande de licence (bloquante : on est sur un fil réseau, jamais
     * sur le fil principal), au plus une tentative par minute quand le serveur ne répond pas.
     */
    fun token(): String? {
        val ctx = appContext ?: return null
        Licence.contentToken(ctx)?.let { return it }
        synchronized(refreshLock) {
            Licence.contentToken(ctx)?.let { return it }
            val now = System.currentTimeMillis()
            if (now - lastRefreshTry < 60_000) return null
            lastRefreshTry = now
            runCatching { runBlocking { Licence.refresh(ctx) } }
            return Licence.contentToken(ctx)
        }
    }
}
