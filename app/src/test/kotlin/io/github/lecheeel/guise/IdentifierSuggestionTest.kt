package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.AdvertisingIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.IccidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.ImeiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.ImsiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MacAddressRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MeidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.SerialNumberRandomRepo
import io.github.lecheeel.guise.data.repository.profile.imsiRandomRepo
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentifierSuggestionTest {
    @Test
    fun imsiUsesTheConfiguredOperatorWithBothMncWidths() {
        for (plmn in listOf("46001", "310260")) {
            assertTrue(imsiRandomRepo(plmn).generate(32).all { it.value.startsWith(plmn) && IdentifierFormats.isImsi(it.value) })
        }
    }

    @Test
    fun generatedIdentifierSuggestionsMatchTheirExpectedFormats() {
        assertTrue(ImeiRandomRepo.generate(32).all { IdentifierFormats.isImei(it.value) })
        assertTrue(MeidRandomRepo.generate(32).all { IdentifierFormats.isMeid(it.value) })
        assertTrue(ImsiRandomRepo.generate(32).all { IdentifierFormats.isImsi(it.value) })
        assertTrue(IccidRandomRepo.generate(32).all { IdentifierFormats.isIccid(it.value) })
        assertTrue(AdvertisingIdRandomRepo.generate(32).all { IdentifierFormats.isAdvertisingIdentifier(it.value) })
        assertTrue(SerialNumberRandomRepo.generate(32).all { IdentifierFormats.isSerialNumber(it.value) })
        assertTrue(MacAddressRandomRepo.generate(32).all { IdentifierFormats.isMacAddress(it.value) })
    }
}
