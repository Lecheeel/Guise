package io.github.lecheeel.guise.ui.screen.profile.editor

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.MAX_BUILD_FINGERPRINT_LENGTH
import io.github.lecheeel.guise.data.repository.profile.parseBuildFingerprint
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold

@Composable
internal fun BuildFingerprintImportRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val original = remember(entry) {
        entry.savedStateHandle.get<String>(SYSTEM_PROFILE_DRAFT)?.let(Profiles::fromJsonStr)
    }
    InformationScaffold(stringResource(R.string.build_fingerprint_import)) { modifier ->
        if (original == null) {
            Text(stringResource(R.string.system_profile_draft_unavailable), modifier.padding(16.dp))
            return@InformationScaffold
        }
        BuildFingerprintImport(original, modifier.imePadding()) { selection ->
            if (nav.currentBackStackEntry == entry && nav.popBackStack()) {
                nav.currentBackStackEntry?.savedStateHandle?.set(SYSTEM_PROFILE_SELECTION, selection.toJsonStr())
            }
        }
    }
}

@Composable
private fun BuildFingerprintImport(original: Profiles, modifier: Modifier, onApply: (Profiles) -> Unit) {
    var input by rememberSaveable {
        mutableStateOf(original.properties.fingerprint.orEmpty().take(MAX_BUILD_FINGERPRINT_LENGTH + 1))
    }
    val thisDevice = remember { parseBuildFingerprint(Build.FINGERPRINT)?.fingerprint }
    val focus = LocalFocusManager.current
    val changes = remember(input, original) {
        parseBuildFingerprint(input)?.let { properties ->
            SystemProfileChanges(original, applySystemProfileSelection(original, Profiles(properties = properties)))
        }
    }
    val invalid = input.isNotBlank() && changes == null
    SystemProfileSelection(changes, modifier, { selected -> changes?.let { onApply(it.selection(selected)) } }) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(MAX_BUILD_FINGERPRINT_LENGTH + 1) },
                label = { Text(stringResource(R.string.build_fingerprint_input)) },
                isError = invalid,
                supportingText = {
                    Text(stringResource(if (invalid) R.string.build_fingerprint_invalid else R.string.build_fingerprint_format))
                },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (thisDevice != null) {
                TextButton(onClick = {
                    input = thisDevice
                    focus.clearFocus()
                }) { Text(stringResource(R.string.build_fingerprint_use_device)) }
            }
        }
    }
}
