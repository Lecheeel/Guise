package io.github.lecheeel.guise.hook.hooker.device

/** Tracks one synthetic advertisement per active Bluetooth scan client. */
internal class BluetoothAdvertisementTracker<T> {
    data class Key(val scannerId: Int, val address: String)

    data class Lost<T>(
        val key: Key,
        val advertisement: T,
    )

    data class Snapshot<T>(
        val key: Key,
        val advertisement: T,
        val matchLost: Boolean,
        val sightings: Int,
        val firstReported: Boolean,
        val lastSeenMillis: Long,
    )

    private data class Seen<T>(
        val advertisement: T,
        val matchLost: Boolean,
        val sightings: Int,
        val firstReported: Boolean,
        val lastSeenMillis: Long,
    )

    private val seen = mutableMapOf<Key, Seen<T>>()

    val isEmpty: Boolean
        @Synchronized get() = seen.isEmpty()

    @Synchronized
    fun observe(
        key: Key,
        advertisement: T,
        firstMatch: Boolean,
        matchLost: Boolean,
        requiredSightings: Int,
        nowMillis: Long,
    ): Boolean {
        val previous = seen[key]
        val sightings = (previous?.sightings ?: 0) + if (previous?.lastSeenMillis == nowMillis) 0 else 1
        val firstReported = previous?.firstReported == true ||
            firstMatch && sightings >= requiredSightings.coerceAtLeast(1)
        seen[key] = Seen(
            advertisement = advertisement,
            matchLost = matchLost,
            sightings = sightings,
            firstReported = firstReported,
            lastSeenMillis = nowMillis,
        )
        return firstReported && previous?.firstReported != true
    }

    @Synchronized
    fun removeInactiveScanners(scannerIds: Set<Int>) {
        seen.keys.removeAll { it.scannerId !in scannerIds }
    }

    @Synchronized
    fun snapshot(): List<Snapshot<T>> = seen.map { (key, state) ->
        Snapshot(key, state.advertisement, state.matchLost, state.sightings, state.firstReported, state.lastSeenMillis)
    }

    @Synchronized
    fun restore(snapshots: List<Snapshot<T>>) {
        seen.clear()
        snapshots.forEach { state ->
            seen[state.key] = Seen(
                state.advertisement,
                state.matchLost,
                state.sightings,
                state.firstReported,
                state.lastSeenMillis,
            )
        }
    }

    @Synchronized
    fun expire(nowMillis: Long, timeoutMillis: Long): List<Lost<T>> {
        val expired = seen.filterValues { nowMillis - it.lastSeenMillis >= timeoutMillis }
        expired.forEach { (key, _) -> seen.remove(key) }
        return expired.mapNotNull { (key, state) ->
            state.takeIf { it.matchLost }?.let { Lost(key, it.advertisement) }
        }
    }

    @Synchronized
    fun clear() = seen.clear()
}
