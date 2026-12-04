package io.github.lecheeel.guise

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.update.ReleaseApk
import io.github.lecheeel.guise.update.UpdateCheck
import io.github.lecheeel.guise.update.UpdateChecks
import io.github.lecheeel.guise.update.UpdateOffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class UpdateChecksTest {
    @Test
    fun manualChecksWorkWithAutomaticChecksOffAndIgnoringOnlyAffectsOneVersion() = runBlocking(Dispatchers.Main) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-updates-${UUID.randomUUID()}"
        val storage = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        var now = TimeUnit.DAYS.toMillis(30)
        var offer = sampleUpdate("2.1.0", 500)
        var calls = 0
        fun open(installedCode: Long = 400) = UpdateChecks(storage, installedCode, query = {
            calls++
            UpdateCheck.Available(offer)
        }, clockMillis = { now })

        try {
            val checks = open()
            checks.check(automatic = true)
            assertFalse(checks.state.value.automatic)
            assertEquals(0, calls)
            checks.check()
            assertEquals(UpdateCheck.Available(offer), checks.state.value.result)
            assertNull(checks.state.value.reminder)
            checks.setAutomatic(true)
            assertEquals(offer.version, checks.state.value.reminder?.name)

            checks.setIgnored(offer.versionCode, true)
            val reopened = open()
            assertTrue(reopened.state.value.automatic)
            assertEquals(offer.version, reopened.state.value.latest?.name)
            assertNull(reopened.state.value.reminder)
            assertNull(open(installedCode = offer.versionCode).state.value.latest)
            reopened.check(automatic = true)
            assertEquals(1, calls)

            offer = sampleUpdate("2.2.0", 501)
            now += TimeUnit.DAYS.toMillis(1)
            reopened.check(automatic = true)
            assertEquals(2, calls)
            assertEquals(offer.version, reopened.state.value.reminder?.name)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun cancellationLeavesTheCheckDueAndAConcurrentRequestDoesNotStartAnotherQuery() = runBlocking(Dispatchers.Main) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-updates-${UUID.randomUUID()}"
        val storage = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        var now = TimeUnit.DAYS.toMillis(30)
        val entered = CompletableDeferred<Unit>()
        var calls = 0
        val checks = UpdateChecks(storage, 400, query = {
            when (++calls) {
                1 -> {
                    entered.complete(Unit)
                    awaitCancellation()
                }
                2 -> throw IOException("Test network failure")
                else -> UpdateCheck.Current("2.0.0")
            }
        }, clockMillis = { now })
        try {
            checks.setAutomatic(true)
            val running = launch { checks.check(automatic = true) }
            entered.await()
            checks.check()
            assertEquals(1, calls)
            running.cancelAndJoin()
            assertFalse(checks.state.value.checking)

            checks.check(automatic = true)
            assertEquals(2, calls)
            assertNull(checks.state.value.result)
            checks.check(automatic = true)
            assertEquals(2, calls)
            now += TimeUnit.HOURS.toMillis(1)
            checks.check(automatic = true)
            assertEquals(UpdateCheck.Current("2.0.0"), checks.state.value.result)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}

internal fun sampleUpdate(version: String, code: Long) = UpdateOffer(
    version, code,
    ReleaseApk("arm64-v8a", 1_048_576, "0".repeat(64), BuildConfig.RELEASE_CERTIFICATE_SHA256, "Guise-$version-arm64-v8a.apk"),
)
