package io.github.lecheeel.guise.ui.screen.startup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R

@Composable
internal fun StartupSetupScreen(
    step: StartupStep,
    @StringRes action: Int,
    busy: Boolean,
    rootDenied: Boolean,
    settingsFailed: Boolean,
    onAction: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val stage = when (step) {
        StartupStep.WELCOME -> 0
        StartupStep.FRAMEWORK -> 1
        StartupStep.ROOT -> 2
        StartupStep.PERMISSIONS, StartupStep.APP_LIST, StartupStep.UPDATES -> 3
        StartupStep.BATTERY_EXEMPTION, StartupStep.BACKGROUND_RESTRICTION -> 4
        StartupStep.READY -> 5
    }
    val detail = when (step) {
        StartupStep.WELCOME -> R.string.startup_intro
        StartupStep.FRAMEWORK -> R.string.startup_framework_help
        StartupStep.ROOT -> if (rootDenied && !busy) R.string.startup_root_denied else R.string.startup_root_help
        StartupStep.PERMISSIONS -> R.string.startup_permission_help
        StartupStep.APP_LIST -> R.string.startup_app_list_help
        StartupStep.UPDATES -> R.string.startup_updates_help
        StartupStep.BATTERY_EXEMPTION -> R.string.startup_battery_help
        StartupStep.BACKGROUND_RESTRICTION -> R.string.startup_background_help
        StartupStep.READY -> R.string.startup_ready
    }

    Surface(color = colors.surface, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 528.dp).fillMaxSize().testTag("startup-setup")) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    StartupHero()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        repeat(4) { index ->
                            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(
                                if (index + 1 <= stage) colors.primary else colors.surfaceContainerHigh,
                            ))
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StartupStage(R.string.startup_framework, R.drawable.startup_framework, 1, stage)
                        StartupStage(R.string.startup_root, R.drawable.startup_root, 2, stage)
                        StartupStage(R.string.startup_permissions, R.drawable.startup_permissions, 3, stage)
                        StartupStage(R.string.startup_battery, R.drawable.startup_battery, 4, stage)
                    }
                    Text(stringResource(if (settingsFailed) R.string.startup_settings_failed else detail),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (settingsFailed) colors.error else colors.onSurfaceVariant)
                }
                Button(
                    onClick = onAction,
                    enabled = !busy,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp)
                        .fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.padding(end = 10.dp).size(18.dp), strokeWidth = 2.dp,
                            color = colors.primary)
                    }
                    Text(stringResource(if (busy) R.string.startup_checking else action))
                }
            }
        }
    }
}

@Composable
private fun StartupHero() {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.tertiaryContainer)))
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.labelLarge,
                    color = colors.onPrimaryContainer)
                Text(stringResource(R.string.startup_title), color = colors.onPrimaryContainer,
                    style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            }
            Icon(painterResource(R.drawable.startup_shield), null, Modifier.size(84.dp), tint = colors.onPrimaryContainer)
        }
    }
}

@Composable
private fun StartupStage(@StringRes title: Int, @DrawableRes icon: Int, position: Int, current: Int) {
    val colors = MaterialTheme.colorScheme
    val selected = position == current
    val completed = position < current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(
                if (selected) colors.primary else colors.surfaceContainerHigh,
            ), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.size(20.dp),
                    tint = if (selected) colors.onPrimary else colors.primary)
            }
            Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (completed) {
                Icon(painterResource(R.drawable.startup_check), stringResource(R.string.startup_completed),
                    Modifier.size(20.dp), tint = colors.primary)
            }
        }
    }
}
