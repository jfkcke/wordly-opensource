package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.WordlyAppShell
import com.example.ui.lab.ModelLabViewModel
import com.example.ui.theme.WordlyTheme

class MainActivity : ComponentActivity() {

    private var openSetupRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openSetupRequested = intent?.getBooleanExtra(EXTRA_OPEN_SETUP, false) == true
        enableEdgeToEdge()
        setContent {
            val viewModel: ModelLabViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            WordlyTheme(themeMode = settings.themeMode) {
                WordlyAppShell(
                    viewModel = viewModel,
                    openSetupRequested = openSetupRequested,
                    onSetupRequestHandled = { openSetupRequested = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_SETUP, false)) {
            openSetupRequested = true
        }
    }

    companion object {
        const val EXTRA_OPEN_SETUP = "extra_open_setup"
    }
}
