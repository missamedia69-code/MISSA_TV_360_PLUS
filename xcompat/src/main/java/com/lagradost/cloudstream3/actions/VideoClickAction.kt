package com.lagradost.cloudstream3.actions

/**
 * Action proposée au clic sur une vidéo (caster, ouvrir ailleurs…) dans CloudStream.
 * MISSA X TV n'a pas ce menu : la classe existe pour que les extensions qui en déclarent
 * (M6Plus, RMCPlus, TF1Plus) se chargent. Leurs actions sont ignorées.
 */
abstract class VideoClickAction
