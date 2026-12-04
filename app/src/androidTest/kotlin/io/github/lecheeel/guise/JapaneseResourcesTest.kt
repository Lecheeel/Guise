package io.github.lecheeel.guise

import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class JapaneseResourcesTest {
    @Test
    fun japaneseResourcesFormatCountsAndLabelsInASeparateContext() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val before = target.resources.configuration.locales
        val configuration = Configuration(target.resources.configuration)
        configuration.setLocales(LocaleList(Locale.JAPAN, Locale.US))
        val japanese = target.createConfigurationContext(configuration)

        assertEquals("端末全体の偽装", japanese.getString(R.string.device_profile_title))
        assertEquals("モバイルネットワークの種類", japanese.getString(R.string.mobile_network_type))
        assertEquals("記録を書き出せませんでした。", japanese.getString(R.string.environment_export_failed))
        assertEquals("QR コードを 5 枚中 2 枚読み取りました", japanese.getString(R.string.template_qr_import_progress, 2, 5))
        assertEquals("精度 1.5 m", japanese.getString(R.string.environment_accuracy, 1.5))
        assertEquals("アプリ別のプロファイル · スコープ外", japanese.getString(R.string.override_out_of_scope))
        assertEquals("DPI", japanese.getString(R.string.density_dpi))
        assertEquals(before, target.resources.configuration.locales)
    }
}
