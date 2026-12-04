package io.github.lecheeel.guise.hook.hooker.device

import kotlinx.serialization.Serializable

/** Own slot 0 only. A modem write to any other slot survives apply and restore. */
@Serializable
internal data class CarrierPropertyOverlay(
    val previous: String?,
    val hadSlot: Boolean,
    val applied: String,
) {
    fun restore(current: List<String?>): List<String?> {
        if (!matches(current)) return current
        if (!hadSlot && current.size <= 1) return emptyList()
        return listOf(previous) + current.drop(1)
    }

    fun matches(current: List<String?>): Boolean = current.firstOrNull().orEmpty() == applied

    companion object {
        fun create(current: List<String?>, value: String) =
            CarrierPropertyOverlay(current.firstOrNull(), current.isNotEmpty(), value)
    }
}

@Serializable
internal data class CarrierPropertyEntry(
    val committed: CarrierPropertyOverlay? = null,
    val pending: CarrierPropertyOverlay? = null,
) {
    fun owner(current: List<String?>): CarrierPropertyOverlay? = pending?.takeIf { it.matches(current) } ?: committed
}
