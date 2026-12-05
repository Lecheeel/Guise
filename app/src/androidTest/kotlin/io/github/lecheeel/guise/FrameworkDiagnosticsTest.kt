package io.github.lecheeel.guise

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationReport
import io.github.lecheeel.guise.client.FrameworkActivityLog
import io.github.lecheeel.guise.client.FrameworkDiagnosticsReader
import io.github.lecheeel.guise.client.FrameworkReloadDetail
import io.github.lecheeel.guise.client.FrameworkReloadOutcome
import io.github.lecheeel.guise.client.FrameworkWork
import io.github.lecheeel.guise.client.ProfileSyncPhase
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.ui.FrameworkDiagnosticsDestination
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.screen.launch.FrameworkDiagnosticsRoute
import io.github.lecheeel.guise.ui.screen.launch.FrameworkRecoveryAction
import io.github.lecheeel.guise.ui.screen.launch.ScopeRecoveryAction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.UUID

class FrameworkDiagnosticsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun offlineDiagnosticsShowPendingWorkAndExportCountsWithoutPackageNames() {
        assumeFalse(ModuleStatus.isModuleActive)
        val prefs = compose.activity.getSharedPreferences(SharedPreferenceModuleStore.FRAMEWORK_STATE, Context.MODE_PRIVATE)
        val reloadKey = "app_reload_packages"
        val scopeKey = "pending_individual_scope"
        val submittedKey = "app_scopes_submitted"
        val unapprovedKey = "scope_requests_unapproved"
        val previousReloads = prefs.getStringSet(reloadKey, null)?.toSet()
        val previousScopes = prefs.getStringSet(scopeKey, null)?.toSet()
        val previousSubmissions = prefs.getStringSet(submittedKey, null)?.toSet()
        val previousUnapproved = prefs.getStringSet(unapprovedKey, null)?.toSet()
        val reloadPackage = "com.example.testreload"
        val scopePackage = "com.android.settings"
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val initial = store.configuration.value
        val testConfiguration = initial.copy(
            scope = AppScope(allowlist = setOf(scopePackage)),
            overrides = initial.overrides + (scopePackage to HookProfiles(versionCode = 2)),
        )
        val expectedScopeCount = 1
        val output = File.createTempFile("guise-diagnostics", ".json", compose.activity.cacheDir)
        val picker = TestFilePicker(Uri.fromFile(output), Uri.fromFile(output))
        try {
            store.updateConfiguration { testConfiguration }
            prefs.edit().putStringSet(reloadKey, setOf(reloadPackage)).putStringSet(scopeKey, setOf(scopePackage))
                .remove(submittedKey).remove(unapprovedKey).commit()
            lateinit var navigate: () -> Unit
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    val controller = rememberNavController()
                    GuiseApp(navController = controller)
                    navigate = { controller.navigate(FrameworkDiagnosticsDestination) }
                }
            }
            compose.runOnIdle { navigate() }
            compose.onNodeWithText(label(R.string.dashboard_framework_disconnected)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.framework_diagnostics_pending)).performClick()
            val reload = compose.onNodeWithText(reloadPackage)
            compose.waitUntil(5_000) { runCatching { reload.assertIsDisplayed() }.isSuccess }
            compose.onNodeWithText(scopePackage).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.framework_scope_queued)).assertIsDisplayed()
            prefs.edit().putStringSet(submittedKey, setOf(scopePackage)).commit()
            val submitted = compose.onNodeWithText(label(R.string.scope_request_sent))
            compose.waitUntil(5_000) { runCatching { submitted.assertIsDisplayed() }.isSuccess }
            prefs.edit().putStringSet(unapprovedKey, setOf(scopePackage)).commit()
            val unapproved = compose.onNodeWithText(label(R.string.framework_scope_unapproved))
            compose.waitUntil(5_000) { runCatching { unapproved.assertIsDisplayed() }.isSuccess }
            submitted.assertDoesNotExist()
            compose.onNodeWithContentDescription(label(R.string.framework_diagnostics_export)).performClick()
            compose.waitUntil(5_000) { output.length() > 0 }
            val text = output.readText()
            val report = Json.parseToJsonElement(text).jsonObject
            assertEquals(1, report.getValue("schemaVersion").jsonPrimitive.int)
            assertEquals("DISCONNECTED", report.getValue("sync").jsonPrimitive.content)
            assertEquals(JsonNull, report.getValue("framework"))
            assertEquals(1, report.getValue("applicationsAwaitingReload").jsonPrimitive.int)
            assertEquals(expectedScopeCount, report.getValue("applicationsAwaitingScope").jsonPrimitive.int)
            assertFalse(text.contains(reloadPackage) || text.contains(scopePackage))
            prefs.edit().remove(reloadKey).commit()
            compose.waitUntil(5_000) { runCatching { reload.assertDoesNotExist() }.isSuccess }
        } finally {
            store.updateConfiguration { initial }
            prefs.edit().putStringSet(reloadKey, previousReloads).putStringSet(scopeKey, previousScopes)
                .putStringSet(submittedKey, previousSubmissions).putStringSet(unapprovedKey, previousUnapproved).apply()
            output.delete()
        }
    }

    @Test
    fun activitySearchFindsReloadsByPidAndShowsOnlyMatchingProblems() {
        assumeFalse(ModuleStatus.isModuleActive)
        val context = compose.activity.applicationContext
        val prefsName = "test.framework.diagnostics.${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val log = FrameworkActivityLog { preferences }
        val services = GlobalContext.get()
        val reader = FrameworkDiagnosticsReader(context, services.get(), services.get(), log)
        val localTarget = FrameworkReloadDetail("com.example.local", 31801, FrameworkReloadOutcome.SUCCEEDED)
        val worker = FrameworkReloadDetail("com.example.remote:worker", 31802, FrameworkReloadOutcome.TIMED_OUT)
        val audited = FrameworkReloadDetail(
            "com.example.inspected", 31803, FrameworkReloadOutcome.SUCCEEDED, HookInstallationReport(8, 2, 1),
        )
        try {
            log.recordReloads(listOf(localTarget, worker, audited), appsAwaitingRetry = 1)
            runBlocking { withTimeout(5_000) { log.events.first { it.isNotEmpty() } } }
            compose.setContent {
                CompositionLocalProvider(
                    LocalNavHostController provides rememberNavController(),
                    LocalShowMessage provides {},
                ) {
                    FrameworkDiagnosticsRoute(reader)
                }
            }
            val summary = compose.onNodeWithText(compose.activity.getString(R.string.framework_event_reload_result, 2, 1))
            compose.waitUntil(5_000) { runCatching { summary.assertIsDisplayed() }.isSuccess }
            summary.performClick()
            compose.onNodeWithText(worker.processName).assertIsDisplayed()
            val search = compose.onNode(hasSetTextAction())
            search.performTextReplacement(localTarget.pid.toString())
            compose.onNodeWithText(localTarget.processName).assertIsDisplayed()
            compose.onNodeWithText(worker.processName).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.framework_diagnostics_problems_only)).performClick()
            compose.onNodeWithText(label(R.string.framework_diagnostics_empty)).assertIsDisplayed()
            search.performTextReplacement(audited.pid.toString())
            compose.onNodeWithText(audited.processName).assertIsDisplayed()
            compose.onNodeWithText(compose.activity.getString(R.string.hook_installation_interceptors, 8)).assertIsDisplayed()
            compose.onNodeWithText(compose.activity.getString(R.string.hook_installation_warnings, 1)).assertIsDisplayed()
            search.performTextReplacement("REMOTE:WORKER")
            compose.onNodeWithText(worker.processName).assertIsDisplayed()
            val detail = compose.activity.getString(R.string.framework_reload_detail, worker.pid, label(R.string.framework_reload_timed_out))
            compose.onNodeWithText(detail).assertIsDisplayed()
            compose.onNodeWithText(localTarget.processName).assertDoesNotExist()
        } finally {
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun recoveryActionTracksSyncAndQueuedHotReloads() {
        val work = mutableStateOf(FrameworkWork())
        val running = mutableStateOf(false)
        var requested = 0
        compose.setContent { FrameworkRecoveryAction(work.value, running.value) { requested++ } }
        val retrySync = compose.onNodeWithText(label(R.string.framework_diagnostics_retry_sync))
        val retryReloads = compose.onNodeWithText(label(R.string.framework_diagnostics_retry_reloads))
        retrySync.assertDoesNotExist()
        retryReloads.assertDoesNotExist()

        compose.runOnIdle { work.value = FrameworkWork(sync = ProfileSyncPhase.FAILED) }
        retrySync.assertIsDisplayed().performClick()
        compose.runOnIdle { running.value = true }
        retrySync.assertDoesNotExist()
        compose.onNodeWithText(label(R.string.framework_diagnostics_retrying)).assertIsDisplayed()

        compose.runOnIdle {
            assertEquals(1, requested)
            running.value = false
            work.value = FrameworkWork(sync = ProfileSyncPhase.READY, reloadPackages = listOf("com.example.pending"))
        }
        retryReloads.assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(2, requested)
            work.value = FrameworkWork(sync = ProfileSyncPhase.READY)
        }
        retryReloads.assertDoesNotExist()
    }

    @Test
    fun scopeRecoveryIsAvailableOnlyForReadyWorkThatCanBeSent() {
        val packageName = "com.android.phone"
        val deferred = "com.example.fused"
        val pending = FrameworkWork(sync = ProfileSyncPhase.READY,
            deviceScopePackages = listOf(packageName), deferredDeviceScopePackages = listOf(deferred))
        val work = mutableStateOf(pending.copy(scopeRequestsInFlight = listOf(packageName)))
        val busy = mutableStateOf(false)
        var requests = 0
        compose.setContent { ScopeRecoveryAction(work.value, busy.value) { requests++ } }
        val action = compose.onNodeWithText(label(R.string.framework_scope_retry))
        action.assertDoesNotExist()
        compose.runOnIdle { work.value = pending }
        action.assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, requests)
            busy.value = true
        }
        action.assertDoesNotExist()
        compose.onNodeWithText(label(R.string.framework_scope_retrying)).assertIsDisplayed()
        compose.runOnIdle {
            busy.value = false
            work.value = pending.copy(sync = ProfileSyncPhase.SYNCING)
        }
        action.assertDoesNotExist()
    }

    @Test
    fun pendingDiagnosticsShowSearchableDeviceScopesAndDeferredServices() {
        assumeFalse(ModuleStatus.isModuleActive)
        assumeTrue(Build.VERSION.SDK_INT >= 31 && compose.activity.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY))
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val profile = HookProfiles(batteryLevel = 61)
        try {
            store.updateConfiguration {
                it.copy(
                    device = DeviceProfile(true, HookProfiles(mobileNetType = 13)),
                    environmentReplay = EnvironmentReplay("scope-diagnostics-test", 1, profile),
                )
            }
            lateinit var navigate: () -> Unit
            compose.setContent {
                val controller = rememberNavController()
                GuiseApp(navController = controller)
                navigate = { controller.navigate(FrameworkDiagnosticsDestination) }
            }
            compose.runOnIdle { navigate() }
            compose.onNodeWithText(label(R.string.framework_diagnostics_pending)).performClick()
            val system = compose.onNodeWithText(DeviceServiceScope.SYSTEM)
            val phone = compose.onNodeWithText(DeviceServiceScope.PHONE)
            compose.waitUntil(5_000) { runCatching { phone.assertIsDisplayed() }.isSuccess }
            system.assertIsDisplayed()
            compose.onNodeWithText(label(R.string.framework_scope_deferred)).assertIsDisplayed()
            compose.onNode(hasSetTextAction()).performTextReplacement("PHONE")
            system.assertDoesNotExist()
            phone.assertIsDisplayed()
        } finally {
            store.updateConfiguration { original }
        }
    }

    private fun label(resId: Int) = compose.activity.getString(resId)
}
