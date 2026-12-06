package com.privateai.chat

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.privateai.chat.core.ChatEffect
import com.privateai.chat.ui.AppTheme
import com.privateai.chat.ui.ChatScreen
import com.privateai.chat.ui.MemoryScreen
import com.privateai.chat.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { App(vm, ::openUrl) } }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
        }
    }
}

private enum class Screen { CHAT, SETTINGS, MEMORY }

@Composable
private fun App(vm: ChatViewModel, openUrl: (String) -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.CHAT) }

    // Location permission is only asked when a search needs it and the user enabled Location.
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.onLocationPermissionResult(it)
    }
    LaunchedEffect(Unit) {
        vm.permissionRequests.collect { permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
    }
    LaunchedEffect(Unit) {
        vm.effects.collect { if (it is ChatEffect.OpenUrl) openUrl(it.url) }
    }

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            (slideInHorizontally { if (forward) it / 4 else -it / 4 } + fadeIn()) togetherWith
                (slideOutHorizontally { if (forward) -it / 4 else it / 4 } + fadeOut())
        },
        label = "screens",
    ) { current ->
        when (current) {
            Screen.CHAT -> ChatScreen(vm, openUrl, onSettings = { screen = Screen.SETTINGS })
            Screen.SETTINGS -> {
                BackHandler { screen = Screen.CHAT }
                SettingsScreen(vm, onBack = { screen = Screen.CHAT }, onMemory = { vm.refreshMemory(); screen = Screen.MEMORY })
            }
            Screen.MEMORY -> {
                BackHandler { screen = Screen.SETTINGS }
                MemoryScreen(vm, onBack = { screen = Screen.SETTINGS })
            }
        }
    }
}
