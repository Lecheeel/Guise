package io.github.lecheeel.guise

import android.content.res.Configuration
import android.icu.text.Bidi
import android.os.LocaleList
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.ui.screen.profile.components.profileFieldSearchKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ArabicResourcesTest {
    @Test
    fun resourceContextKeepsRightToLeftLayoutAndIsolatesMixedText() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val before = target.resources.configuration.locales
        val configuration = Configuration(target.resources.configuration)
        configuration.setLocales(LocaleList(Locale.forLanguageTag("ar-EG-u-nu-arab"), Locale.US))
        val arabic = target.createConfigurationContext(configuration)

        assertEquals(View.LAYOUT_DIRECTION_RTL, arabic.resources.configuration.layoutDirection)
        assertEquals("محاكاة الجهاز", arabic.getString(R.string.device_profile_title))
        assertEquals("خصائص النظام", arabic.getString(R.string.system_properties))
        assertEquals("تم استلام ٢ من أصل ٥ من رموز QR", arabic.getString(R.string.template_qr_import_progress, 2, 5))
        assertEquals("الدقة \u2066١٫٥ m\u2069", arabic.getString(R.string.environment_accuracy, 1.5))

        val revision = "2.0.0-alpha.1-debug"
        val installed = arabic.getString(R.string.update_installed_version, revision)
        assertTrue(installed.endsWith("\u2066$revision\u2069"))
        val bidi = Bidi()
        val change = arabic.getString(R.string.template_field_change, "Asia/Tokyo", "Etc/UTC")
        bidi.setPara(change, Bidi.RTL, null)
        val visual = bidi.writeReordered(Bidi.REMOVE_BIDI_CONTROLS.toInt())
        assertEquals("Etc/UTC ← Asia/Tokyo", visual)
        assertEquals("مشغل الشبكة", profileFieldSearchKey("مُشَغِّـل الشبكة"))
        assertEquals(before, target.resources.configuration.locales)
    }
}
