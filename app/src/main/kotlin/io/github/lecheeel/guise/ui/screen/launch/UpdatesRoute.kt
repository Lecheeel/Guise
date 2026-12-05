package io.github.lecheeel.guise.ui.screen.launch

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.update.DownloadState
import io.github.lecheeel.guise.update.RELEASES_URL
import io.github.lecheeel.guise.update.UpdateCheck
import io.github.lecheeel.guise.update.UpdateChecks
import io.github.lecheeel.guise.update.UpdateDownload
import io.github.lecheeel.guise.update.UpdateDownloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdatesRoute() {
    val checks = koinInject<UpdateChecks>()
    val status by checks.state.collectAsStateWithLifecycle()
    val downloads = koinInject<UpdateDownloads>()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val showMessage = LocalShowMessage.current
    var progress by remember { mutableStateOf<UpdateDownload?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progressLoaded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }

    fun runAction(errorMessage: Int, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(errorMessage)
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(downloads, lifecycle, refresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                do {
                    val latest = downloads.state()
                    progress = latest
                    progressLoaded = true
                    if (latest?.state !is DownloadState.InProgress) break
                    delay(900)
                } while (true)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.update_download_failed)
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.updates_title)) }, navigationIcon = { ArrowBackButton() })
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.update_installed_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleMedium)
                SettingGroup {
                    ListItem(
                        content = { Text(stringResource(R.string.update_automatic)) },
                        supportingContent = { Text(stringResource(R.string.update_automatic_detail)) },
                        trailingContent = { Switch(status.automatic, onCheckedChange = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.toggleable(status.automatic, role = Role.Switch, onValueChange = checks::setAutomatic),
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy && !status.checking, onClick = {
                        runAction(R.string.update_check_failed) {
                            checks.check()
                            refresh++
                        }
                    }) { Text(stringResource(R.string.update_check)) }
                    TextButton(onClick = {
                        runAction(R.string.update_open_failed) { context.startActivity(Intent(Intent.ACTION_VIEW, RELEASES_URL.toUri())) }
                    }) { Text(stringResource(R.string.update_open_releases)) }
                }
                if (busy || status.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                when (val check = status.result) {
                    null -> status.latest?.let { Text(stringResource(R.string.update_available, it.name)) }
                    UpdateCheck.NoPublishedRelease -> Text(stringResource(R.string.update_no_release))
                    is UpdateCheck.Current -> Text(stringResource(R.string.update_current, check.version))
                    is UpdateCheck.ManualRelease -> Text(stringResource(R.string.update_manual_release, check.version))
                    is UpdateCheck.UnsupportedDevice -> Text(stringResource(R.string.update_unsupported, check.version))
                    is UpdateCheck.Available -> {
                        val offer = check.offer
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.update_available, offer.version), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.update_apk_detail, offer.apk.abi, offer.apk.bytes / (1024.0 * 1024.0)))
                                if (BuildConfig.DEBUG) Text(stringResource(R.string.update_debug_only))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!BuildConfig.DEBUG && progressLoaded && progress == null) {
                                        Button(enabled = !busy, onClick = {
                                            runAction(R.string.update_download_failed) {
                                                downloads.start(offer)
                                                refresh++
                                            }
                                        }) { Text(stringResource(R.string.update_download)) }
                                    }
                                    TextButton(onClick = {
                                        runAction(R.string.update_open_failed) {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, offer.releaseUrl.toUri()))
                                        }
                                    }) { Text(stringResource(R.string.update_release_notes)) }
                                }
                            }
                        }
                    }
                }
                val latest = status.latest
                if (status.automatic && latest != null) {
                    val ignored = status.ignoredVersion == latest.code
                    TextButton(onClick = { checks.setIgnored(latest.code, !ignored) }) {
                        Text(stringResource(if (ignored) R.string.update_restore_reminder else R.string.update_ignore_reminder))
                    }
                }
                progress?.let { pending ->
                    UpdateDownloadCard(
                        pending = pending,
                        busy = busy,
                        onRetry = {
                            runAction(R.string.update_download_failed) {
                                downloads.retry()
                                refresh++
                            }
                        },
                        onInstall = {
                            runAction(R.string.update_install_failed) {
                                try {
                                    val intent = if (context.packageManager.canRequestPackageInstalls()) {
                                        downloads.installer()
                                    } else {
                                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null))
                                    }
                                    context.startActivity(intent)
                                } finally {
                                    refresh++
                                }
                            }
                        },
                        onCancel = {
                            runAction(R.string.update_download_failed) {
                                downloads.cancel()
                                refresh++
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateDownloadCard(pending: UpdateDownload, busy: Boolean, onRetry: () -> Unit, onInstall: () -> Unit, onCancel: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(pending.offer.apk.file, style = MaterialTheme.typography.titleSmall)
            when (val state = pending.state) {
                is DownloadState.InProgress -> {
                    val fraction = (state.bytes.toDouble() / pending.offer.apk.bytes).coerceIn(0.0, 1.0)
                    Text(stringResource(if (state.paused) R.string.update_download_paused else R.string.update_downloading))
                    if (pending.sourceNumber > 1) {
                        Text(stringResource(R.string.update_download_source, pending.sourceNumber, pending.offer.sources.size))
                    }
                    LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
                }
                DownloadState.Ready -> Text(stringResource(R.string.update_download_ready))
                DownloadState.Failed -> Text(stringResource(R.string.update_download_failed))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pending.state == DownloadState.Ready) {
                    Button(enabled = !busy, onClick = onInstall) { Text(stringResource(R.string.update_install)) }
                }
                if (pending.state == DownloadState.Failed) {
                    Button(enabled = !busy, onClick = onRetry) { Text(stringResource(R.string.update_download_retry)) }
                }
                TextButton(enabled = !busy, onClick = onCancel) {
                    Text(stringResource(if (pending.state is DownloadState.InProgress) R.string.update_cancel else R.string.update_remove))
                }
            }
        }
    }
}
