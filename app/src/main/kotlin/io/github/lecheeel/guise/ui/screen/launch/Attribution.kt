package io.github.lecheeel.guise.ui.screen.launch

import androidx.annotation.StringRes
import io.github.lecheeel.guise.R

internal const val GUISE_PROJECT_URL = "https://github.com/Lecheeel/Guise"
internal const val ORIGINAL_GUISE_URL = "https://github.com/Houvven/Guise"

internal data class Attribution(
    val id: String,
    val name: String,
    val sourceUrl: String,
    @StringRes val license: Int? = null,
    @StringRes val description: Int? = null,
    val noticeAsset: String? = null,
) {
    val licenseAsset: String?
        get() = if (license == R.string.license_apache_2) "licenses/Apache-2.0.txt" else null
}

internal val dataAttributions = listOf(
    Attribution(
        "device-catalog",
        "Google Play",
        "https://support.google.com/googleplay/answer/1727131",
        description = R.string.attribution_device_catalog,
        noticeAsset = "device-catalog/NOTICE.txt",
    ),
    Attribution(
        "carrier-catalog",
        "mcc-mnc-list",
        "https://github.com/pbakondy/mcc-mnc-list/tree/97bc165252bb9bb5b37946898ec556c29a38feb8",
        license = R.string.license_mit,
        description = R.string.attribution_carrier_catalog,
        noticeAsset = "carrier/operators.NOTICE.txt",
    ),
    Attribution(
        "phone-number-data",
        "libphonenumber",
        "https://github.com/google/libphonenumber/tree/36931eec42d4f57335ebf0360d6cb7eec1300d50",
        license = R.string.license_apache_2,
        description = R.string.attribution_phone_number_data,
        noticeAsset = "carrier/phone-data-NOTICE.txt",
    ),
    Attribution(
        "portal",
        "Portal",
        "https://github.com/Lecheeel/Portal/tree/24a0e051",
        license = R.string.license_apache_2,
        description = R.string.attribution_portal,
        noticeAsset = "carrier/phone-data-NOTICE.txt",
    ),
)

internal val libraryAttributions = listOf(
    apacheLibrary("androidx", "AndroidX and Jetpack Compose", "https://developer.android.com/jetpack/androidx"),
    apacheLibrary("camerax", "CameraX", "https://developer.android.com/jetpack/androidx/releases/camera"),
    apacheLibrary("betterandroid", "BetterAndroid", "https://github.com/BetterAndroid/BetterAndroid"),
    apacheLibrary("compose-multiplatform", "Compose Multiplatform", "https://github.com/JetBrains/compose-multiplatform"),
    apacheLibrary("listenablefuture", "Guava ListenableFuture", "https://github.com/google/guava"),
    apacheLibrary("jetbrains-annotations", "JetBrains Annotations", "https://github.com/JetBrains/java-annotations"),
    apacheLibrary("jspecify", "JSpecify", "https://jspecify.dev/"),
    apacheLibrary("kavaref", "KavaRef", "https://github.com/HighCapable/KavaRef"),
    apacheLibrary("koin", "Koin", "https://github.com/InsertKoinIO/koin"),
    apacheLibrary("kotlin", "Kotlin", "https://github.com/JetBrains/kotlin"),
    apacheLibrary("kotlinx-coroutines", "kotlinx.coroutines", "https://github.com/Kotlin/kotlinx.coroutines"),
    apacheLibrary("kotlinx-serialization", "kotlinx.serialization", "https://github.com/Kotlin/kotlinx.serialization"),
    apacheLibrary("libsu", "libsu", "https://github.com/topjohnwu/libsu/tree/6.0.0"),
    apacheLibrary("libxposed", "libxposed service", "https://github.com/libxposed/service"),
    Attribution(
        "materialkolor", "MaterialKolor", "https://github.com/jordond/MaterialKolor/tree/6.1.0",
        license = R.string.license_mit, noticeAsset = "licenses/MaterialKolor.txt",
    ),
    apacheLibrary("material-color-utilities", "Material Color Utilities", "https://github.com/material-foundation/material-color-utilities"),
    Attribution(
        "colormath", "Colormath", "https://github.com/ajalt/colormath/tree/3.7.1",
        license = R.string.license_mit, noticeAsset = "licenses/Colormath.txt",
    ),
    apacheLibrary("poko", "Poko", "https://github.com/drewhamilton/Poko"),
    apacheLibrary("stately", "Stately", "https://github.com/touchlab/Stately"),
    apacheLibrary("zxing", "ZXing Core", "https://zxing.github.io/zxing/dependency-management.html"),
)

private fun apacheLibrary(id: String, name: String, sourceUrl: String) =
    Attribution(id, name, sourceUrl, license = R.string.license_apache_2)
