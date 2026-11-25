package com.lagradost.cloudstream3.ui.universe

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.ui.player.MissaProviderHealth
import java.text.Normalizer
import java.util.Locale

/**
 * 4.9.6 : une seule tuile par chaîne dans TV en direct.
 *
 * La même chaîne arrivait plusieurs fois (liste M3U du dépôt + chaque extension « Live » qui
 * la propose) : « beIN Sports 1 » en 3 ou 4 exemplaires, sans savoir lequel marche. Les
 * doublons sont maintenant fusionnés d'après leur nom normalisé ([key]) et le lecteur essaie
 * les sources l'une après l'autre ([LiveChannelGroupGenerator]).
 *
 * Ordre des sources d'une chaîne :
 *  1. celle qui a marché la dernière fois sur cet appareil ([rememberWorking]) ;
 *  2. la liste M3U du dépôt (chaînes officielles gratuites) ;
 *  3. les extensions, de la plus fiable à la moins fiable ([MissaProviderHealth]).
 *
 * Rien n'est propre à une extension : toute source ajoutée plus tard dans
 * `extensions/config.json` est fusionnée et triée de la même façon.
 */
object MissaChannelMerge {

    private const val WORKING_FOLDER = "missa_channel_working_v1"

    /** Mots qui ne changent pas la chaîne : qualité, format, mentions de secours. */
    private val noise = setOf(
        "hd", "fhd", "uhd", "sd", "hq", "lq", "4k", "8k", "hevc", "h264", "h265", "x264", "x265",
        "720p", "1080p", "1080i", "2160p", "576p", "480p", "360p", "50fps", "60fps", "fps",
        "backup", "bkp", "alt", "alternative", "secours", "live", "direct",
        "officiel", "official", "stream", "multi", "vip"
    )

    /** Langue / pays écrits de plusieurs façons : « FR », « French », « Français » → « france ». */
    private val aliases = mapOf(
        "fr" to "france", "fra" to "france", "french" to "france", "francais" to "france",
        "sport" to "sports",
    )

    /** Marques dont le mot « Sports » est facultatif : « beIN XTRA 1 » = « beIN SPORTS XTRA 1 ». */
    private val sportsBrands = setOf("bein")

    private val accents = Regex("\\p{Mn}+")
    private val brackets = Regex("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}")
    private val qualityWords = Regex("\\b(?:\\d{3,4}[pi]|\\d{2}fps|[248]k|[hx]\\.?26[45])\\b")
    private val letterDigit = Regex("(?<=[a-z])(?=[0-9])|(?<=[0-9])(?=[a-z])")
    private val separators = Regex("[^a-z0-9]+")

    /**
     * Nom normalisé : les mots utiles, sans doublon, dans l'ordre alphabétique.
     * « beIN Sports 1 HD », « BEIN SPORT 1 (1080p) », « beIN Sports1 » → « 1-bein » ;
     * « beIN SPORTS 3 France » et « beIN France 3 » → « 3-bein-france » ;
     * « beIN SPORTS XTRA 1 » et « beIN XTRA 1 » → « 1-bein-xtra ».
     * Le numéro reste : beIN Sports 1 ≠ beIN Sports 2 ; la version française reste distincte.
     */
    fun key(name: String): String {
        var s = Normalizer.normalize(name, Normalizer.Form.NFD).replace(accents, "")
        s = s.lowercase(Locale.ROOT)
            .replace(brackets, " ") // (1080p) [Not 24/7] {FR}
            .replace("+", " plus ")
            .replace("&", " and ")
            // Avant le découpage lettres/chiffres : « 1080p », « 4k », « h265 » sont du bruit.
            .replace(qualityWords, " ")
        // « sports1 » → « sports 1 », « tf1 » → « tf 1 » : même découpage pour toutes les sources.
        s = s.replace(letterDigit, " ")
        val words = s.split(separators)
            .filter { it.isNotBlank() && it !in noise }
            .map { aliases[it] ?: it }
            .toSortedSet()
        if (words.any { it in sportsBrands } && words.size > 2) words.remove("sports")
        return words.joinToString("-")
    }

    /**
     * Regroupe les doublons. Chaque chaîne rendue porte la meilleure source en premier et les
     * autres dans [MissaLiveTv.Channel.alternates]. L'ordre de la liste (celui de la première
     * apparition de chaque chaîne) ne change pas.
     */
    fun merge(list: List<MissaLiveTv.Channel>): List<MissaLiveTv.Channel> {
        val groups = LinkedHashMap<String, MutableList<MissaLiveTv.Channel>>()
        val seenUrls = HashSet<String>()
        for (ch in list) {
            if (!seenUrls.add(ch.url)) continue
            val k = key(ch.name).ifEmpty { "url:" + ch.url }
            groups.getOrPut(k) { ArrayList(2) }.add(ch)
        }
        // Même nom mais pays différents dans la liste du dépôt (« Sport 1 » allemande et
        // hongroise) : ce sont des chaînes différentes. Les sources sans pays (extensions)
        // rejoignent la première.
        val split = LinkedHashMap<String, List<MissaLiveTv.Channel>>()
        for ((k, members) in groups) {
            val countries = members.filter { it.provider == null }.mapNotNull { it.country }.distinct()
            if (countries.size <= 1) {
                split[k] = members
                continue
            }
            countries.forEachIndexed { i, c ->
                split[if (i == 0) k else "$k@$c"] = members.filter { it.country == c || (i == 0 && it.country !in countries) }
            }
        }
        val healthCache = HashMap<String, Double>()
        fun health(provider: String?): Double =
            provider?.let { p -> healthCache.getOrPut(p) { runCatching { MissaProviderHealth.score(p) }.getOrDefault(0.5) } } ?: 1.0

        return split.map { (k, members) ->
            if (members.size == 1) return@map members[0].copy(mergeKey = k)
            val last = lastWorking(k)
            val ordered = members.sortedWith(
                compareByDescending<MissaLiveTv.Channel> { last != null && it.url == last }
                    .thenBy { if (it.provider == null) 0 else 1 }
                    .thenByDescending { health(it.provider) }
                    .thenBy { qualityRank(it.quality) }
            )
            val first = ordered[0]
            // Nom et logo de la liste du dépôt s'il y en a une (plus propres), sinon les premiers connus.
            val m3u = members.firstOrNull { it.provider == null }
            first.copy(
                name = (m3u ?: first).name,
                logo = m3u?.logo ?: ordered.firstNotNullOfOrNull { it.logo },
                groups = ordered.flatMap { it.groups }.distinct(),
                country = ordered.firstNotNullOfOrNull { it.country },
                alternates = ordered.drop(1),
                mergeKey = k
            )
        }
    }

    private fun qualityRank(q: String?): Int = when (q?.uppercase(Locale.ROOT)) {
        "UHD", "4K" -> 0
        "FHD", "HD" -> 1
        null -> 2
        else -> 3
    }

    /** Source qui a fini par afficher l'image : elle sera essayée en premier la prochaine fois. */
    fun rememberWorking(key: String?, url: String?) {
        if (key.isNullOrBlank() || url.isNullOrBlank()) return
        runCatching { setKey(WORKING_FOLDER, key, url) }
    }

    fun lastWorking(key: String): String? =
        runCatching { getKey<String>(WORKING_FOLDER, key) }.getOrNull()
}
