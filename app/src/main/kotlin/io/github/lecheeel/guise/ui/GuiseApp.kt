package io.github.lecheeel.guise.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.client.FrameworkClient
import androidx.compose.ui.platform.LocalResources
import io.github.lecheeel.guise.ui.theme.AppTheme
import kotlinx.coroutines.launch


val LocalNavHostController: ProvidableCompositionLocal<NavHostController> =
    staticCompositionLocalOf { error("Not provided") }

val LocalSnackBarHostState: ProvidableCompositionLocal<SnackbarHostState> =
    staticCompositionLocalOf { error("Not provided") }

internal val LocalShowMessage = staticCompositionLocalOf<(Int) -> Unit> { error("Not provided") }

@Composable
fun GuiseApp(
    navController: NavHostController = rememberNavController(),
    hostState: SnackbarHostState = remember { SnackbarHostState() }
) {
    AppTheme {
        val resources = LocalResources.current
        val scope = rememberCoroutineScope()
        CompositionLocalProvider(
            LocalNavHostController provides navController,
            LocalSnackBarHostState provides hostState,
            LocalShowMessage provides { message -> scope.launch { hostState.showSnackbar(resources.getString(message)) } },
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets(0),
                snackbarHost = {
                    SnackbarHost(hostState = LocalSnackBarHostState.current) {
                        Snackbar(snackbarData = it)
                    }
                }
            ) { innerPadding ->
                GuiseNavHost(
                    modifier = Modifier.padding(innerPadding),
                    navController = navController,
                )

                LaunchedEffect(hostState, resources) {
                    FrameworkClient.events.collect { message -> hostState.showSnackbar(resources.getString(message)) }
                }
            }
        }
    }
}
