package ru.er_log.dictate

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.navigation.compose.*

@Composable
internal fun DictateNavigation(
    firstRoute: String,
    showModels: Boolean = false,
    modelsOpened: () -> Unit = {},
    finishSetup: () -> Unit,
    setup: @Composable (openModels: () -> Unit, done: () -> Unit) -> Unit,
    home: @Composable (settings: () -> Unit) -> Unit,
    models: @Composable (fromSetup: Boolean, back: () -> Unit) -> Unit,
    settings: @Composable (openModels: () -> Unit, back: () -> Unit) -> Unit,
) {
    val navController = rememberNavController()
    val openModels: () -> Unit = {
        navController.navigate("models") { launchSingleTop = true }
    }
    LaunchedEffect(showModels) {
        if (showModels) {
            openModels()
            modelsOpened()
        }
    }
    // NavHost seeks these transitions as the system back gesture advances or cancels.
    NavHost(
        navController = navController,
        startDestination = firstRoute,
        popEnterTransition = {
            slideInHorizontally(tween(320)) { -it / 5 } +
                scaleIn(initialScale = 0.94f, animationSpec = tween(320))
        },
        popExitTransition = {
            slideOutHorizontally(tween(320)) { it } + fadeOut(tween(320))
        },
    ) {
        composable("setup") {
            setup(openModels) {
                finishSetup()
                navController.navigate("home") { popUpTo("setup") { inclusive = true } }
            }
        }
        composable("home") { home { navController.navigate("settings") } }
        composable("models") {
            val fromSetup = remember { navController.previousBackStackEntry?.destination?.route == "setup" }
            models(fromSetup) { navController.popBackStack() }
        }
        composable("settings") { settings(openModels) { navController.popBackStack() } }
    }
}
