package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.ClipperKitRoot
import com.example.ui.theme.ClipperKitTheme
import com.example.viewmodel.ClipperViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appContainer = (application as ClipperKitApp).container
        setContent {
            val viewModel: ClipperViewModel = viewModel(
                factory = ClipperViewModel.Factory(appContainer)
            )
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()

            ClipperKitTheme(themeMode = themeMode) {
                ClipperKitRoot(viewModel = viewModel)
            }
        }
    }
}
