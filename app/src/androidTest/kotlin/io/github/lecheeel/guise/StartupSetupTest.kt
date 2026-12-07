package io.github.lecheeel.guise

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import io.github.lecheeel.guise.ui.screen.startup.StartupRoot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StartupSetupTest {
    @get:Rule(order = 0) val startup = StartupAccessRule(completed = false)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityWaitsForTheFrameworkAndVerifiedRootThenEntersAutomatically() {
        startup.access.frameworkActive.value = false
        startup.access.rootResult = StartupRoot.DENIED

        compose.onNodeWithTag("startup-setup").assertIsDisplayed()
        mainSettings().assertDoesNotExist()
        compose.onNodeWithText(label(R.string.startup_begin)).performClick()
        compose.onNodeWithText(label(R.string.startup_framework_help)).assertIsDisplayed()
        assertFalse(startup.access.grantedWithRoot)

        startup.access.frameworkActive.value = true
        compose.onNodeWithText(label(R.string.startup_root_denied)).assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        mainSettings().assertDoesNotExist()

        startup.access.rootResult = StartupRoot.VERIFIED
        compose.onNodeWithText(label(R.string.startup_root_retry)).performClick()
        mainSettings().assertIsDisplayed()
        assertTrue(startup.access.grantedWithRoot)
        assertTrue(startup.access.previouslyCompleted)
    }

    @Test
    fun returningFromSettingsRechecksPermissionsBeforeEntering() {
        val granted = startup.access.permissionResult
        startup.access.permissionResult = granted.copy(canInstallUpdates = false)
        compose.onNodeWithText(label(R.string.startup_begin)).performClick()
        compose.onNodeWithText(label(R.string.startup_updates_help)).assertIsDisplayed()
        mainSettings().assertDoesNotExist()

        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        startup.access.permissionResult = granted.copy(missing = listOf(Manifest.permission.CAMERA))
        scenario.moveToState(Lifecycle.State.RESUMED)
        val permissions = compose.onNodeWithText(label(R.string.startup_permission_help))
        compose.waitUntil(5_000) { permissions.isDisplayed() }
        mainSettings().assertDoesNotExist()

        scenario.moveToState(Lifecycle.State.CREATED)
        startup.access.permissionResult = granted
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) { mainSettings().isDisplayed() }
    }

    @Test
    fun batteryExemptionAloneDoesNotClearTheBackgroundRestriction() {
        val granted = startup.access.permissionResult
        startup.access.permissionResult = granted.copy(batteryExempt = false, backgroundRestricted = true)

        compose.onNodeWithText(label(R.string.startup_begin)).performClick()
        val exemption = compose.onNodeWithText(label(R.string.startup_battery_request))
        compose.waitUntil(5_000) { exemption.isDisplayed() }
        mainSettings().assertDoesNotExist()

        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        startup.access.permissionResult = granted.copy(backgroundRestricted = true)
        scenario.moveToState(Lifecycle.State.RESUMED)
        val restriction = compose.onNodeWithText(label(R.string.startup_background_help))
        compose.waitUntil(5_000) { restriction.isDisplayed() }
        mainSettings().assertDoesNotExist()

        scenario.moveToState(Lifecycle.State.CREATED)
        startup.access.permissionResult = granted
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) { mainSettings().isDisplayed() }
    }

    private fun mainSettings() = compose.onNodeWithContentDescription(label(R.string.app_settings_title))

    private fun label(resource: Int) = compose.activity.getString(resource)
}
