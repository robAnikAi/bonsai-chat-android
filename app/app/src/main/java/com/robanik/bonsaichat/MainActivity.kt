package com.robanik.bonsaichat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.robanik.bonsaichat.ui.AppViewModel
import com.robanik.bonsaichat.ui.BonsaiChatTheme
import com.robanik.bonsaichat.ui.ChatApp

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BonsaiChatTheme {
                ChatApp(viewModel)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) viewModel.stopServer()
        super.onDestroy()
    }
}
