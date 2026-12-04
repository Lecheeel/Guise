package io.github.lecheeel.guise

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.ui.DashboardDestination
import io.github.lecheeel.guise.ui.EnvironmentDestination
import io.github.lecheeel.guise.ui.EnvironmentDetailDestination
import io.github.lecheeel.guise.ui.GuiseApp
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PredictiveNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    @Before
    fun launch() {
        compose.setContent {
            nav = rememberNavController()
            GuiseApp(navController = nav)
        }
        compose.waitForIdle()
    }

    @Test
    fun gesturePreviewsDashboardFromBothEdgesAndOnlyPopsOnCommit() {
        compose.runOnIdle { nav.navigate(EnvironmentDestination) }
        val capture = compose.onNodeWithText(compose.activity.getString(R.string.environment_capture))
        val originalX = capture.fetchSemanticsNode().positionInRoot.x
        val dispatcher = compose.activity.onBackPressedDispatcher

        compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_LEFT, 0f)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_LEFT, 0.28f)) }
        compose.onNodeWithText(compose.activity.getString(R.string.device_profile_title)).assertIsDisplayed()
        assertTrue(capture.fetchSemanticsNode().positionInRoot.x > originalX)
        compose.runOnIdle {
            assertTrue(nav.currentDestination?.hasRoute<EnvironmentDestination>() == true)
            dispatcher.dispatchOnBackCancelled()
        }
        capture.assertIsDisplayed()
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<EnvironmentDestination>() == true) }

        compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_RIGHT, 0f)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_RIGHT, 0.28f)) }
        assertTrue(capture.fetchSemanticsNode().positionInRoot.x < originalX)
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
    }

    @Test
    fun backFromRecordKeepsEnvironmentInTheStack() {
        compose.runOnIdle { nav.navigate(EnvironmentDestination) }
        compose.runOnIdle { nav.navigate(EnvironmentDetailDestination("00000000-0000-0000-0000-000000000000")) }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<EnvironmentDestination>() == true) }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
    }

    private fun backEvent(edge: Int, progress: Float) = BackEventCompat(0f, 0f, progress, edge)
}
