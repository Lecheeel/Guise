package io.github.lecheeel.guise

import android.os.Build
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.data.environment.EnvironmentReading
import io.github.lecheeel.guise.data.environment.EnvironmentSnapshot
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import io.github.lecheeel.guise.data.environment.ReadingStatus
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.DashboardDestination
import io.github.lecheeel.guise.ui.DeviceProfileDestination
import io.github.lecheeel.guise.ui.EnvironmentDestination
import io.github.lecheeel.guise.ui.EnvironmentDetailDestination
import io.github.lecheeel.guise.ui.FrameworkDiagnosticsDestination
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.SettingsDestination
import io.github.lecheeel.guise.ui.UpdatesDestination
import io.github.lecheeel.guise.ui.VirtualCameraDestination
import io.github.lecheeel.guise.ui.screen.environment.observationDate
import io.github.lecheeel.guise.ui.theme.AppearancePreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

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
    fun reducedMotionPreviewsFromBothEdgesWithoutMovingThePage() {
        val preferences = GlobalContext.get().get<AppearancePreferences>()
        val original = preferences.appearance.value.reduceNavigationMotion
        try {
            compose.runOnIdle {
                preferences.setReduceNavigationMotion(true)
                nav.navigate(EnvironmentDestination)
            }
            val capture = compose.onNodeWithText(label(R.string.environment_capture))
            val originalPosition = capture.fetchSemanticsNode().positionInRoot
            val dispatcher = compose.activity.onBackPressedDispatcher
            for (edge in listOf(BackEventCompat.EDGE_LEFT, BackEventCompat.EDGE_RIGHT)) {
                compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(edge, 0f)) }
                compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(edge, 0.42f)) }
                assertEquals(originalPosition, capture.fetchSemanticsNode().positionInRoot)
                compose.onNodeWithText(label(R.string.device_profile_title)).assertIsDisplayed()
                compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<EnvironmentDestination>() == true) }
                if (edge == BackEventCompat.EDGE_LEFT) {
                    compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
                    capture.assertIsDisplayed()
                } else {
                    compose.runOnIdle { dispatcher.onBackPressed() }
                    compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
                }
            }
        } finally {
            compose.runOnIdle { preferences.setReduceNavigationMotion(original) }
        }
    }

    @Test
    fun reducedMotionKeepsTheDraftStillAndConfirmsOnlyOnCommit() {
        val preferences = GlobalContext.get().get<AppearancePreferences>()
        val original = preferences.appearance.value.reduceNavigationMotion
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val originalProfile = store.configuration.value.device
        try {
            compose.runOnIdle {
                preferences.setReduceNavigationMotion(true)
                nav.navigate(DeviceProfileDestination)
            }
            compose.onNode(isToggleable()).performClick()
            val title = compose.onNodeWithText(label(R.string.device_profile_title))
            val dialog = compose.onNodeWithText(label(R.string.draft_unsaved_title))
            val position = title.fetchSemanticsNode().positionInRoot
            val dispatcher = compose.activity.onBackPressedDispatcher

            compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_RIGHT, 0f)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_RIGHT, 0.55f)) }
            assertEquals(position, title.fetchSemanticsNode().positionInRoot)
            dialog.assertDoesNotExist()
            compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
            dialog.assertDoesNotExist()

            compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_LEFT, 0f)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_LEFT, 0.6f)) }
            assertEquals(position, title.fetchSemanticsNode().positionInRoot)
            compose.runOnIdle { dispatcher.onBackPressed() }
            dialog.assertIsDisplayed()
            compose.onNodeWithText(label(R.string.draft_discard)).performClick()
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
            assertEquals(originalProfile, store.configuration.value.device)
        } finally {
            compose.runOnIdle { preferences.setReduceNavigationMotion(original) }
        }
    }

    @Test
    fun predictiveBackFromSavedCaptureReturnsToTheSelectedTab() {
        val store = EnvironmentStore(compose.activity.applicationContext)
        val timestamp = System.currentTimeMillis()
        val record = runBlocking {
            store.save(EnvironmentSnapshot(
                startedAtMillis = timestamp,
                finishedAtMillis = timestamp + 1,
                wifi = EnvironmentReading(ReadingStatus.UNAVAILABLE),
                gps = EnvironmentReading(ReadingStatus.UNAVAILABLE),
                satellites = EnvironmentReading(ReadingStatus.UNAVAILABLE),
                gnssMeasurements = EnvironmentReading(ReadingStatus.UNAVAILABLE),
                bluetooth = EnvironmentReading(ReadingStatus.UNAVAILABLE),
                cells = EnvironmentReading(ReadingStatus.UNAVAILABLE),
                carriers = EnvironmentReading(ReadingStatus.UNAVAILABLE),
                battery = EnvironmentReading(ReadingStatus.CAPTURED, 37),
            ))
        }
        try {
            val profileTab = compose.onNode(hasText(label(R.string.settings_tab)) and hasClickAction())
            val environmentTab = compose.onNode(hasText(label(R.string.environment_title)) and hasClickAction())
            profileTab.assertIsSelected()
            environmentTab.performClick().assertIsSelected()

            val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
            val capture = compose.onNode(hasText(label(R.string.environment_capture)) and heading).assertIsDisplayed()
            val history = compose.onNode(hasText(label(R.string.environment_records)) and heading).assertIsDisplayed()
            val capturePosition = capture.fetchSemanticsNode().positionInRoot
            val historyPosition = history.fetchSemanticsNode().positionInRoot
            if (compose.activity.resources.configuration.screenWidthDp >= 840) {
                val rtl = compose.activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
                assertTrue((environmentTab.fetchSemanticsNode().positionInRoot.x > capturePosition.x) == rtl)
                assertTrue((capturePosition.x > historyPosition.x) == rtl)
            } else {
                assertTrue(environmentTab.fetchSemanticsNode().positionInRoot.y > capturePosition.y)
                assertTrue(historyPosition.y > capturePosition.y)
            }

            val row = compose.onNode(hasText(observationDate(record.timestamp)) and hasClickAction())
            compose.waitUntil(5_000) { runCatching { row.assertIsDisplayed() }.isSuccess }
            row.performClick()
            val result = compose.onNodeWithText(label(R.string.environment_result)).assertIsDisplayed()
            val battery = label(R.string.environment_battery)
            val percentage = compose.activity.getString(R.string.environment_battery_percent, 37)
            val level = compose.onNodeWithText(percentage)
            compose.waitUntil(5_000) { runCatching { level.assertIsDisplayed() }.isSuccess }
            compose.onNodeWithText(battery).assertIsDisplayed()
            if (Build.VERSION.SDK_INT >= 31) {
                compose.onNodeWithText(compose.activity.getString(R.string.environment_replay_coverage, battery)).assertIsDisplayed()
            }
            val resultX = result.fetchSemanticsNode().positionInRoot.x
            val dispatcher = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_RIGHT, 0f)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_RIGHT, 0.35f)) }
            assertTrue(result.fetchSemanticsNode().positionInRoot.x < resultX)
            history.assertIsDisplayed()
            compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<EnvironmentDetailDestination>() == true) }

            compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_LEFT, 0f)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_LEFT, 0.65f)) }
            assertTrue(result.fetchSemanticsNode().positionInRoot.x > resultX)
            compose.runOnIdle { dispatcher.onBackPressed() }
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<EnvironmentDestination>() == true) }
            row.assertIsDisplayed()
            environmentTab.assertIsSelected()
            profileTab.performClick().assertIsSelected()
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
        } finally {
            runBlocking { store.delete(record.id) }
        }
    }

    @Test
    fun cancelledDirtyGestureKeepsDraftAndToolbarUsesTheSameConfirmation() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value.device
        compose.runOnIdle { nav.navigate(DeviceProfileDestination) }
        compose.onNodeWithText(label(R.string.settings_save)).assertIsNotEnabled()
        compose.onNode(isToggleable()).performClick()
        val dialog = compose.onNodeWithText(label(R.string.draft_unsaved_title))
        val title = compose.onNodeWithText(label(R.string.device_profile_title))
        val originalX = title.fetchSemanticsNode().positionInRoot.x
        val dispatcher = compose.activity.onBackPressedDispatcher

        compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_RIGHT, 0f)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_RIGHT, 0.42f)) }
        assertTrue(title.fetchSemanticsNode().positionInRoot.x < originalX)
        dialog.assertDoesNotExist()
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        dialog.assertDoesNotExist()
        assertEquals(originalX, title.fetchSemanticsNode().positionInRoot.x, 0.5f)
        assertEquals(original, store.configuration.value.device)

        compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_LEFT, 0f)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_LEFT, 0.75f)) }
        assertTrue(title.fetchSemanticsNode().positionInRoot.x > originalX)
        compose.runOnIdle { dispatcher.onBackPressed() }
        dialog.assertIsDisplayed()
        compose.onNodeWithText(label(R.string.draft_keep_editing)).performClick()
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DeviceProfileDestination>() == true) }

        compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()
        dialog.assertIsDisplayed()
        compose.onNodeWithText(label(R.string.draft_discard)).performClick()
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
        assertEquals(original, store.configuration.value.device)
    }

    @Test
    fun saveAndLeaveWritesDraftBeforePopping() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value.device
        try {
            compose.runOnIdle { nav.navigate(DeviceProfileDestination) }
            compose.onNode(isToggleable()).performClick()
            compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()
            compose.onNodeWithText(label(R.string.draft_unsaved_title)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.draft_save_and_leave)).performClick()
            compose.waitUntil(5_000) { store.configuration.value.device.enabled != original.enabled }
            compose.waitForIdle()
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
        } finally {
            store.setDeviceProfile(original)
        }
    }

    @Test
    fun carrierSearchFindsAnOfflineOperatorOutsideTheCuratedPresets() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value.device
        try {
            store.setDeviceProfile(original.copy(profile = original.profile.copy(simOperator = null, networkOperator = null)))
            compose.runOnIdle { nav.navigate(DeviceProfileDestination) }
            compose.onNodeWithText(label(R.string.profile_carrier_preset)).performScrollTo().performClick()
            compose.onNodeWithText(label(R.string.profile_carrier_search)).performTextInput("274/01")
            compose.onNodeWithText("Síminn (27401)", substring = true).performClick()
            compose.onNodeWithText(label(R.string.settings_save)).performClick()
            compose.waitUntil(5_000) {
                val profile = store.configuration.value.device.profile
                profile.simOperator == "27401" && profile.networkOperator == "27401"
            }
        } finally {
            store.setDeviceProfile(original)
        }
    }

    @Test
    fun frameworkDiagnosticsOpensFromDashboardWithoutAFramework() {
        compose.onNodeWithText(label(R.string.framework_diagnostics_title)).performScrollTo().performClick()
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<FrameworkDiagnosticsDestination>() == true) }
        compose.onNodeWithText(label(R.string.dashboard_framework_disconnected)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.framework_diagnostics_refresh)).assertIsNotEnabled()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
    }

    @Test
    fun appUpdatesReturnsToSettingsWithPredictiveBack() {
        compose.onNodeWithContentDescription(label(R.string.app_settings_title)).performClick()
        compose.onNodeWithText(label(R.string.updates_title)).performClick()
        val check = compose.onNodeWithText(label(R.string.update_check))
        check.assertIsDisplayed()
        val originalX = check.fetchSemanticsNode().positionInRoot.x
        val dispatcher = compose.activity.onBackPressedDispatcher
        compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_LEFT, 0f)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_LEFT, 0.45f)) }
        assertTrue(check.fetchSemanticsNode().positionInRoot.x > originalX)
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<UpdatesDestination>() == true) }
        check.assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<SettingsDestination>() == true) }
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
    }

    @Test
    fun virtualCameraStatusIsAnnouncedAndItsRouteSupportsPredictiveBack() {
        compose.runOnIdle { nav.navigate(VirtualCameraDestination) }
        val status = compose.onNode(
            hasText(label(R.string.virtual_camera_stopped)) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion),
        ).assertIsDisplayed()
        val semantics = status.fetchSemanticsNode().config
        assertTrue(SemanticsProperties.Heading in semantics)
        assertEquals(LiveRegionMode.Polite, semantics[SemanticsProperties.LiveRegion])

        val originalX = status.fetchSemanticsNode().positionInRoot.x
        val dispatcher = compose.activity.onBackPressedDispatcher
        compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_LEFT, 0f)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_LEFT, 0.38f)) }
        assertTrue(status.fetchSemanticsNode().positionInRoot.x > originalX)
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        status.assertIsDisplayed()
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<VirtualCameraDestination>() == true) }

        compose.runOnIdle { dispatcher.dispatchOnBackStarted(backEvent(BackEventCompat.EDGE_RIGHT, 0f)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(backEvent(BackEventCompat.EDGE_RIGHT, 0.62f)) }
        assertTrue(status.fetchSemanticsNode().positionInRoot.x < originalX)
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
    }

    private fun label(resId: Int) = compose.activity.getString(resId)

    private fun backEvent(edge: Int, progress: Float) = BackEventCompat(0f, 0f, progress, edge)
}
