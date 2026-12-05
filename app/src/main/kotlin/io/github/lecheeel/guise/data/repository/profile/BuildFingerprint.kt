package io.github.lecheeel.guise.data.repository.profile

import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile

internal const val MAX_BUILD_FINGERPRINT_LENGTH = 512

private const val FINGERPRINT_PART = "[^/:]+"
private val fingerprintFormat = Regex(
    "($FINGERPRINT_PART)/($FINGERPRINT_PART)/($FINGERPRINT_PART):($FINGERPRINT_PART)/($FINGERPRINT_PART)/$FINGERPRINT_PART:$FINGERPRINT_PART/$FINGERPRINT_PART",
)

internal fun parseBuildFingerprint(input: String): PropertiesProfile? {
    if (input.length > MAX_BUILD_FINGERPRINT_LENGTH) return null
    val fingerprint = input.trim()
    if (fingerprint.any { it !in '!'..'~' }) return null
    val match = fingerprintFormat.matchEntire(fingerprint) ?: return null
    val (brand, product, device, release, buildId) = match.destructured
    return PropertiesProfile(
        brand = brand,
        manufacturer = null,
        product = product,
        device = device,
        androidRelease = release,
        buildId = buildId,
        fingerprint = fingerprint,
    )
}
