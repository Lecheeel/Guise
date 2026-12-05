package io.github.lecheeel.guise

import android.content.Context
import android.net.Uri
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
import io.github.lecheeel.guise.client.FrameworkActivityLog
import io.github.lecheeel.guise.client.FrameworkDiagnosticsReader
import io.github.lecheeel.guise.client.FrameworkReloadDetail
import io.github.lecheeel.guise.client.FrameworkReloadOutcome
import io.github.lecheeel.guise.client.FrameworkWork
import io.github.lecheeel.guise.client.ProfileSyncPhase
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.ui.FrameworkDiagnosticsDestination
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.screen.launch.FrameworkDiagnosticsRoute
import io.github.lecheeel.guise.ui.screen.launch.FrameworkRecoveryAction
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
        val previousReloads = prefs.getStringSet(reloadKey, null)?.toSet()
        val previousScopes = prefs.getStringSet(scopeKey, null)?.toSet()
        val previousSubmissions = prefs.getStringSet(submittedKey, null)?.toSet()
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
                .remove(submittedKey).commit()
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
                .putStringSet(submittedKey, previousSubmissions).apply()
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
        try {
            log.recordReloads(listOf(localTarget, worker), appsAwaitingRetry = 1)
            runBlocking { withTimeout(5_000) { log.events.first { it.isNotEmpty() } } }
            compose.setContent {
                CompositionLocalProvider(
                    LocalNavHostController provides rememberNavController(),
                    LocalShowMessage provides {},
                ) {
                    FrameworkDiagnosticsRoute(reader)
                }
            }
            val summary = compose.onNodeWithText(compose.activity.getString(R.string.framework_event_reload_result, 1, 1))
            compose.waitUntil(5_000) { runCatching { summary.assertIsDisplayed() }.isSuccess }
            summary.performClick()
            compose.onNodeWithText(worker.processName).assertIsDisplayed()
            val search = compose.onNode(hasSetTextAction())
            search.performTextReplacement(localTarget.pid.toString())
            compose.onNodeWithText(localTarget.processName).assertIsDisplayed()
            compose.onNodeWithText(worker.processName).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.framework_diagnostics_problems_only)).performClick()
            compose.onNodeWithText(label(R.string.framework_diagnostics_empty)).assertIsDisplayed()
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

    private fun label(resId: Int) = compose.activity.getString(resId)
}
