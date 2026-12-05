package io.github.lecheeel.guise.data.repository.profile

import android.content.res.Resources
import android.os.Build
import com.highcapable.betterandroid.system.extension.utils.SystemProperties
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.util.app.App
import java.util.Locale

internal object ProfilesPlaceholderRepo {
    private val properties by lazy {
        PropertiesProfile(
            brand = Build.BRAND,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            product = Build.PRODUCT,
            device = Build.DEVICE,
            buildId = Build.ID,
            displayId = Build.DISPLAY,
            fingerprint = Build.FINGERPRINT,
            characteristics = SystemProperties.get("ro.build.characteristics"),
        )
    }

    fun forApp(app: App?): HookProfiles {
        val configuration = Resources.getSystem().configuration
        return HookProfiles(
            properties = properties,
            versionName = app?.versionName,
            versionCode = app?.versionCode,
            language = Locale.getDefault().toString(),
            densityDpi = configuration.densityDpi,
            fontScale = configuration.fontScale,
        )
    }
}
