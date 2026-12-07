package io.github.lecheeel.guise

import android.content.Context
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.update.UpdateCheck
import io.github.lecheeel.guise.update.UpdateChecks
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class UpdateRemindersNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun reminderFollowsThePreferenceAcrossPredictiveBackAndVersionIgnore() {
        val context = compose.activity.applicationContext
        val preferencesName = "test-updates-ui-${UUID.randomUUID()}"
        val offer = sampleUpdate("2.1.0", 500)
        val checks = UpdateChecks(context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE), 400, query = {
            UpdateCheck.Available(offer)
        })
        val koin = GlobalContext.get()
        val original = koin.get<UpdateChecks>()
        koin.declare(checks)
        try {
            compose.setContent { GuiseApp() }
            compose.onNodeWithContentDescription(label(R.string.app_settings_title)).performClick()
            val installed = label(R.string.update_installed_version, BuildConfig.VERSION_NAME)
            val available = label(R.string.update_available, offer.version)
            compose.onNodeWithText(installed).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.updates_title)).performClick()
            val automatic = compose.onNode(hasText(label(R.string.update_automatic)) and isToggleable())
            automatic.assertIsOn().performClick().assertIsOff().performClick().assertIsOn()
            compose.onNodeWithText(label(R.string.update_check)).performClick()
            compose.onNodeWithText(available).performScrollTo().assertIsDisplayed()

            val back = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.28f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { back.dispatchOnBackCancelled() }
            val ignore = compose.onNodeWithText(label(R.string.update_ignore_reminder))
            ignore.performScrollTo().performClick()
            val restore = compose.onNodeWithText(label(R.string.update_restore_reminder))
            restore.assertIsDisplayed()

            compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.28f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.onBackPressed() }
            compose.onNodeWithText(installed).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.updates_title)).performClick()
            restore.performScrollTo().performClick()
            compose.runOnIdle { back.onBackPressed() }
            compose.onNodeWithText(available).assertIsDisplayed()
        } finally {
            koin.declare(original)
            context.deleteSharedPreferences(preferencesName)
        }
    }

    private fun label(id: Int, vararg values: String) = compose.activity.getString(id, *values)
}

class UpdateForegroundCheckTest {
    @get:Rule val startup = StartupAccessRule()

    @Test
    fun defaultAutomaticCheckCancelsWhenTheActivityStops() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferencesName = "test-updates-lifecycle-${UUID.randomUUID()}"
        val started = CountDownLatch(1)
        val canceled = CountDownLatch(1)
        val checks = UpdateChecks(context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE), 400, query = {
            started.countDown()
            try {
                awaitCancellation()
            } finally {
                canceled.countDown()
            }
        })
        val koin = GlobalContext.get()
        val original = koin.get<UpdateChecks>()
        koin.declare(checks)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                assertTrue("No foreground update request", started.await(12, TimeUnit.SECONDS))
                activity.moveToState(Lifecycle.State.CREATED)
                assertTrue("The backgrounded activity kept its request", canceled.await(4, TimeUnit.SECONDS))
                activity.onActivity { it.finish() }
            }
        } finally {
            koin.declare(original)
            context.deleteSharedPreferences(preferencesName)
        }
    }

    @Test
    fun defaultChecksOnEachOpenEvenAfterARecentSuccess() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferencesName = "test-updates-reopen-${UUID.randomUUID()}"
        val calls = AtomicInteger()
        val requested = LinkedBlockingQueue<Int>()
        val checks = UpdateChecks(context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE), 400, query = {
            requested.add(calls.incrementAndGet())
            UpdateCheck.Current("2.2.0")
        })
        val koin = GlobalContext.get()
        val original = koin.get<UpdateChecks>()
        koin.declare(checks)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                assertEquals(1, requested.poll(12, TimeUnit.SECONDS))
                activity.moveToState(Lifecycle.State.STARTED)
                activity.moveToState(Lifecycle.State.RESUMED)
                assertNull("A pause without leaving the foreground triggered another check", requested.poll(500, TimeUnit.MILLISECONDS))
                activity.moveToState(Lifecycle.State.CREATED)
                activity.moveToState(Lifecycle.State.RESUMED)
                assertEquals(2, requested.poll(12, TimeUnit.SECONDS))
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertEquals(3, requested.poll(12, TimeUnit.SECONDS))
            }
        } finally {
            koin.declare(original)
            context.deleteSharedPreferences(preferencesName)
        }
    }
}
