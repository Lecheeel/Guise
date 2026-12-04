package io.github.lecheeel.guise.ui.screen.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.EnvironmentDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.screen.environment.EnvironmentReplayPanel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReplayLockedProfileRoute(@StringRes title: Int) {
    val nav = LocalNavHostController.current
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(title)) },
            navigationIcon = { ArrowBackButton() },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 680.dp)) {
                EnvironmentReplayPanel(
                    title = stringResource(R.string.environment_replay_active),
                    detail = stringResource(R.string.environment_replay_locked),
                    action = stringResource(R.string.environment_title),
                    active = true,
                    onAction = { nav.navigate(EnvironmentDestination) { launchSingleTop = true } },
                )
            }
        }
    }
}
