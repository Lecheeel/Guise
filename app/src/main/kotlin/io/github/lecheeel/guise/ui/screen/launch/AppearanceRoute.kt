package io.github.lecheeel.guise.ui.screen.launch

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ThemeColorDestination
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.theme.AppearancePreferences
import io.github.lecheeel.guise.ui.theme.ThemeMode
import io.github.lecheeel.guise.ui.theme.primaryLight
import io.github.lecheeel.guise.ui.theme.themeColorHex
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceRoute() {
    val preferences = koinInject<AppearancePreferences>()
    val appearance by preferences.appearance.collectAsStateWithLifecycle()
    val nav = LocalNavHostController.current
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.appearance_title)) },
            navigationIcon = { ArrowBackButton() },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)
            ) {
                Text(
                    stringResource(R.string.appearance_theme),
                    Modifier.padding(start = 4.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.selectableGroup()) {
                        ThemeMode.entries.forEach { mode ->
                            if (mode != ThemeMode.SYSTEM) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            val selected = appearance.mode == mode
                            ListItem(
                                content = { Text(stringResource(mode.label)) },
                                trailingContent = { RadioButton(selected, onClick = null) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.selectable(selected, role = Role.RadioButton) { preferences.setMode(mode) },
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.appearance_colors),
                    Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column {
                        val wallpaperSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        if (wallpaperSupported) {
                            ListItem(
                                content = { Text(stringResource(R.string.appearance_dynamic_color)) },
                                supportingContent = { Text(stringResource(R.string.appearance_dynamic_description)) },
                                trailingContent = { Switch(appearance.dynamicColor, onCheckedChange = null) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.toggleable(
                                    appearance.dynamicColor, role = Role.Switch, onValueChange = preferences::setDynamicColor,
                                ),
                            )
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        }
                        val customColor = appearance.customColor
                        val dynamic = wallpaperSupported && appearance.dynamicColor
                        ListItem(
                            content = { Text(stringResource(R.string.appearance_custom_color)) },
                            supportingContent = {
                                Text(when {
                                    dynamic -> stringResource(R.string.appearance_custom_color_wallpaper)
                                    customColor != null -> themeColorHex(customColor)
                                    else -> stringResource(R.string.appearance_default_colors)
                                })
                            },
                            leadingContent = {
                                Box(Modifier.size(32.dp).clip(CircleShape).background(customColor?.let(::Color) ?: primaryLight))
                            },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable(role = Role.Button) { nav.navigate(ThemeColorDestination) },
                        )
                    }
                }
                Text(
                    stringResource(R.string.appearance_motion),
                    Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    val reduceMotion = appearance.reduceNavigationMotion
                    ListItem(
                        content = { Text(stringResource(R.string.appearance_reduce_motion)) },
                        supportingContent = { Text(stringResource(R.string.appearance_reduce_motion_description)) },
                        trailingContent = { Switch(reduceMotion, onCheckedChange = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.toggleable(
                            reduceMotion, role = Role.Switch, onValueChange = preferences::setReduceNavigationMotion,
                        ),
                    )
                }
            }
        }
    }
}

internal val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.appearance_system
        ThemeMode.LIGHT -> R.string.appearance_light
        ThemeMode.DARK -> R.string.appearance_dark
    }
