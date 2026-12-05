package com.missax.core.net

import android.util.Log
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Saisie depuis le téléphone (section 19, « QR code sur TV ») : un petit formulaire web servi
 * sur le réseau local, le temps de la saisie. Le QR code contient l'adresse de la TV et un jeton
 * aléatoire : seul celui qui l'a scanné peut envoyer le texte. Rien ne passe par Internet.
 */
class PhoneInput(
    private val title: String,
    /** Couleur du thème (« #RRGGBB ») et couleur du texte posé dessus. */
    private val accent: String = "#FACC15",
    private val onAccent: String = "#0B0F17",
    private val onText: (String) -> Unit,
) {
    private var server: ServerSocket? = null
    private val token = ByteArray(9).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }

    /** Adresse à mettre dans le QR code, ou null si la TV n'est pas sur un réseau local. */
    var url: String? = null
        private set

    fun start(): String? {
        val ip = localIp() ?: return null
        val socket = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(0)) } }.getOrNull() ?: return null
        server = socket
        url = "http://$ip:${socket.localPort}/$token"
        thread(name = "PhoneInput", isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                runCatching { client.use { handle(it) } }.onFailure { Log.w("MissaXPhoneInput", "$it") }
            }
        }
        return url
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
    }

    private fun handle(client: java.net.Socket) {
        client.soTimeout = 10_000
        val line = client.getInputStream().bufferedReader().readLine() ?: return
        // « GET /<jeton>?v=texte HTTP/1.1 » (formulaire en GET : pas de corps à lire).
        val target = line.split(' ').getOrNull(1) ?: return
        val path = target.substringBefore('?')
        val out = client.getOutputStream()
        if (path.trim('/') != token) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val value = target.substringAfter('?', "").split('&')
            .firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
            ?.let { URLDecoder.decode(it, "UTF-8").trim() }.orEmpty()
        val body = if (value.isNotEmpty()) {
            onText(value)
            page("<p>Envoyé à la TV ✓</p><p>Vous pouvez fermer cette page.</p>")
        } else page(
            "<form method='get'><label>${escape(title)}</label>" +
                "<input name='v' autofocus autocomplete='off' autocapitalize='off'>" +
                "<button>Envoyer à la TV</button></form>"
        )
        val bytes = body.toByteArray()
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        out.write(bytes)
    }

    private fun page(content: String) = "<!doctype html><html lang='fr'><meta charset='utf-8'>" +
        "<meta name='viewport' content='width=device-width,initial-scale=1'><title>MISSA X TV</title>" +
        "<style>body{font-family:sans-serif;background:#0B0F17;color:#F8FAFC;padding:24px}" +
        "input{width:100%;font-size:18px;padding:12px;margin:12px 0;border-radius:10px;border:1px solid #94A3B8;box-sizing:border-box}" +
        "button{font-size:18px;padding:12px 20px;border:0;border-radius:10px;background:$accent;color:$onAccent;font-weight:bold}</style>" +
        "<body><h2>MISSA X TV</h2>$content</body></html>"

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()
}
