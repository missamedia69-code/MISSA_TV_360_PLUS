package com.lagradost.cloudstream3.plugins

/** Extension installée, telle que la décrit CloudStream. */
data class PluginData(
    val internalName: String,
    val url: String?,
    val isOnline: Boolean,
    val filePath: String,
    val version: Int,
)

/**
 * Gestionnaire d'extensions de CloudStream, appelé par quelques extensions (IPTVProvider,
 * XtreamIPTVProvider). MISSA X TV gère ses extensions lui-même (com.missax) : liste vide,
 * déchargement sans effet.
 */
object PluginManager {
    fun getPluginsOnline(): Array<PluginData> = emptyArray()
    fun getPluginsLocal(): Array<PluginData> = emptyArray()
    fun unloadPlugin(absolutePath: String) {}
}
