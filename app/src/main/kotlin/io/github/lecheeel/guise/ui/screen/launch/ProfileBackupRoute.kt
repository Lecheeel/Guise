package io.github.lecheeel.guise.ui.screen.launch

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.data.repository.profile.BackupSection
import io.github.lecheeel.guise.data.repository.profile.ProfileBackup
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileBackupRoute() {
    val store = koinInject<ModuleStore.Hooker>()
    val pendingScope = koinInject<PendingScopeRequests>()
    val current by store.configuration.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var importRequest by rememberSaveable { mutableIntStateOf(0) }
    var checked by rememberSaveable { mutableStateOf(ArrayList(BackupSection.entries)) }
    var replaceOverrides by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ModuleConfiguration?>(null) }
    var writing by remember { mutableStateOf(false) }

    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { document ->
        if (document != null) {
            checked = ArrayList(BackupSection.entries)
            replaceOverrides = false
            pending = null
            uri = document
            importRequest++
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { document ->
        if (document != null) scope.launch {
            writing = true
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(document, "wt")).use {
                        ProfileBackup.write(it, store.configuration.value)
                    }
                }
                showMessage(R.string.backup_exported)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.backup_export_error)
            } finally {
                writing = false
            }
        }
    }

    LaunchedEffect(uri, importRequest) {
        pending = null
        val document = uri ?: return@LaunchedEffect
        try {
            pending = withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openInputStream(document)).use(ProfileBackup::read)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            uri = null
            showMessage(R.string.backup_import_error)
        }
    }

    fun applyBackup(imported: ModuleConfiguration) {
        if (writing) return
        writing = true
        val sections = checked.filterNot { current.environmentReplay != null && it.isApplicationProfile }.toSet()
        val replace = replaceOverrides
        scope.launch {
            try {
                val status = withContext(Dispatchers.IO) {
                    var deviceWasEnabled = false
                    val pm = context.packageManager
                    val result = FrameworkClient.saveAppSettings(store, pm) {
                        store.updateConfiguration { before ->
                            deviceWasEnabled = before.device.enabled
                            ProfileBackup.restore(before, imported, sections, replace)
                        }
                    }
                    if (BackupSection.DEVICE in sections) pendingScope.onDeviceProfileSaved(deviceWasEnabled)
                    result
                }
                uri = null
                pending = null
                showMessage(status.message)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.profile_save_failed)
            } finally {
                writing = false
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.backup_title)) },
            navigationIcon = { ArrowBackButton() },
        )
    }) { padding ->
        val imported = pending
        val loading = uri != null && imported == null
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.backup_summary), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(
                    onClick = { export.launch("guise-profile-backup.json") },
                    enabled = !writing && !loading,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.backup_export)) }
                OutlinedButton(
                    onClick = { openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    enabled = !writing && !loading,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.backup_open)) }
                if (writing || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (imported != null) {
                    Text(stringResource(R.string.backup_preview), style = MaterialTheme.typography.titleLarge)
                    val replaying = current.environmentReplay != null
                    val selected = checked.filterNot { replaying && it.isApplicationProfile }.toSet()
                    if (replaying) Text(stringResource(R.string.environment_replay_locked))
                    BackupSection.entries.forEach { section ->
                        BackupSectionRow(section, imported, current, section in selected, !writing && (!replaying || !section.isApplicationProfile)) { check ->
                            checked = ArrayList(if (check) checked + section else checked - section)
                        }
                    }
                    if (BackupSection.OVERRIDES in selected) {
                        ListItem(
                            content = { Text(stringResource(R.string.backup_replace_overrides)) },
                            supportingContent = { Text(stringResource(R.string.backup_replace_overrides_detail)) },
                            trailingContent = { Checkbox(replaceOverrides, onCheckedChange = null, enabled = !writing) },
                            modifier = Modifier.toggleable(replaceOverrides, !writing, Role.Checkbox) { replaceOverrides = it },
                        )
                    }
                    val restored = remember(current, imported, selected, replaceOverrides) {
                        ProfileBackup.restore(current, imported, selected, replaceOverrides)
                    }
                    Button(
                        onClick = { applyBackup(imported) },
                        enabled = restored != current && !writing,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.backup_apply)) }
                }
            }
        }
    }
}

private val BackupSection.isApplicationProfile: Boolean
    get() = this == BackupSection.PROFILE || this == BackupSection.OVERRIDES

@Composable
private fun BackupSectionRow(
    section: BackupSection,
    imported: ModuleConfiguration,
    current: ModuleConfiguration,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val (title, detail) = when (section) {
        BackupSection.PROFILE -> R.string.dashboard_shared_profile to stringResource(
            if (imported.profile.isAvailable) R.string.settings_profile_configured else R.string.dashboard_system_values,
        )
        BackupSection.OVERRIDES -> R.string.settings_overrides to stringResource(
            R.string.backup_override_summary, imported.overrides.size,
            imported.overrides.count { (name, profile) -> current.overrides[name]?.let { it != profile } == true },
        )
        BackupSection.SCOPE -> R.string.settings_scope to if (imported.scope.mode == ScopeMode.ALLOWLIST) {
            stringResource(R.string.scope_allow_summary, imported.allowedPackages.size)
        } else stringResource(R.string.scope_block_summary, imported.scope.blocklist.size)
        BackupSection.DEVICE -> R.string.device_profile_title to stringResource(
            if (imported.device.enabled) R.string.dashboard_device_enabled else R.string.dashboard_device_disabled,
        )
    }
    ListItem(
        content = { Text(stringResource(title)) },
        supportingContent = { Text(detail) },
        trailingContent = { Checkbox(checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier.toggleable(checked, enabled, Role.Checkbox, onValueChange = onCheckedChange),
    )
}
