package io.github.lecheeel.guise.hook.profile

import io.github.lecheeel.guise.hook.hooker.device.BluetoothAdvertisementTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class BluetoothAdvertisementTrackerTest {
    private val key = BluetoothAdvertisementTracker.Key(scannerId = 3, address = "CE:80:71:52:47:01")

    @Test
    fun firstMatchWaitsForConfiguredSightingsAndIsReportedOnlyOnce() {
        val tracker = BluetoothAdvertisementTracker<String>()

        assertFalse(tracker.observe(key, "beacon", firstMatch = true, matchLost = true, requiredSightings = 4, nowMillis = 0))
        assertFalse(tracker.observe(key, "beacon", firstMatch = true, matchLost = true, requiredSightings = 4, nowMillis = 1_000))
        assertFalse(tracker.observe(key, "beacon", firstMatch = true, matchLost = true, requiredSightings = 4, nowMillis = 2_000))
        assertTrue(tracker.observe(key, "beacon", firstMatch = true, matchLost = true, requiredSightings = 4, nowMillis = 3_000))
        assertFalse(tracker.observe(key, "beacon", firstMatch = true, matchLost = true, requiredSightings = 4, nowMillis = 4_000))
    }

    @Test
    fun aContinuedAdvertisementRefreshesItsMatchLostDeadline() {
        val tracker = BluetoothAdvertisementTracker<String>()

        tracker.observe(key, "beacon", firstMatch = false, matchLost = true, requiredSightings = 1, nowMillis = 0)
        assertTrue(tracker.expire(nowMillis = 9_999, timeoutMillis = 10_000).isEmpty())
        tracker.observe(key, "updated", firstMatch = false, matchLost = true, requiredSightings = 1, nowMillis = 9_000)

        assertTrue(tracker.expire(nowMillis = 18_999, timeoutMillis = 10_000).isEmpty())
        assertEquals(listOf(BluetoothAdvertisementTracker.Lost(key, "updated")),
            tracker.expire(nowMillis = 19_000, timeoutMillis = 10_000))
        assertTrue(tracker.isEmpty)
    }

    @Test
    fun firstMatchOnlyEntriesExpireWithoutSendingMatchLost() {
        val tracker = BluetoothAdvertisementTracker<String>()
        tracker.observe(key, "beacon", firstMatch = true, matchLost = false, requiredSightings = 1, nowMillis = 0)

        assertTrue(tracker.expire(nowMillis = 10_000, timeoutMillis = 10_000).isEmpty())
        assertTrue(tracker.isEmpty)
    }

    @Test
    fun stoppingAScanClientDiscardsOnlyItsTrackedAdvertisements() {
        val tracker = BluetoothAdvertisementTracker<String>()
        tracker.observe(key, "beacon", firstMatch = true, matchLost = true, requiredSightings = 1, nowMillis = 0)
        val otherClient = key.copy(scannerId = 4)
        tracker.observe(otherClient, "other", firstMatch = true, matchLost = true, requiredSightings = 1, nowMillis = 0)

        tracker.removeInactiveScanners(setOf(otherClient.scannerId))

        assertEquals(listOf(BluetoothAdvertisementTracker.Lost(otherClient, "other")),
            tracker.expire(nowMillis = 10_000, timeoutMillis = 10_000))
        assertTrue(tracker.isEmpty)
    }

    @Test
    fun hotReloadSnapshotPreservesFirstMatchAndMatchLostState() {
        val original = BluetoothAdvertisementTracker<String>()
        original.observe(key, "beacon", firstMatch = true, matchLost = true, requiredSightings = 1, nowMillis = 100)

        val restored = BluetoothAdvertisementTracker<String>()
        restored.restore(original.snapshot())

        assertFalse(restored.observe(key, "beacon", firstMatch = true, matchLost = true, requiredSightings = 1, nowMillis = 500))
        assertTrue(restored.expire(nowMillis = 10_499, timeoutMillis = 10_000).isEmpty())
        assertEquals(listOf(BluetoothAdvertisementTracker.Lost(key, "beacon")),
            restored.expire(nowMillis = 10_500, timeoutMillis = 10_000))
    }

    @Test
    fun replayUpdatesCanRunAlongsideHotReloadSnapshots() {
        val tracker = BluetoothAdvertisementTracker<String>()
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val replay = executor.submit {
                start.await()
                repeat(2_000) { scannerId ->
                    tracker.observe(
                        key = key.copy(scannerId = scannerId % 32),
                        advertisement = "beacon-$scannerId",
                        firstMatch = true,
                        matchLost = true,
                        requiredSightings = 1,
                        nowMillis = scannerId.toLong(),
                    )
                    tracker.removeInactiveScanners(setOf(scannerId % 32))
                }
            }
            val reload = executor.submit {
                start.await()
                repeat(2_000) { timestamp ->
                    tracker.snapshot()
                    tracker.expire(nowMillis = timestamp.toLong(), timeoutMillis = 10_000)
                    tracker.isEmpty
                }
            }

            start.countDown()
            replay.get(5, TimeUnit.SECONDS)
            reload.get(5, TimeUnit.SECONDS)
        } finally {
            executor.shutdownNow()
        }
    }
}
