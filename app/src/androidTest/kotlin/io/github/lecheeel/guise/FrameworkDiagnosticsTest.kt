package io.github.lecheeel.guise

import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.ui.FrameworkDiagnosticsDestination
import io.github.lecheeel.guise.ui.GuiseApp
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

    private fun label(resId: Int) = compose.activity.getString(resId)
}
