package io.github.lecheeel.guise

import android.app.LocaleConfig
import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AppLanguageSupportTest {
    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun settingsOffersOnlyThePackagedAppLanguages() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val localeConfig = LocaleConfig(target)
        assertEquals(LocaleConfig.STATUS_SUCCESS, localeConfig.status)
        assertEquals(setOf("en", "zh-CN", "ja"), localeConfig.supportedLocales?.toLanguageTags()?.split(',')?.toSet())
    }

    @Test
    fun arabicDeviceLocaleFallsBackToTheAvailableResources() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val configuration = Configuration(target.resources.configuration)
        configuration.setLocales(LocaleList(Locale.forLanguageTag("ar-EG"), Locale.JAPAN))
        val japaneseFallback = target.createConfigurationContext(configuration)
        assertEquals("端末全体の偽装", japaneseFallback.getString(R.string.device_profile_title))

        configuration.setLocales(LocaleList(Locale.forLanguageTag("ar-EG")))
        val englishFallback = target.createConfigurationContext(configuration)
        assertEquals("Device-wide simulation", englishFallback.getString(R.string.device_profile_title))
    }
}
