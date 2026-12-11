package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources
import kotlin.Throws

/** Contrat extensions : même classe que dans MISSA TV 360 PLUS (37 extensions sur 38). */
abstract class Plugin : BasePlugin() {
    /**
     * Called when your Plugin is loaded
     * @param context Context
     */
    @Throws(Throwable::class)
    open fun load(context: Context) {
        // If not overridden by an extension then try the cross-platform load()
        load()
    }

    /**
     * This will contain your resources if you specified requiresResources in gradle
     */
    var resources: Resources? = null

    /**
     * This will add a button in the settings allowing you to add custom settings
     */
    var openSettings: ((context: Context) -> Unit)? = null

    /** Actions au clic sur une vidéo (CloudStream) : sans équivalent dans MISSA X TV, ignorées. */
    fun registerVideoClickAction(action: com.lagradost.cloudstream3.actions.VideoClickAction) {}

    companion object {
        /** Champ ajouté par le compilateur Compose aux extensions compilées avec Compose. */
        @JvmField
        val `$stable`: Int = 0
    }
}
