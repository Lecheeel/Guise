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
        val previousReloads = prefs.getStringSet(reloadKey, null)?.toSet()
        val previousScopes = prefs.getStringSet(scopeKey, null)?.toSet()
        val reloadPackage = "com.example.testreload"
        val scopePackage = "com.example.testscope"
        val expectedScopeCount = (prefs.getStringSet("pending_allowlist_scope", null).orEmpty() + scopePackage).size
        val output = File.createTempFile("guise-diagnostics", ".json", compose.activity.cacheDir)
        val picker = TestFilePicker(Uri.fromFile(output), Uri.fromFile(output))
        try {
            prefs.edit().putStringSet(reloadKey, setOf(reloadPackage)).putStringSet(scopeKey, setOf(scopePackage)).commit()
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
            prefs.edit().putStringSet(reloadKey, previousReloads).putStringSet(scopeKey, previousScopes).apply()
            output.delete()
        }
    }

    private fun label(resId: Int) = compose.activity.getString(resId)
}
