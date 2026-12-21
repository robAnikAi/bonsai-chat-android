package com.robanik.bonsaichat.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ChatApp(vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importModel(uri)
    }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            vm.clearMessage()
        }
    }

    BackHandler(enabled = state.screen != Screen.Models) {
        when (state.screen) {
            Screen.Settings -> vm.navigate(Screen.Models)
            Screen.Chat -> vm.navigate(Screen.Models)
            else -> Unit
        }
    }

    when (state.screen) {
        Screen.Models -> ModelsScreen(
            state = state,
            onOpenChat = { row -> vm.openChat(row) },
            onDownload = { vm.download(it) },
            onCancelDownload = { vm.cancelDownload(it) },
            onDelete = { vm.deleteModel(it) },
            onImport = { importLauncher.launch(arrayOf("*/*")) },
            onOpenSettings = { vm.navigate(Screen.Settings) },
        )
        Screen.Chat -> ChatScreen(
            vm = vm,
            state = state,
            onBack = { vm.navigate(Screen.Models) },
        )
        Screen.Settings -> SettingsScreen(
            vm = vm,
            state = state,
            onBack = { vm.navigate(Screen.Models) },
        )
    }
}
