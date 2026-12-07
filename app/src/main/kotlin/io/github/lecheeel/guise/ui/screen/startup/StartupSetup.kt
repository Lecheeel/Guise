package io.github.lecheeel.guise.ui.screen.startup

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.theme.AppTheme
import kotlinx.coroutines.delay

@Composable
internal fun StartupSetup(activity: ComponentActivity, model: StartupSetupModel) {
    val active by model.frameworkActive.collectAsStateWithLifecycle()
    val lifecycleState by activity.lifecycle.currentStateAsState()
    val resumed = lifecycleState == Lifecycle.State.RESUMED
    val step = model.step(active)
    var requested by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var requesting by rememberSaveable { mutableStateOf(false) }
    var recheckAppList by rememberSaveable { mutableStateOf(false) }
    var recheckingFramework by remember { mutableStateOf(false) }
    var settingsFailed by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        requested = (requested + result.keys).distinct()
        requesting = false
        model.refreshPermissions()
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (recheckAppList) model.checkRoot(grantPermissions = false)
        recheckAppList = false
        model.refreshPermissions()
    }

    val packageUri = Uri.fromParts("package", activity.packageName, null)
    val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)

    fun openSettings(vararg intents: Intent) {
        settingsFailed = false
        recheckAppList = step == StartupStep.APP_LIST
        for (intent in intents) {
            try {
                settingsLauncher.launch(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Some vendors omit the standard page or the vendor-specific component.
            } catch (_: SecurityException) {
                // Some versions expose the page only to the vendor's applications.
            }
        }
        recheckAppList = false
        settingsFailed = true
    }

    fun openBackgroundSettings() {
        val xiaomi = listOf(Build.MANUFACTURER, Build.BRAND).any { brand ->
            listOf("xiaomi", "redmi", "poco").any { it.equals(brand, ignoreCase = true) }
        }
        if (xiaomi) {
            val powerKeeper = Intent().setComponent(
                ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
            ).putExtra("package_name", activity.packageName)
                .putExtra("package_label", activity.applicationInfo.loadLabel(activity.packageManager).toString())
            openSettings(powerKeeper, appDetails)
        } else {
            openSettings(appDetails)
        }
    }

    val requestable = model.permissions.missing.filter { permission ->
        permission !in requested || activity.shouldShowRequestPermissionRationale(permission)
    }
    fun requestMissingPermissions(useSettingsIfBlocked: Boolean) {
        if (requestable.isNotEmpty()) {
            // Android requires the pair in one request, including when upgrading from approximate location.
            val batch = if (ACCESS_FINE_LOCATION in requestable) {
                (listOf(ACCESS_COARSE_LOCATION) + requestable).distinct()
            } else requestable
            requesting = true
            permissionLauncher.launch(batch.toTypedArray())
        } else if (useSettingsIfBlocked) {
            openSettings(appDetails)
        }
    }

    LifecycleResumeEffect(model, lifecycleOwner = activity) {
        model.refreshPermissions()
        onPauseOrDispose { }
    }
    LaunchedEffect(resumed, step, model.checkingRoot, model.offerPermissionRequest, requesting) {
        if (!resumed || model.checkingRoot || requesting) return@LaunchedEffect
        when (step) {
            StartupStep.ROOT -> model.checkInitialRoot()
            StartupStep.PERMISSIONS -> if (model.offerPermissionRequest) {
                model.dismissPermissionRequest()
                requestMissingPermissions(useSettingsIfBlocked = false)
            }
            StartupStep.READY -> model.enter()
            else -> Unit
        }
    }
    LaunchedEffect(recheckingFramework) {
        if (recheckingFramework) {
            delay(700)
            recheckingFramework = false
        }
    }

    val action = when (step) {
        StartupStep.WELCOME -> R.string.startup_begin
        StartupStep.FRAMEWORK -> R.string.startup_recheck
        StartupStep.ROOT -> R.string.startup_root_retry
        StartupStep.PERMISSIONS -> if (model.grantAttempted && requestable.isEmpty()) {
            R.string.startup_open_settings
        } else R.string.startup_permission_action
        StartupStep.APP_LIST -> if (model.grantAttempted) R.string.startup_open_settings else R.string.startup_permission_action
        StartupStep.BATTERY_EXEMPTION -> R.string.startup_battery_request
        StartupStep.BACKGROUND_RESTRICTION -> if (model.grantAttempted) R.string.startup_open_settings else R.string.startup_battery_run
        StartupStep.UPDATES -> R.string.startup_open_settings
        StartupStep.READY -> R.string.startup_checking
    }
    AppTheme {
        StartupSetupScreen(
            step = step,
            action = action,
            busy = model.checkingRoot || requesting || recheckingFramework || step == StartupStep.READY ||
                step == StartupStep.ROOT && model.root == StartupRoot.UNCHECKED,
            rootDenied = model.root == StartupRoot.DENIED,
            settingsFailed = settingsFailed,
            onAction = {
                settingsFailed = false
                when (step) {
                    StartupStep.WELCOME -> model.begin()
                    StartupStep.FRAMEWORK -> recheckingFramework = true
                    StartupStep.ROOT -> model.checkRoot(grantPermissions = true)
                    StartupStep.PERMISSIONS -> if (model.grantAttempted) {
                        requestMissingPermissions(useSettingsIfBlocked = true)
                    } else {
                        model.checkRoot(grantPermissions = true)
                    }
                    StartupStep.APP_LIST -> if (model.grantAttempted) {
                        openSettings(appDetails)
                    } else {
                        model.checkRoot(grantPermissions = true)
                    }
                    StartupStep.BATTERY_EXEMPTION -> if (model.grantAttempted) {
                        openSettings(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            appDetails,
                        )
                    } else {
                        model.checkRoot(grantPermissions = true)
                    }
                    StartupStep.BACKGROUND_RESTRICTION -> if (model.grantAttempted) {
                        openBackgroundSettings()
                    } else {
                        model.checkRoot(grantPermissions = true)
                    }
                    StartupStep.UPDATES -> openSettings(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri))
                    StartupStep.READY -> Unit
                }
            },
        )
    }
}
