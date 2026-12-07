package com.missax.ui

import androidx.compose.ui.unit.dp

import androidx.compose.ui.graphics.Color

import androidx.compose.ui.Alignment

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.width

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.foundation.layout.fillMaxSize

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.background

import androidx.compose.foundation.clickable

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/**
 * Fenêtre de dialogue utilisable à la télécommande. Dans une fenêtre Dialog, rien n’a le
 * focus à l’ouverture et les flèches du D-pad ne le déplacent pas d’elles-mêmes : on donne
 * le focus au premier élément si le contenu ne l’a pas déjà pris, puis on relaie chaque
 * flèche non consommée vers le gestionnaire de focus.
 */
@Composable
fun TvDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    // Téléphone (demande du propriétaire : menus « grossiers ») : la fenêtre devient un panneau
    // posé en bas de l'écran, sur toute la largeur, avec une poignée ; toucher à côté la ferme.
    val compact = isCompact()
    val props = if (compact) DialogProperties(
        dismissOnBackPress = properties.dismissOnBackPress, dismissOnClickOutside = properties.dismissOnClickOutside,
        usePlatformDefaultWidth = false,
    ) else properties
    Dialog(onDismissRequest = onDismissRequest, properties = props) {
        if (compact) {
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                ) { if (properties.dismissOnClickOutside) onDismissRequest() },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) {},
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.padding(bottom = 6.dp).width(40.dp).height(4.dp).background(Color(0x66FFFFFF), RoundedCornerShape(2.dp)))
                    DialogBody(onDismissRequest, content)
                }
            }
        } else DialogBody(onDismissRequest, content)
    }
}

@Composable
private fun DialogBody(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    run {
        val focus = LocalFocusManager.current
        val group = remember { FocusRequester() }
        var inside by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            repeat(10) {
                delay(100)
                if (inside) return@LaunchedEffect
                runCatching { group.requestFocus() }
            }
        }
        Box(
            Modifier
                .onFocusChanged { inside = it.hasFocus }
                .focusRequester(group)
                .focusGroup()
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val dir = when (e.key) {
                        Key.DirectionUp -> FocusDirection.Up
                        Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionLeft -> FocusDirection.Left
                        Key.DirectionRight -> FocusDirection.Right
                        else -> return@onKeyEvent false
                    }
                    focus.moveFocus(dir)
                },
        ) { content() }
    }
}
