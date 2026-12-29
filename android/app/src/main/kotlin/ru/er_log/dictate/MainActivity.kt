package ru.er_log.dictate

import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import org.koin.android.ext.android.get
import ru.er_log.dictate.core.models.ModelStore
import ru.er_log.dictate.core.updates.Updates
import ru.er_log.dictate.core.updates.InstallState
import ru.er_log.dictate.feature.permissions.data.accessibilityEnabled
import ru.er_log.dictate.core.accessibility.PasteAccessibilityService
import ru.er_log.dictate.feature.permissions.ui.SetupScreen
import android.content.Intent
import ru.er_log.dictate.core.overlay.FloatingButtonService
import ru.er_log.dictate.core.tile.OverlayTileService
import androidx.compose.runtime.*
import ru.er_log.dictate.core.models.MODEL_SCREEN
import ru.er_log.dictate.feature.models.ModelsScreen
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat
import androidx.activity.compose.setContent
import ru.er_log.dictate.core.theme.DictateTheme
import ru.er_log.dictate.feature.home.ui.HomeScreen
import ru.er_log.dictate.feature.settings.ui.SettingsScreen

class MainActivity : AppCompatActivity() {

    private var enableOverlay = false
    private var showModels by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        enableOverlay = intent.action == OverlayTileService.OPEN_OVERLAY
        showModels = intent.action == MODEL_SCREEN
    }

    override fun onPostResume() {
        super.onPostResume()
        if (enableOverlay) {
            enableOverlay = false
            FloatingButtonService.setEnabled(this, true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            val updates = withContext(Dispatchers.IO) { get<Updates>().also { it.schedule() } }
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                updates.installer.status.collect { status ->
                    if (status is InstallState.Confirm) {
                        updates.installer.confirming()
                        try {
                            startActivity(status.intent)
                        } catch (_: RuntimeException) {
                            updates.installer.failed()
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // A service bind may finish after the settings activity has returned.
                PasteAccessibilityService.connected.collectLatest {
                    FloatingButtonService.onResume(this@MainActivity)
                }
            }
        }
        val setup = getSharedPreferences("setup", MODE_PRIVATE)
        enableOverlay = savedInstanceState == null && intent.action == OverlayTileService.OPEN_OVERLAY
        showModels = savedInstanceState == null && intent.action == MODEL_SCREEN
        setContent {
            val initialRoute by produceState<String?>(null) {
                value = withContext(Dispatchers.IO) {
                    // Older clients had no setup flag. Record false on a fresh install so an
                    // interrupted wizard resumes even after a language has been downloaded.
                    if (!setup.contains("complete")) {
                        val legacyModel = getSharedPreferences("speech", MODE_PRIVATE).contains("active")
                        val existing = legacyModel || accessibilityEnabled(applicationContext)
                        setup.edit().putBoolean("complete", existing).apply()
                    }
                    get<ModelStore>() // Scan model files off the UI thread before composing the first screen.
                    if (setup.getBoolean("complete", false)) "home" else "setup"
                }
            }
            val firstRoute = initialRoute ?: return@setContent
            val dark = isSystemInDarkTheme()
            SideEffect {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
            DictateTheme(darkTheme = dark) {
                DictateNavigation(
                    firstRoute, showModels, modelsOpened = { showModels = false },
                    finishSetup = { setup.edit().putBoolean("complete", true).apply() },
                    setup = { open, done -> SetupScreen(open, done) },
                    home = { HomeScreen(onNavigateToSettings = it) },
                    models = { fromSetup, back -> ModelsScreen(fromSetup, back) },
                    settings = { open, back -> SettingsScreen(onModels = open, onBack = back) },
                )
            }
        }
    }
}
