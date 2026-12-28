package ru.er_log.dictate

import android.os.Bundle
import android.content.Intent
import ru.er_log.dictate.core.overlay.FloatingButtonService
import ru.er_log.dictate.core.tile.OverlayTileService
import androidx.compose.runtime.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.scaleIn
import ru.er_log.dictate.core.models.MODEL_SCREEN
import ru.er_log.dictate.feature.models.ModelsScreen
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat
import androidx.activity.compose.setContent
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import ru.er_log.dictate.core.theme.DictateTheme
import ru.er_log.dictate.feature.home.ui.HomeScreen
import ru.er_log.dictate.feature.settings.ui.SettingsScreen

class MainActivity : ComponentActivity() {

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
            FloatingButtonService.toggle(this, true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        enableOverlay = savedInstanceState == null && intent.action == OverlayTileService.OPEN_OVERLAY
        showModels = savedInstanceState == null && intent.action == MODEL_SCREEN
        setContent {
            val dark = isSystemInDarkTheme()
            SideEffect {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
            DictateTheme(darkTheme = dark) {
                val navController = rememberNavController()
                val openModels: () -> Unit = {
                    navController.navigate("models") { launchSingleTop = true }
                }
                LaunchedEffect(showModels) {
                    if (showModels) {
                        openModels()
                        showModels = false
                    }
                }
                // NavHost seeks these transitions as the system back gesture advances or cancels.
                NavHost(
                    navController = navController, startDestination = "home",
                    popEnterTransition = {
                        slideInHorizontally(tween(320)) { -it / 5 } +
                            scaleIn(initialScale = 0.94f, animationSpec = tween(320))
                    },
                    popExitTransition = { slideOutHorizontally(tween(320)) { it } },
                ) {
                    composable("home") {
                        HomeScreen(onModels = openModels, onNavigateToSettings = { navController.navigate("settings") })
                    }
                    composable("models") {
                        ModelsScreen(onBack = { navController.popBackStack() })
                    }
                    composable("settings") {
                        LifecycleStartEffect(Unit) {
                            FloatingButtonService.setSettingsVisible(true)
                            onStopOrDispose { FloatingButtonService.setSettingsVisible(false) }
                        }
                        SettingsScreen(onModels = openModels, onBack = { navController.popBackStack() })
                    }
                }
            }
        }
    }
}
