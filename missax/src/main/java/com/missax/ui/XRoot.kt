package com.missax.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.missax.core.player.XPlayer

@Composable
fun XRoot() {
    val activity = LocalContext.current as Activity
    XTheme {
        BackHandler {
            val leaving = Nav.current
            if (!Nav.back()) activity.finish()
            else if (leaving is Screen.Player) XPlayer.stop()
        }
        Box(Modifier.fillMaxSize().background(XColors.Background)) {
            when (val screen = Nav.current) {
                Screen.Home -> HomeScreen()
                is Screen.Detail -> DetailScreen(screen.item)
                is Screen.Player -> PlayerScreen(screen.zap)
            }
        }
    }
}
