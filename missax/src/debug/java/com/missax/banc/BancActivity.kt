package com.missax.banc

import android.content.Intent
import android.content.res.AssetManager
import android.content.res.Resources
import android.os.Bundle
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.missax.XApp
import com.missax.core.player.Links
import com.missax.core.player.PlayMeta
import com.missax.core.player.XPlayer
import com.missax.core.player.XSource
import com.missax.core.plugins.PluginPopups
import com.missax.core.universe.MediaUniverseClassifier
import dalvik.system.PathClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Banc de test : UNE extension, seule, dans une appli fraîchement lancée. Accueil, recherche, fiche,
 * liens, puis lecture réelle avec le lecteur de l'appli, pour un titre de chaque genre (film,
 * série, direct, audio). Les fenêtres des extensions sont traitées comme dans l'appli : une
 * demande de vérification est notée, jamais remplie. Résultat : files/banc/<id>.json.
 */
class BancActivity : AppCompatActivity() {
    private lateinit var surface: SurfaceView
    private lateinit var sortie: File
    private val res = JSONObject()
    private val t0 = System.currentTimeMillis()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        PluginPopups.install()
        CommonActivity.allowsToast = PluginPopups::allowsToast
        CommonActivity.setActivityInstance(this)
        surface = SurfaceView(this)
        setContentView(FrameLayout(this).apply {
            addView(surface)
            addView(ComposeView(context)) // PluginPopups reconnaît ainsi l'écran de l'appli
        })
        val id = intent.getStringExtra("id") ?: return finish()
        val fichier = intent.getStringExtra("fichier") ?: return finish()
        val dossier = File(filesDir, "banc").apply { mkdirs() }
        sortie = File(dossier, "$id.json").apply { delete() }
        XApp.scope.launch {
            runCatching { tester(File(fichier), File(dossier, "$id.cs3")) }
                .onFailure { res.put("erreur", texte(it)) }
            res.put("fini", true)
            garder()
        }
    }

    override fun onResume() { super.onResume(); CommonActivity.setActivityInstance(this); PluginPopups.watch(this) }
    override fun onPause() { super.onPause(); PluginPopups.unwatch(this) }

    @Deprecated("Deprecated in Java")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        if (PluginPopups.blocksStart(intent)) return
        @Suppress("DEPRECATION") super.startActivityForResult(intent, requestCode, options)
    }

    private fun garder() = synchronized(res) {
        res.put("ms", System.currentTimeMillis() - t0)
        val tmp = File(sortie.path + ".part")
        tmp.writeText(res.toString()); tmp.renameTo(sortie)
    }

    private fun texte(t: Throwable) = (t.javaClass.simpleName + " : " + (t.message ?: "")).take(220)

    /** Une étape avec son délai : son résultat (ou son erreur) et sa durée vont dans [dans]. */
    private suspend fun <T> etape(dans: JSONObject, nom: String, ms: Long, bloc: suspend () -> T): T? {
        val t = System.currentTimeMillis()
        val r = runCatching { withContext(Dispatchers.IO) { withTimeout(ms) { bloc() } } }
        dans.put(nom + "_ms", System.currentTimeMillis() - t)
        r.exceptionOrNull()?.let { dans.put(nom + "_erreur", texte(it)) }
        garder()
        return r.getOrNull()
    }

    private suspend fun tester(origine: File, copie: File) {
        delay(800) // activité affichée : certaines extensions la demandent
        copie.setWritable(true); copie.delete()
        origine.copyTo(copie, true); copie.setReadOnly()
        val loader = PathClassLoader(copie.path, classLoader)
        val manifest = loader.getResourceAsStream("manifest.json")!!.use {
            parseJson<BasePlugin.Manifest>(it.bufferedReader().readText())
        }
        res.put("version", manifest.version)
        val plugin = loader.loadClass(manifest.pluginClassName).getDeclaredConstructor().newInstance() as BasePlugin
        plugin.filename = copie.path
        if (manifest.requiresResources && plugin is Plugin) {
            val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
            AssetManager::class.java.getMethod("addAssetPath", String::class.java).invoke(assets, copie.path)
            @Suppress("DEPRECATION")
            plugin.resources = Resources(assets, resources.displayMetrics, resources.configuration)
        }
        if (plugin is Plugin) plugin.load(this) else plugin.load()
        res.put("chargee", true)
        garder()
        delay(4_000) // certaines ajoutent leurs sources un peu plus tard
        val apis = APIHolder.allProviders.withLock { APIHolder.allProviders.filter { it.sourcePlugin == copie.path } }
        res.put("nb_sources", apis.size)
        val sources = JSONArray(); res.put("sources", sources)
        for (api in apis.take(MAX_SOURCES)) {
            if (System.currentTimeMillis() - t0 > BUDGET_MS) { res.put("budget_atteint", true); break }
            val o = JSONObject(); sources.put(o)
            source(api, o)
        }
    }

    private fun genre(type: String?): String = when (type) {
        "Movie", "AnimeMovie", "Documentary" -> "film"
        "TvSeries", "Anime", "Cartoon", "OVA", "AsianDrama" -> "serie"
        "Live" -> "direct"
        "Music", "Audio", "AudioBook", "Podcast" -> "audio"
        else -> "autre"
    }

    private suspend fun source(api: MainAPI, o: JSONObject) {
        o.put("nom", api.name).put("langue", api.lang).put("adresse", api.mainUrl)
            .put("types", JSONArray(api.supportedTypes.map { it.name })).put("sections", api.mainPage.size)
        garder()
        if (api.supportedTypes.isNotEmpty() && api.supportedTypes.all { it.name == "NSFW" }) { o.put("adulte", true); return }
        val titres = ArrayList<Pair<String, SearchResponse>>()
        var recus = 0
        if (api.hasMainPage) for ((i, s) in api.mainPage.take(3).withIndex()) {
            suspend fun page(nom: String) = etape(o, nom, 30_000) {
                api.getMainPage(1, MainPageRequest(s.name, s.data, s.horizontalImages))?.items.orEmpty()
                    .flatMap { l -> l.list.map { (l.name.ifBlank { s.name }) to it } }
            }
            // La toute première demande peut préparer un accès au site : un deuxième essai.
            val items = (page("accueil$i") ?: if (i == 0) page("accueil0_bis") else null).orEmpty()
            recus += items.size
            titres += items
        }
        o.put("accueil_titres", recus).put("a_un_accueil", api.hasMainPage)
        val mot = titres.firstOrNull()?.second?.name?.split(' ')?.filter { it.length > 2 }?.take(2)?.joinToString(" ")
            ?.ifBlank { null } ?: "love"
        val trouves = etape(o, "recherche", 30_000) { api.search(mot, 1)?.items.orEmpty() }.orEmpty()
        o.put("recherche_titres", trouves.size)
        if (titres.isEmpty()) titres += trouves.map { "" to it }

        // Univers où l'appli rangerait ces titres.
        val univers = HashMap<String, Int>()
        titres.take(150).forEach { (section, t) ->
            runCatching {
                MediaUniverseClassifier.classifyAllUniverses(
                    type = t.type, title = t.name, sectionName = section,
                    providerSupportedTypes = api.supportedTypes, url = t.url,
                ).forEach { univers[it] = (univers[it] ?: 0) + 1 }
            }
        }
        o.put("univers", JSONObject(univers as Map<*, *>))
        o.put("exemples", JSONArray(titres.map { it.second.name }.distinct().take(8)))
        garder()

        // Un titre de chaque genre, lu pour de vrai ; un deuxième essai si le premier échoue.
        val essais = JSONArray(); o.put("essais", essais)
        for ((genre, liste) in titres.map { it.second }.distinctBy { it.url }.groupBy { genre(it.type?.name) }) {
            for (t in listOfNotNull(liste.firstOrNull(), liste.getOrNull(liste.size / 2).takeIf { liste.size > 1 })) {
                if (System.currentTimeMillis() - t0 > BUDGET_MS) { res.put("budget_atteint", true); return }
                val e = JSONObject().put("genre", genre).put("titre", t.name); essais.put(e)
                if (runCatching { lire(api, t, e) }.onFailure { e.put("erreur", texte(it)) }.getOrDefault(false)) break
            }
        }
        garder()
    }

    private suspend fun lire(api: MainAPI, t: SearchResponse, e: JSONObject): Boolean {
        val fiche = etape(e, "fiche", 30_000) { api.load(t.url) ?: error("fiche vide") } ?: return false
        val episodes = PlayMeta.episodesOf(fiche)
        e.put("episodes", episodes.size)
        val ep = episodes.firstOrNull() ?: return false
        val trouves = ArrayList<XSource>(); var refuses = 0
        etape(e, "liens", 45_000) {
            api.loadLinks(ep.data, false, {}) { l ->
                val s = with(Links) { l.toSource() }
                synchronized(trouves) { if (s != null) trouves += s else refuses++ }
            }
        }
        val liens = synchronized(trouves) { trouves.distinctBy { it.url } }
        e.put("nb_liens", liens.size).put("liens_torrent", refuses).put("liens_noms", JSONArray(liens.map { it.label }.distinct().take(8)))
        if (liens.isEmpty()) return false
        val (ok, grands) = liens.partition { it.quality <= XPlayer.heightLimit() }
        return lecture(t.name, ok.sortedByDescending { it.quality } + grands.sortedBy { it.quality }, e)
    }

    private suspend fun lecture(titre: String, liens: List<XSource>, e: JSONObject): Boolean {
        val debut = System.currentTimeMillis()
        var lu = 0L; var demarre = 0L; var coupures = 0; var avant = false; var position = -1L
        withContext(Dispatchers.Main) {
            XPlayer.player(this@BancActivity).setVideoSurfaceView(surface)
            XPlayer.play(this@BancActivity, titre, liens)
        }
        while (System.currentTimeMillis() - debut < 75_000 && lu < 20_000) {
            delay(500)
            val fin = withContext(Dispatchers.Main) {
                val p = XPlayer.position()
                val joue = XPlayer.isPlaying() && p != position
                position = p
                if (joue) { lu += 500; if (demarre == 0L) demarre = System.currentTimeMillis() - debut }
                else if (avant) coupures++
                avant = joue
                XPlayer.state.value.failed || XPlayer.ended()
            }
            if (fin) break
        }
        withContext(Dispatchers.Main) {
            val p = XPlayer.player(this@BancActivity)
            e.put("image", "${p.videoSize.width}x${p.videoSize.height}")
            e.put("sons", JSONArray(p.currentTracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
                .map { it.getTrackFormat(0).language ?: "?" }.distinct()))
            e.put("lien_lu", XPlayer.state.value.index + 1).put("duree_ms", XPlayer.duration())
            XPlayer.stop()
        }
        e.put("lu_ms", lu).put("demarre_ms", demarre).put("coupures", coupures)
        garder()
        return lu >= 15_000
    }

    private companion object {
        const val MAX_SOURCES = 4
        const val BUDGET_MS = 7 * 60_000L
    }
}
