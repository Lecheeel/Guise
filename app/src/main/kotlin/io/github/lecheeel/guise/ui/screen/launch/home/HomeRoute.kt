package io.github.lecheeel.guise.ui.screen.launch.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph

@Destination<RootGraph>
@Composable
fun HomeRoute() {
    AppOverrides(rememberHomeCoordinator())
}

@Composable
private fun AppOverrides(
    coordinator: HomeCoordinator
) {
    // State observing and declarations
    val uiState by coordinator.screenStateFlow.collectAsStateWithLifecycle(HomeState())

    // UI Actions
    val actions = rememberHomeActions(coordinator)

    // UI Rendering
    HomeScreen(uiState, actions)
}


@Composable
fun rememberHomeActions(coordinator: HomeCoordinator): HomeActions {
    return remember(coordinator) {
        coordinator.run {
            HomeActions(
                onAppQueryChange = viewModel::onAppQueryChange,
                onAppClick = ::onAppLick
            )
        }
    }
}
