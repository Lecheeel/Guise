package io.github.lecheeel.guise.ui.screen.launch

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmapOrNull
import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.AttributionDestination
import io.github.lecheeel.guise.ui.AttributionsDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
internal fun AboutRoute() {
    val nav = LocalNavHostController.current
    val openLink = externalLinkOpener()
    InformationScaffold(stringResource(R.string.about_title)) { content ->
        InformationColumn(content) {
            InstalledAppInfo()
            SettingGroup {
                SettingLink(
                    Icons.Outlined.Code,
                    stringResource(R.string.about_source_code),
                    stringResource(R.string.about_maintained_by),
                    external = true,
                ) { openLink(GUISE_PROJECT_URL) }
                SettingDivider()
                SettingLink(
                    Icons.Outlined.ReportProblem,
                    stringResource(R.string.about_report_issue),
                    detail = "GitHub Issues",
                    external = true,
                ) { openLink("$GUISE_PROJECT_URL/issues") }
            }
            SettingGroup {
                SettingLink(
                    Icons.Outlined.History,
                    stringResource(R.string.about_original_project),
                    detail = "Lortunate (Houvven)",
                    external = true,
                ) { openLink(ORIGINAL_GUISE_URL) }
                SettingDivider()
                SettingLink(Icons.Outlined.Description, stringResource(R.string.attributions_title)) {
                    nav.navigate(AttributionsDestination)
                }
            }
        }
    }
}

@Composable
private fun InstalledAppInfo() {
    val context = LocalContext.current
    val size = 56.dp
    val pixels = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    val icon = remember(context, pixels) {
        context.packageManager.getApplicationIcon(context.applicationInfo).toBitmapOrNull(pixels, pixels)?.asImageBitmap()
    }
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Image(icon, contentDescription = null, Modifier.size(size))
            } else {
                Icon(Icons.Outlined.Info, contentDescription = null, Modifier.size(size))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
internal fun AttributionsRoute() {
    val nav = LocalNavHostController.current
    val select: (Attribution) -> Unit = { nav.navigate(AttributionDestination(it.id)) }
    InformationScaffold(stringResource(R.string.attributions_title)) { content ->
        LazyColumn(content, contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
            item { AttributionHeading(R.string.attributions_data) }
            items(dataAttributions, key = Attribution::id) { entry ->
                SettingLink(Icons.Outlined.FolderOpen, entry.name, entry.description?.let { stringResource(it) }) { select(entry) }
            }
            item { AttributionHeading(R.string.attributions_libraries) }
            items(libraryAttributions, key = Attribution::id) { entry ->
                SettingLink(Icons.Outlined.Code, entry.name, entry.license?.let { stringResource(it) }) { select(entry) }
            }
        }
    }
}

@Composable
private fun AttributionHeading(@StringRes title: Int) {
    Text(
        stringResource(title),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
internal fun AttributionDetailRoute(id: String) {
    val entry = dataAttributions.firstOrNull { it.id == id } ?: libraryAttributions.firstOrNull { it.id == id }
    val openLink = externalLinkOpener()
    InformationScaffold(entry?.name ?: stringResource(R.string.attributions_title)) { content ->
        InformationColumn(content) {
            if (entry == null) {
                Text(stringResource(R.string.attribution_unavailable))
                return@InformationColumn
            }
            entry.description?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) }
            SettingGroup {
                SettingLink(Icons.Outlined.Link, stringResource(R.string.attribution_upstream), external = true) {
                    openLink(entry.sourceUrl)
                }
            }
            entry.noticeAsset?.let { AttributionDocument(R.string.attribution_notice, it) }
            entry.licenseAsset?.let { asset -> entry.license?.let { AttributionDocument(it, asset) } }
        }
    }
}

@Composable
private fun AttributionDocument(@StringRes title: Int, assetPath: String) {
    val assets = LocalContext.current.assets
    val text by produceState<String?>(null, assets, assetPath) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (_: IOException) {
                ""
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        val document = text
        when {
            document == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            document.isEmpty() -> Text(stringResource(R.string.attribution_read_failed))
            else -> SettingGroup {
                SelectionContainer(Modifier.padding(16.dp)) {
                    Text(document, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun externalLinkOpener(): (String) -> Unit {
    val handler = LocalUriHandler.current
    val showMessage = LocalShowMessage.current
    return { url ->
        try {
            handler.openUri(url)
        } catch (_: IllegalArgumentException) {
            showMessage(R.string.external_link_unavailable)
        }
    }
}
