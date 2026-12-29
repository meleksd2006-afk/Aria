package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.ui.chat.ChatScreen
import com.example.ui.memory.MemoryScreen
import com.example.ui.settings.SettingsScreen

enum class Route { CHAT, MEMORY, SETTINGS }

@Composable
fun AriaAppRoot() {
    var route by remember { mutableStateOf(Route.CHAT) }

    AnimatedContent(
        targetState = route,
        transitionSpec = {
            if (targetState == Route.CHAT) {
                (slideInHorizontally { it / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 4 } + fadeOut())
            } else {
                (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally { it / 4 } + fadeOut())
            }
        },
        label = "aria_navigation"
    ) { target ->
        when (target) {
            Route.CHAT -> ChatScreen(
                onOpenMemory = { route = Route.MEMORY },
                onOpenSettings = { route = Route.SETTINGS }
            )
            Route.MEMORY -> MemoryScreen(onBack = { route = Route.CHAT })
            Route.SETTINGS -> SettingsScreen(onBack = { route = Route.CHAT })
        }
    }
}
