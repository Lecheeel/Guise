package io.github.lecheeel.guise

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.client.FrameworkReloadOutcome
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationReport
import io.github.lecheeel.guise.ui.FrameworkDiagnosticsDestination
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.HookInstallationDestination
import io.github.lecheeel.guise.ui.screen.launch.HookInstallationScreen
import io.github.lecheeel.guise.ui.screen.launch.HookInstallationState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HookInstallationScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val process = HookInstallationDestination(1234, 1000, "system")

    @Test
    fun distinguishesTheReloadResultFromTheProcessReport() {
        val state = mutableStateOf<HookInstallationState>(HookInstallationState.Idle)
        compose.setContent {
            MaterialTheme {
                HookInstallationScreen(process, true, state.value, Modifier) {
                    state.value = HookInstallationState.Reloading
                }
            }
        }

        val inspect = compose.onNodeWithText(label(R.string.hook_installation_inspect))
        inspect.performClick().assertIsNotEnabled()
        compose.onNodeWithText(label(R.string.framework_target_reloading)).assertIsDisplayed()
        compose.runOnIdle {
            state.value = HookInstallationState.Result(FrameworkReloadOutcome.SUCCEEDED, HookInstallationReport(8, 2, 1))
        }
        compose.onNodeWithText(label(R.string.framework_reload_succeeded)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.hook_installation_interceptors, 8)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.hook_installation_fields, 2)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.hook_installation_warnings, 1)).assertIsDisplayed()

        compose.runOnIdle { state.value = HookInstallationState.Result(FrameworkReloadOutcome.SUCCEEDED) }
        compose.onNodeWithText(label(R.string.hook_installation_report_unavailable)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.hook_installation_interceptors, 8)).assertDoesNotExist()
        compose.runOnIdle { state.value = HookInstallationState.Result(FrameworkReloadOutcome.PROCESS_DIED) }
        compose.onNodeWithText(label(R.string.framework_reload_process_exited)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.hook_installation_report_unavailable)).assertDoesNotExist()
    }

    @Test
    fun installationRoutePreviewsAndReturnsToFrameworkDiagnostics() {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            GuiseApp(nav)
        }
        compose.runOnIdle { nav.navigate(FrameworkDiagnosticsDestination) }
        val diagnostics = compose.onNodeWithText(label(R.string.framework_diagnostics_title))
        diagnostics.assertIsDisplayed()
        compose.runOnIdle { nav.navigate(process) }
        val title = compose.onNodeWithText(label(R.string.hook_installation_title)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.hook_installation_inspect)).assertIsNotEnabled()

        val restingPosition = title.fetchSemanticsNode().positionInRoot.x
        val back = compose.activity.onBackPressedDispatcher
        compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
        compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.4f, BackEventCompat.EDGE_LEFT)) }
        assertTrue(title.fetchSemanticsNode().positionInRoot.x > restingPosition)
        compose.runOnIdle { back.dispatchOnBackCancelled() }
        title.assertIsDisplayed()

        compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
        compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.4f, BackEventCompat.EDGE_RIGHT)) }
        assertTrue(title.fetchSemanticsNode().positionInRoot.x < restingPosition)
        compose.runOnIdle { back.onBackPressed() }
        diagnostics.assertIsDisplayed()
        title.assertDoesNotExist()
    }

    private fun label(id: Int, vararg values: Any) = compose.activity.getString(id, *values)
}
