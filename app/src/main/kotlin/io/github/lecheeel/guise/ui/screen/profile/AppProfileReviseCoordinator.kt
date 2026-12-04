package io.github.lecheeel.guise.ui.screen.profile

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.highcapable.betterandroid.system.extension.component.clipboardManager
import com.highcapable.betterandroid.system.extension.component.copy
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseState
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppUtils
import io.github.lecheeel.guise.util.showToast
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

private val clipboardProfileJson = Json { ignoreUnknownKeys = true }

/**
 * Screen's coordinator which is responsible for handling actions from the UI layer
 * and one-shot actions based on the new UI state
 */
class AppProfileReviseCoordinator(
    val reviseState: ProfileReviseState,
    val app: App,
    val context: Context,
) {
    fun onClearAll() {
        reviseState.update(HookProfiles.Empty.copy(packageName = app.packageName))
    }

    fun onRestart() {
        runCatching {
            require(AppUtils.cmdStopApp(app.packageName))
            AppUtils.launchApp(context, app.packageName)
        }.onFailure {
            context.showToast(R.string.required_permissions_root)
        }
    }

    fun onStop() {
        if (AppUtils.cmdStopApp(app.packageName)) {
            context.showToast(R.string.success)
            return
        }
        AppUtils.toDetails(context, app.packageName)
    }

    fun onClearData() {
        val result = AppUtils.cmdClearData(app.packageName)
        val id = if (result) R.string.success else R.string.required_permissions_root
        context.showToast(id)
    }

    fun onCopyToClipboard() {
        val profiles by reviseState.profilesState
        val clipboardManager = context.clipboardManager
        clipboardManager.copy(profiles.toJsonStr())
        context.showToast(R.string.success)
    }

    fun onImportFromClipboard() {
        val text = runCatching {
            context.clipboardManager.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(context)
                ?.toString()
        }.getOrNull()?.takeIf(String::isNotBlank)
        if (text == null) {
            context.showToast(R.string.profile_clipboard_empty)
            return
        }

        val imported = runCatching { clipboardProfileJson.decodeFromString<HookProfiles>(text) }.getOrNull()
        if (imported == null) {
            context.showToast(R.string.profile_clipboard_invalid)
            return
        }

        reviseState.update(imported.copy(packageName = app.packageName))
        context.showToast(R.string.profile_clipboard_imported)
    }
}

@Composable
fun rememberAppProfileReviseCoordinator(
    app: App,
    reviseState: ProfileReviseState,
    context: Context = LocalContext.current,
): AppProfileReviseCoordinator {
    return remember(app, reviseState, context) {
        AppProfileReviseCoordinator(
            reviseState = reviseState,
            app = app,
            context = context,
        )
    }
}
