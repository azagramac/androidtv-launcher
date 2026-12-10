package dev.azagra.tvlauncher

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.azagra.tvlauncher.ui.TvLauncherRoot
import dev.azagra.tvlauncher.ui.theme.TvTheme

class MainActivity : ComponentActivity() {

    private val viewModel: TvLauncherViewModel by viewModels()
    private lateinit var container: TvLauncherContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        container = (application as TvLauncherApp).container
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            TvTheme {
                TvLauncherRoot(state = state, viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.apps.setUiVisible(true)
        container.previews.setUiVisible(true)
    }

    override fun onStop() {
        container.apps.setUiVisible(false)
        container.previews.setUiVisible(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pulsar HOME con el launcher ya abierto: volver a Inicio y reiniciar el foco.
        if (intent.action == Intent.ACTION_MAIN) viewModel.goHome()
    }
}
