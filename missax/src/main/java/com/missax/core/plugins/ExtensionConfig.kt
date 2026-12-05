package com.missax.core.plugins

import org.json.JSONObject

/**
 * extensions/config.json : la liste des extensions de MISSA (même fichier que MISSA TV 360
 * PLUS). Pour chaque extension : son dépôt, son nom interne et ses univers.
 */
data class ExtensionEntry(
    val repositoryUrl: String,
    val internalName: String,
    val name: String?,
    val universes: Set<String>,
)

object ExtensionConfig {
    const val PATH = "extensions/config.json"

    /** Comme [parse], mais une liste vide est valable (configuration de l'appareil). */
    fun parseList(text: String): List<ExtensionEntry>? = runCatching {
        if (JSONObject(text).optJSONArray("extensions")?.length() == 0) emptyList() else parse(text)
    }.getOrNull()

    /** Même format que extensions/config.json. [universes] remplace les univers d'une entrée. */
    fun toJson(list: List<ExtensionEntry>, universes: (ExtensionEntry) -> Set<String> = { it.universes }): String {
        val arr = org.json.JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject().put("depot", e.repositoryUrl).put("extension", e.internalName)
                    .apply { e.name?.let { put("nom", it) } }
                    .put("univers", org.json.JSONArray(universes(e).toList()))
            )
        }
        return JSONObject().put("extensions", arr).toString(2)
    }

    fun parse(text: String): List<ExtensionEntry>? = runCatching {
        val list = JSONObject(text).getJSONArray("extensions")
        (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val repo = o.optString("depot").trim()
            val internal = o.optString("extension").trim()
            if (!repo.startsWith("https://") || internal.isEmpty()) return@mapNotNull null
            val universes = o.optJSONArray("univers")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet()
            }.orEmpty()
            ExtensionEntry(repo, internal, o.optString("nom").takeIf { it.isNotBlank() }, universes)
        }.distinctBy { it.repositoryUrl to it.internalName.lowercase() }
    }.getOrNull()?.takeIf { it.isNotEmpty() }
}
