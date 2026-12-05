package io.github.lecheeel.guise

import android.net.Uri
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.EnvironmentDestination
import io.github.lecheeel.guise.ui.EnvironmentDetailDestination
import io.github.lecheeel.guise.ui.EnvironmentImportDestination
import io.github.lecheeel.guise.ui.GuiseApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.io.File

class EnvironmentImportNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    @Test
    fun previewCanBeCancelledOrConfirmedWithoutStartingReplay() {
        val store = EnvironmentStore(compose.activity.applicationContext)
        val original = runBlocking { store.list() }
        val configuration = GlobalContext.get().get<ModuleStore.Hooker>().configuration
        val savedConfiguration = configuration.value
        val input = File.createTempFile("incoming-capture", ".json", compose.activity.cacheDir)
        try {
            input.writeText(captureDocument())
            openEnvironment(input)
            selectDocument()
            val review = compose.onNodeWithText(label(R.string.environment_import_review)).assertIsDisplayed()
            val battery = compose.activity.getString(R.string.environment_battery_percent, 61)
            waitForText(battery)
            assertEquals(original, runBlocking { store.list() })

            val dispatcher = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.35f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle {
                assertTrue(nav.currentDestination?.hasRoute<EnvironmentImportDestination>() == true)
                dispatcher.dispatchOnBackCancelled()
            }
            review.assertIsDisplayed()
            compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.55f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { dispatcher.onBackPressed() }
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<EnvironmentDestination>() == true) }
            assertEquals(original, runBlocking { store.list() })

            selectDocument()
            waitForText(label(R.string.environment_import_save))
            compose.onNodeWithText(label(R.string.environment_import_save)).performClick()
            waitForText(label(R.string.environment_result))
            waitForText(battery)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                compose.onNodeWithText(label(R.string.environment_replay_start)).assertIsDisplayed()
            }
            compose.runOnIdle {
                assertTrue(nav.currentDestination?.hasRoute<EnvironmentDetailDestination>() == true)
                assertTrue(nav.previousBackStackEntry?.destination?.hasRoute<EnvironmentDestination>() == true)
            }
            val added = runBlocking { (store.list() - original.toSet()).single() }
            assertEquals(61, runBlocking { store.read(added.id).batteryPercent })
            assertEquals(savedConfiguration, configuration.value)
        } finally {
            input.delete()
            runBlocking {
                (store.list() - original.toSet()).filter { it.timestamp == 1700030000001 }.forEach { store.delete(it.id) }
            }
        }
    }

    @Test
    fun rejectedDocumentHasNoSaveAction() {
        val input = File.createTempFile("invalid-capture", ".json", compose.activity.cacheDir)
        try {
            input.writeText("{}")
            openEnvironment(input)
            selectDocument()
            waitForText(label(R.string.environment_import_read_failed))
            compose.onNodeWithText(label(R.string.environment_import_save)).assertDoesNotExist()
        } finally {
            input.delete()
        }
    }

    private fun openEnvironment(input: File) {
        val uri = Uri.fromFile(input)
        val picker = TestFilePicker(uri, uri)
        compose.setContent {
            nav = rememberNavController()
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { GuiseApp(navController = nav) }
        }
        compose.runOnIdle { nav.navigate(EnvironmentDestination) }
    }

    private fun selectDocument() = compose.onNodeWithText(label(R.string.environment_import)).performScrollTo().performClick()

    private fun waitForText(text: String) {
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText(text).assertIsDisplayed() }.isSuccess }
    }

    private fun label(id: Int) = compose.activity.getString(id)
}
