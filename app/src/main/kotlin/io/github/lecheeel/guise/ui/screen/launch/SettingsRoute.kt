package io.github.lecheeel.guise.ui.screen.launch

import android.app.LocaleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.AboutDestination
import io.github.lecheeel.guise.ui.AppearanceDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.UpdatesDestination
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.theme.AppearancePreferences
import io.github.lecheeel.guise.update.UpdateChecks
import org.koin.compose.koinInject

@Composable
internal fun SettingsRoute() {
    val nav = LocalNavHostController.current
    val preferences = koinInject<AppearancePreferences>()
    val appearance by preferences.appearance.collectAsStateWithLifecycle()
    val updates = koinInject<UpdateChecks>()
    val updateStatus by updates.state.collectAsStateWithLifecycle()
    InformationScaffold(stringResource(R.string.app_settings_title)) { content ->
        InformationColumn(content) {
            SettingGroup {
                SettingLink(
                    Icons.Outlined.Palette,
                    stringResource(R.string.appearance_title),
                    stringResource(appearance.mode.label),
                ) { nav.navigate(AppearanceDestination) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    SettingDivider()
                    AppLanguageSetting()
                }
                SettingDivider()
                SettingLink(
                    Icons.Outlined.SystemUpdateAlt,
                    stringResource(R.string.updates_title),
                    updateStatus.reminder?.let { stringResource(R.string.update_available, it.name) }
                        ?: stringResource(R.string.update_installed_version, BuildConfig.VERSION_NAME),
                ) { nav.navigate(UpdatesDestination) }
                SettingDivider()
                SettingLink(
                    Icons.Outlined.Info,
                    stringResource(R.string.about_title),
                    stringResource(R.string.about_summary),
                ) { nav.navigate(AboutDestination) }
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AppLanguageSetting() {
    val context = LocalContext.current
    val showMessage = LocalShowMessage.current
    val locale = context.getSystemService(LocaleManager::class.java)?.applicationLocales?.get(0)
    SettingLink(
        Icons.Outlined.Language,
        stringResource(R.string.app_language_title),
        locale?.getDisplayName(locale) ?: stringResource(R.string.app_language_system),
    ) {
        val packageUri = Uri.fromParts("package", context.packageName, null)
        try {
            context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, packageUri))
        } catch (_: ActivityNotFoundException) {
            showMessage(R.string.app_language_settings_unavailable)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InformationScaffold(title: String, backEnabled: Boolean = true, content: @Composable (Modifier) -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = { ArrowBackButton(enabled = backEnabled) })
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            content(Modifier.widthIn(max = 640.dp).fillMaxWidth())
        }
    }
}

@Composable
internal fun InformationColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
internal fun SettingGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(content = content)
    }
}

@Composable
internal fun SettingDivider() = HorizontalDivider(Modifier.padding(start = 56.dp, end = 16.dp))

@Composable
internal fun SettingLink(
    icon: ImageVector,
    title: String,
    detail: String? = null,
    external: Boolean = false,
    open: () -> Unit,
) {
    ListItem(
        content = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = {
            Icon(
                if (external) Icons.AutoMirrored.Outlined.OpenInNew else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = if (external) stringResource(R.string.opens_in_browser) else null,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button, onClick = open),
    )
}
