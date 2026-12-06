package com.missax.core.net

import android.content.Context
import android.os.Build
import android.util.Log
import com.missax.R
import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Android 6 à 7.0 (API 23-24) n'ont pas les racines de Let's Encrypt (ISRG Root X1/X2) : tout
 * site servi par Let's Encrypt (extensions, logos, radios, flux) y échoue en TLS. On ajoute ces
 * deux racines (res/raw, copiées de la JDK, empreintes vérifiées) à celles du système, pour le
 * client HTTP partagé seulement. Android 7.1.1 et plus : rien ne change.
 */
object ExtraRoots {
    fun apply(context: Context, builder: OkHttpClient.Builder): OkHttpClient.Builder {
        if (Build.VERSION.SDK_INT >= 25) return builder
        return runCatching {
            val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(null as KeyStore?) }
                .trustManagers.filterIsInstance<X509TrustManager>().first()
            system.acceptedIssuers.forEachIndexed { i, cert -> store.setCertificateEntry("system$i", cert) }
            val factory = CertificateFactory.getInstance("X.509")
            listOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2).forEachIndexed { i, id ->
                context.resources.openRawResource(id).use { store.setCertificateEntry("isrg$i", factory.generateCertificate(it)) }
            }
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(store) }
                .trustManagers.filterIsInstance<X509TrustManager>().first()
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            builder.sslSocketFactory(ssl.socketFactory, trust)
        }.getOrElse {
            Log.w("MissaX", "Racines Let's Encrypt non ajoutées : ${it.javaClass.simpleName}")
            builder
        }
    }
}
