package io.github.lecheeel.guise

import io.github.lecheeel.guise.client.requiredDeviceScopes
import io.github.lecheeel.guise.data.environment.BleObservation
import io.github.lecheeel.guise.data.environment.CarrierObservation
import io.github.lecheeel.guise.data.environment.CellObservation
import io.github.lecheeel.guise.data.environment.EnvironmentReading
import io.github.lecheeel.guise.data.environment.EnvironmentSnapshot
import io.github.lecheeel.guise.data.environment.GpsFix
import io.github.lecheeel.guise.data.environment.ReadingStatus
import io.github.lecheeel.guise.data.environment.SatelliteObservation
import io.github.lecheeel.guise.data.environment.WifiObservation
import io.github.lecheeel.guise.data.environment.replay
import io.github.lecheeel.guise.data.repository.profile.ProfileBackup
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.GnssEpoch
import io.github.lecheeel.guise.hook.profile.GnssSignalObservation
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ReplayCell
import io.github.lecheeel.guise.hook.profile.changedApprovedAppProfiles
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class EnvironmentReplayTest {
    @Test
    fun replayUsesValidRecordedBatteryLevelsAndPreservesLegacyRecords() {
        val olderRecord = Json.encodeToString(empty)
        assertNull(Json.decodeFromString<EnvironmentSnapshot>(olderRecord).battery)
        assertNull(empty.replay("record", false, false, false, false, batterySupported = true))
        val observed = empty.copy(battery = captured(0))
        val replay = requireNotNull(observed.replay("record", false, false, false, false, batterySupported = true))
        assertEquals(0, replay.profile.batteryLevel)
        assertEquals(setOf(DeviceServiceScope.SYSTEM), replay.requiredDeviceScopes)
        assertNull(observed.replay("record", true, true, true, true))
        for (invalid in listOf(captured(-1), captured(101), EnvironmentReading(ReadingStatus.UNAVAILABLE, 50))) {
            val record = empty.copy(battery = invalid)
            assertNull(record.replay("record", false, false, false, false, batterySupported = true))
        }
        assertEquals(observed, Json.decodeFromString<EnvironmentSnapshot>(Json.encodeToString(observed)))
    }

    @Test
    fun replayRequestsServicesForItsActualDeviceHooks() {
        val replay = EnvironmentReplay("record", 1, HookProfiles.Empty)
        val system = setOf(DeviceServiceScope.SYSTEM)
        val phone = setOf(DeviceServiceScope.PHONE)
        val location = system + DeviceServiceScope.fusedPackages
        assertEquals(emptySet<String>(), replay.requiredDeviceScopes)
        assertEquals(system, replay.copy(satellites = emptyList()).requiredDeviceScopes)
        assertEquals(system, replay.copy(wifi = emptyList()).requiredDeviceScopes)
        assertEquals(system, replay.copy(profile = HookProfiles(batteryLevel = 0)).requiredDeviceScopes)
        assertEquals(DeviceServiceScope.bluetoothPackages, replay.copy(bluetooth = emptyList()).requiredDeviceScopes)
        assertEquals(phone, replay.copy(profile = HookProfiles(mobileNetType = 13)).requiredDeviceScopes)
        assertEquals(system + phone, replay.copy(cell = ReplayCell("LTE", null)).requiredDeviceScopes)
        assertEquals(system + phone, replay.copy(profile = HookProfiles(disableCellLocation = true)).requiredDeviceScopes)
        assertEquals(location, replay.copy(profile = HookProfiles(latitude = 26.0)).requiredDeviceScopes)
        assertEquals(location + phone, replay.copy(profile = HookProfiles(longitude = 39.0, simOperator = "00101")).requiredDeviceScopes)
    }

    @Test
    fun manualDeviceScopesFollowInstalledHookFamiliesAndAndroidVersions() {
        val system = setOf(DeviceServiceScope.SYSTEM)
        val phone = setOf(DeviceServiceScope.PHONE)
        fun needed(profile: HookProfiles, sdk: Int = 34) = DeviceProfile(true, profile).requiredDeviceScopes(sdk)
        assertEquals(emptySet<String>(), DeviceProfile(false, HookProfiles(batteryLevel = 37)).requiredDeviceScopes(34))
        assertEquals(emptySet<String>(), needed(HookProfiles(batteryLevel = -1)))
        assertEquals(emptySet<String>(), needed(HookProfiles(language = "ja", simPresent = false)))
        assertEquals(system, needed(HookProfiles(batteryLevel = 0)))
        assertEquals(system, needed(HookProfiles(wifiMac = "02:11:22:33:44:55")))
        assertEquals(phone, needed(HookProfiles(imei = "490154203237518")))
        assertEquals(system, needed(HookProfiles(serialNumber = "DEVICE-1234")))
        assertEquals(system + phone, needed(HookProfiles(iccid = "89014103211118510720", wifiMac = "02:11:22:33:44:55")))
        assertEquals(DeviceServiceScope.bluetoothPackages, needed(HookProfiles(bluetoothMac = "02:11:22:33:44:55")))
        assertEquals(phone, needed(HookProfiles(simPhoneNumber = "+12025550101", mobileNetType = 13)))
        assertEquals(system + phone, needed(HookProfiles(simOperator = "00101")))
        assertEquals(system + phone, needed(HookProfiles(disableCellLocation = true)))
        assertEquals(system + DeviceServiceScope.fusedPackages, needed(HookProfiles(longitude = 0.0)))
        assertEquals(emptySet<String>(), needed(HookProfiles(batteryLevel = 100), 30))
        assertEquals(phone, needed(HookProfiles(cid = 0), 30))
        assertEquals(emptySet<String>(), needed(HookProfiles(cid = 0), 29))
        assertEquals(phone, needed(HookProfiles(simPhoneNumber = "+12025550101", mobileNetType = 13), 26))
        assertEquals(emptySet<String>(), needed(HookProfiles(longitude = 0.0), 30))
    }

    @Test
    fun recordedFieldsSelectSupportedSourcesWithoutInventingAWifiConnection() {
        val wifi = WifiObservation("Network", "02:01:AB:00:00:01", 2437, -59, "[ESS]", 25)
        val lte = CellObservation("LTE", 4, true, "234", "15", 100L, 200, 99, 500, listOf(3), -95, 2, 10, true)
        val carrier = CarrierObservation(4, 0, "23415", "Carrier", "GB", 5, "23430", "Network", "gb", 13, 3, false)
        val snapshot = empty.copy(
            gps = captured(GpsFix(35.5, 139.5, 10f, 20.0, 0.5f, 90f, 10, 25, false)),
            wifi = EnvironmentReading(ReadingStatus.CACHED, listOf(wifi, wifi.copy(rssiDbm = -68))),
            cells = captured(listOf(lte.copy(registered = false), lte.copy(subscriptionId = 8, cellId = 200L), lte)),
            carriers = captured(listOf(carrier.copy(slot = 1, simOperator = "44010"), carrier)),
        )

        val replay = requireNotNull(snapshot.replay("record", true, true, true, true))
        assertEquals(10f, requireNotNull(replay.location).accuracyMeters)
        assertEquals(139.5, replay.profile.longitude)
        assertEquals("02:01:ab:00:00:01", replay.wifi?.single()?.bssid)
        assertNull(replay.profile.wifiSsid)
        assertEquals(100L, replay.profile.cid)
        assertEquals("23415", replay.cell?.operatorCode)
        assertEquals("23430", replay.profile.networkOperator)
        assertEquals("gb", replay.profile.simCountryIso)
    }

    @Test
    fun deniedUnavailableAndInvalidReadingsDifferFromAnObservedEmptyScan() {
        val invalid = empty.copy(
            gps = captured(GpsFix(Double.NaN, 129.0, null, null, null, null, 1, 10, false)),
            wifi = EnvironmentReading(ReadingStatus.PERMISSION_REQUIRED, listOf(
                WifiObservation("Network", "02:01:ab:00:00:01", 2437, -50, null, 25),
            )),
        )
        assertNull(invalid.replay("record", true, true, true, true))
        val observedEmpty = empty.copy(wifi = EnvironmentReading(ReadingStatus.EMPTY))
        assertEquals(emptyList<Any>(), observedEmpty.replay("record", true, true, true, true)?.wifi)
        assertNull(observedEmpty.replay("record", true, false, true, true))
        assertNull(observedEmpty.copy(schemaVersion = 2).replay("record", true, true, true, true))
    }

    @Test
    fun recordedBluetoothAdvertisementsRetainRawPayloadAndReadOlderBeaconRecords() {
        val legacy = Json.decodeFromString<BleObservation>(
            """{"address":"c2:51:32:01:11:ab","advertisedName":"Test","rssiDbm":-54,"txPowerDbm":-8,"connectable":true,"serviceUuids":["0000feaa-0000-1000-8000-00805f9b34fb"],"manufacturerData":{"76":"021500112233445566778899aabbccddeeff00010002c5"},"serviceData":{"0000feaa-0000-1000-8000-00805f9b34fb":"100001"},"elapsedRealtimeNanos":0,"beacon":null}""",
        )
        val extended = legacy.copy(
            advertisementHex = "020106050954657374", legacy = false, primaryPhy = 3, secondaryPhy = 2,
            advertisingSid = 6, periodicAdvertisingInterval = 24, addressType = 1, dataStatus = 2,
        )
        val snapshot = empty.copy(bluetooth = captured(listOf(legacy, legacy, extended)))
        val replay = requireNotNull(snapshot.replay("record", false, false, false, false, bluetoothSupported = true))
        val (restored, recorded) = requireNotNull(replay.bluetooth).also { assertEquals(2, it.size) }
        assertEquals("C2:51:32:01:11:AB", restored.address)
        assertEquals("050954657374020af80303aafe1aff4c00021500112233445566778899aabbccddeeff00010002c50616aafe100001",
            restored.payloadHex)
        assertEquals(extended.advertisementHex, recorded.payloadHex)
        assertFalse(recorded.legacy)
        assertEquals(1, recorded.addressType)
        assertEquals(2, recorded.dataStatus)
        assertNull(restored.addressType)
        assertEquals(listOf(3, 2, 6, 24), listOf(recorded.primaryPhy, recorded.secondaryPhy,
            recorded.advertisingSid, recorded.periodicAdvertisingInterval))
        assertNull(snapshot.replay("record", false, false, false, false))
    }

    @Test
    fun bluetoothReplayDistinguishesAnEmptyScanFromMissingAndInvalidReadings() {
        fun replay(reading: EnvironmentReading<List<BleObservation>>) = empty.copy(bluetooth = reading)
            .replay("record", false, false, false, false, bluetoothSupported = true)

        val inaccessible = BleObservation("02:00:00:00:00:00", null, -55, null, false,
            emptyList(), emptyMap(), emptyMap(), 0, null)
        assertNull(replay(captured(listOf(inaccessible))))
        assertNull(replay(EnvironmentReading(ReadingStatus.PERMISSION_REQUIRED)))
        assertEquals(emptyList<Any>(), replay(EnvironmentReading(ReadingStatus.EMPTY))?.bluetooth)
        val corrupted = inaccessible.copy(address = "c2:51:32:01:11:ad", advertisedName = "Test", advertisementHex = "ff09")
        assertEquals("050954657374", replay(captured(listOf(corrupted)))?.bluetooth?.single()?.payloadHex)
    }

    @Test
    fun satelliteOnlyReplayAcceptsOlderObservationsAndPreservesAvailableStatusFlags() {
        val original = Json.decodeFromString<SatelliteObservation>(
            """{"constellation":1,"svid":21,"cn0DbHz":0,"elevationDegrees":45,"azimuthDegrees":120,"usedInFix":false,"carrierFrequencyHz":null}""",
        )
        val current = original.copy(
            svid = 25, cn0DbHz = 30f, usedInFix = true, carrierFrequencyHz = 1_575_420_000f,
            hasEphemeris = true, hasAlmanac = true, basebandCn0DbHz = 28f,
        )
        val snapshot = empty.copy(satellites = captured(listOf(original, original.copy(elevationDegrees = null), current)))
        val replay = requireNotNull(snapshot.replay("record", true, false, false, false))
        val frame = requireNotNull(replay.satellites)
        assertEquals(2, frame.size)
        assertEquals(0f, frame.first().cn0DbHz)
        assertFalse(frame.first().hasAlmanac)
        assertNull(frame.first().basebandCn0DbHz)
        assertEquals(28f, frame.last().basebandCn0DbHz)
        assertEquals(current.carrierFrequencyHz, frame.last().carrierFrequencyHz)
        assertEquals(true, frame.last().usedInFix && frame.last().hasEphemeris && frame.last().hasAlmanac)
        assertNull(snapshot.replay("record", true, false, false, false, satellitesSupported = false))
    }

    @Test
    fun satelliteTimeoutHasNoOverlayButAnObservedEmptyFrameCanBeReplayed() {
        val noFrame = empty.copy(satellites = EnvironmentReading(ReadingStatus.TIMED_OUT))
        val emptyFrame = empty.copy(satellites = EnvironmentReading(ReadingStatus.EMPTY))
        assertNull(noFrame.replay("record", true, false, false, false))
        assertEquals(emptyList<Any>(), emptyFrame.replay("record", true, false, false, false)?.satellites)
    }

    @Test
    fun legacyGnssEpochReplaysTheRecordedValuesWithUnreportedQualityStillAbsent() {
        val epoch = Json.decodeFromString<GnssEpoch>(
            """{"receiverTimeNanos":2030000001,"fullBiasNanos":-2010000000000000,"biasNanos":2.5,"hardwareClockDiscontinuityCount":4,"signals":[{"constellation":1,"svid":21,"state":9,"timeOffsetNanos":1.1,"receivedSvTimeNanos":1920000001,"receivedSvTimeUncertaintyNanos":12,"cn0DbHz":36.0,"pseudorangeRateMetersPerSecond":-9.8,"carrierFrequencyHz":1575420000}]}""",
        )
        val snapshot = empty.copy(gnssMeasurements = captured(epoch))
        val replay = requireNotNull(snapshot.replay("record", true, false, false, false))
        assertEquals(setOf(DeviceServiceScope.SYSTEM), replay.requiredDeviceScopes)
        assertEquals(epoch, replay.gnssMeasurements)
        assertNull(replay.gnssMeasurements?.signals?.single()?.pseudorangeRateUncertaintyMetersPerSecond)
        assertNull(replay.gnssMeasurements?.fullTracking)
        assertNull(snapshot.replay("record", true, false, false, false, rawGnssSupported = false))
    }

    @Test
    fun gnssReplayRetainsAvailableQualityFieldsAndDropsInvalidSignals() {
        val signal = GnssSignalObservation(
            constellation = 6, svid = 12, state = 9, timeOffsetNanos = 0.1, receivedSvTimeNanos = 1234,
            receivedSvTimeUncertaintyNanos = 9, cn0DbHz = 37.0, pseudorangeRateMetersPerSecond = -122.5,
            carrierFrequencyHz = 1_575_420_000f, pseudorangeRateUncertaintyMetersPerSecond = 0.5,
            accumulatedDeltaRangeState = 1, accumulatedDeltaRangeMeters = 6.0,
            accumulatedDeltaRangeUncertaintyMeters = 0.1, multipathIndicator = 2, basebandCn0DbHz = 34.0,
            codeType = "X", snrDb = 15.0, automaticGainControlDb = -12.0,
        )
        val epoch = GnssEpoch(3450, -39405, 0.2, 3, listOf(signal.copy(cn0DbHz = null), signal),
            biasUncertaintyNanos = 0.3, elapsedRealtimeNanos = 90000, fullTracking = false)
        val snapshot = empty.copy(gnssMeasurements = captured(epoch))
        val replay = requireNotNull(snapshot.replay("record", true, false, false, false))
        assertEquals(epoch.copy(signals = listOf(signal)), replay.gnssMeasurements)
        assertNull(empty.copy(gnssMeasurements = captured(epoch.copy(signals = listOf(signal.copy(state = -1)))))
            .replay("record", true, false, false, false))
    }

    @Test
    fun playbackPausesEffectiveProfilesAndJournalsApprovedAppsInBothDirections() {
        val shared = "com.example.shared"
        val individual = "com.example.individual"
        val dormant = "com.example.dormant"
        val before = ModuleConfiguration(
            profile = HookProfiles(densityDpi = 320),
            scope = AppScope(allowlist = setOf(shared, individual)),
            overrides = mapOf(individual to HookProfiles(densityDpi = 288)),
            device = DeviceProfile(true, HookProfiles(latitude = 12.0)),
        )
        val replay = requireNotNull(empty.copy(wifi = EnvironmentReading(ReadingStatus.EMPTY))
            .replay("record", true, true, true, true))
        val active = before.copy(environmentReplay = replay)
        assertFalse(active.hasEffectiveProfile(shared))
        assertFalse(active.effectiveProfile(individual).isAvailable)
        assertEquals(before.overrides, active.overrides)
        assertEquals(HookProfiles.Empty, active.activeDeviceProfile)
        val approved = setOf(shared, individual, dormant)
        val paused = setOf(shared, individual)
        assertEquals(paused, changedApprovedAppProfiles(approved, before, active))
        assertEquals(paused, changedApprovedAppProfiles(approved, active, before))
        assertEquals(active, Json.decodeFromString<ModuleConfiguration>(Json.encodeToString(active)))
        assertEquals(before, active.copy(environmentReplay = null))
    }

    @Test
    fun backupOmitsReplaySessionAndRetainsTheStoredSettings() {
        val before = ModuleConfiguration(profile = HookProfiles(densityDpi = 320))
        val replay = requireNotNull(empty.copy(wifi = EnvironmentReading(ReadingStatus.EMPTY))
            .replay("record", true, true, true, true))
        val output = ByteArrayOutputStream()
        ProfileBackup.write(output, before.copy(environmentReplay = replay))
        assertEquals(before, ProfileBackup.read(output.toByteArray().inputStream()))
    }

    private fun <T> captured(value: T) = EnvironmentReading(ReadingStatus.CAPTURED, value)
    private fun <T> unavailable() = EnvironmentReading<T>(ReadingStatus.UNAVAILABLE)
    private val empty = EnvironmentSnapshot(1, 5, unavailable(), unavailable(), unavailable(),
        unavailable(), unavailable(), unavailable(), unavailable())
}
