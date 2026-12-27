package dev.azagra.tvlauncher

import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.azagra.tvlauncher.ui.TvLauncherRoot
import dev.azagra.tvlauncher.ui.theme.TvTheme

private const val READ_TV_LISTINGS = "android.permission.READ_TV_LISTINGS"

class MainActivity : ComponentActivity() {

    private val viewModel: TvLauncherViewModel by viewModels()
    private lateinit var container: TvLauncherContainer
    private var firstFocusHandled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TvDiagLog.lifecycle("onCreate", "savedState=${savedInstanceState != null} action=${intent?.action}")
        enableEdgeToEdge()
        configureRefreshRate()
        container = (application as TvLauncherApp).container
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            TvTheme {
                TvLauncherRoot(state = state, viewModel = viewModel)
            }
        }
    }

    private fun configureRefreshRate() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                if (!window.frameRateBoostOnTouchEnabled) {
                    window.frameRateBoostOnTouchEnabled = true
                }
            }
            val d = display ?: return
            val cur = d.mode
            val best = d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate }
                ?: return
            if (window.attributes.preferredDisplayModeId != best.modeId) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = best.modeId
                window.attributes = attrs
            }
        }
    }

    private val tvListingsPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) container.previews.onTvListingsChanged()
        }

    override fun onStart() {
        super.onStart()
        TvDiagLog.lifecycle("onStart")
        container.isHomeVisible = true
        container.network.refresh()
        container.apps.setUiVisible(true)
        container.previews.setUiVisible(true)
        viewModel.setForeground(true)
    }

    override fun onResume() {
        super.onResume()
        TvDiagLog.lifecycle("onResume")
    }

    override fun onPause() {
        TvDiagLog.lifecycle("onPause")
        super.onPause()
    }

    override fun onStop() {
        TvDiagLog.lifecycle("onStop")
        viewModel.setForeground(false)
        container.isHomeVisible = false
        container.apps.setUiVisible(false)
        container.previews.setUiVisible(false)
        super.onStop()
    }

    override fun onDestroy() {
        TvDiagLog.lifecycle("onDestroy", "isFinishing=$isFinishing")
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        TvDiagLog.lifecycle("onWindowFocusChanged", "hasFocus=$hasFocus")
        if (hasFocus && !firstFocusHandled) {
            firstFocusHandled = true
            viewModel.onFirstFrameDrawn()
            if (checkSelfPermission(READ_TV_LISTINGS) != PackageManager.PERMISSION_GRANTED) {
                tvListingsPermission.launch(READ_TV_LISTINGS)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        TvDiagLog.lifecycle("onNewIntent", "action=${intent.action} categories=${intent.categories}")
        // Pulsar HOME con el launcher ya abierto: volver a Inicio y reiniciar el foco.
        if (intent.action == Intent.ACTION_MAIN) viewModel.goHome()
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        dev.azagra.tvlauncher.ui.InputActivity.markKey()
        val consumed = super.dispatchKeyEvent(event)
        TvDiagLog.key(event, consumed)
        return consumed
    }
}
