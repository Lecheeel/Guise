package io.github.lecheeel.guise.hook.profile.item

import io.github.lecheeel.guise.hook.profile.Profile
import kotlinx.serialization.Serializable

@Serializable
data class PropertiesProfile(
    val brand: String? = null,
    val manufacturer: String? = brand,
    val model: String? = null,
    val product: String? = null,
    val device: String? = null,
    val displayId: String? = null,
    val fingerprint: String? = null,
    val androidRelease: String? = null,
    val board: String? = null,
    val hardware: String? = null,

    val characteristics: String? = null,

    val customProperties: Map<String, String> = emptyMap(),
    val buildId: String? = null,
) : Profile {

    override val isAvailable: Boolean get() = this != Empty

    companion object {

        val Empty = PropertiesProfile()
    }
}
