package com.missax.core.universe

import android.util.Log
import com.missax.core.catalog.XRow
import com.missax.core.universe.Universes.Placed
import java.io.File
import java.util.IdentityHashMap

/**
 * Classement du catalogue gardé sur le disque, une ligne par rangée : au démarrage, seules les
 * rangées nouvelles ou changées sont reclassées.
 *
 * L'ancienne mémoire (20 000 titres, les plus anciens sortant d'abord) ne servait à rien dès que le
 * catalogue était plus grand : lue dans l'ordre, chaque entrée était chassée juste avant d'être
 * redemandée. Sur une TV, tout était reclassé à chaque démarrage (plus d'une minute).
 */
internal class SavedSort(private val file: File) {
    private var lines: HashMap<Long, String>? = null
    private val written = HashSet<Long>()

    fun load() {
        if (!file.isFile) return
        val map = HashMap<Long, String>()
        runCatching {
            file.bufferedReader().useLines { all ->
                val it = all.iterator()
                if (!it.hasNext() || it.next() != VERSION) return@useLines
                for (line in it) {
                    val tab = line.indexOf('\t')
                    if (tab > 0) map[line.substring(0, tab).toLong()] = line.substring(tab + 1)
                }
            }
        }.onFailure { Log.w(TAG, "Classement illisible : $it"); map.clear() }
        written += map.keys
        lines = map
    }

    fun release() { lines = null }

    /** Places gardées de cette rangée, ou null si elle est nouvelle ou a changé. */
    fun find(row: XRow, universes: Set<String>): List<Placed>? {
        val line = lines?.remove(idOf(row, universes)) ?: return null
        return runCatching { decode(line, row) }.getOrNull()
    }

    private val names = HashMap<String, String>()
    private val lists = HashMap<String, List<String>>()

    private fun decode(line: String, row: XRow): List<Placed>? {
        val items = line.split(ITEM)
        if (items.size != row.items.size) return null
        val out = ArrayList<Placed>(items.size * 2)
        items.forEachIndexed { i, text ->
            if (text.isEmpty()) return@forEachIndexed
            val item = row.items[i]
            val parts = text.split(PLACE)
            for (n in 1 until parts.size) {
                val p = parts[n]
                val colon = p.indexOf(':')
                val u = p.substring(0, colon).let { names.getOrPut(it) { it } }
                val cats = p.substring(colon + 1).let { lists.getOrPut(it) { it.split(',') } }
                out += Placed(u, item, "$u::${parts[0]}|${Universes.groupOf(item.type)}", cats)
            }
        }
        return out
    }

    private fun encode(row: XRow, placed: List<Placed>): String? {
        var next = 0
        val text = buildString {
            row.items.forEachIndexed { i, item ->
                if (i > 0) append(ITEM)
                var first = true
                while (next < placed.size && placed[next].item === item) {
                    val p = placed[next++]
                    if (first) append(p.key.substringAfter("::").substringBeforeLast('|'))
                    first = false
                    append(PLACE).append(p.universe).append(':').append(p.categories.joinToString(","))
                }
            }
        }
        return text.takeIf { next == placed.size && '\n' !in it && '\r' !in it }
    }

    /** Pendant une récolte, on n'écrit que par gros paquets de rangées nouvelles. */
    fun save(rows: IdentityHashMap<XRow, Pair<Set<String>, List<Placed>>>, harvesting: Boolean) {
        if (rows.isEmpty()) return
        val ids = rows.entries.associateTo(HashMap(rows.size * 2)) { (row, p) -> idOf(row, p.first) to (row to p.second) }
        val fresh = ids.keys.count { it !in written }
        if (fresh < (if (harvesting) 80 else 1)) return
        runCatching {
            val tmp = File(file.parentFile, file.name + ".part")
            tmp.bufferedWriter().use { w ->
                w.write(VERSION); w.write("\n")
                for ((id, v) in ids) {
                    val line = encode(v.first, v.second) ?: continue
                    w.write(id.toString()); w.write("\t"); w.write(line); w.write("\n")
                }
            }
            if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
            written.clear(); written += ids.keys
        }.onFailure { Log.w(TAG, "Classement non gardé : $it") }
    }

    private fun idOf(row: XRow, universes: Set<String>): Long {
        var h = row.source.hashCode().toLong()
        fun mix(v: Int) { h = h * 1_000_003L + v }
        mix(row.title.hashCode())
        mix(universes.sorted().hashCode())
        for (i in row.items) { mix(i.name.hashCode()); mix(i.url.hashCode()); mix(i.type?.name.hashCode()) }
        return h
    }

    private companion object {
        const val TAG = "MissaXUniverses"
        /** À changer avec les règles de classement ; change aussi à chaque version de l'application. */
        val VERSION = "1-" + com.missax.BuildConfig.VERSION_CODE
        const val ITEM = '\u0001'
        const val PLACE = '\u0002'
    }
}
