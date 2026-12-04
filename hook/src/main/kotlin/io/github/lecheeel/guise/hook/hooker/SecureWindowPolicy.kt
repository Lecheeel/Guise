package io.github.lecheeel.guise.hook.hooker

internal object SecureWindowPolicy {
    const val FLAG_SECURE = 0x00002000

    fun setFlags(flags: Int, mask: Int, allowScreenshots: Boolean): Int {
        if (mask and FLAG_SECURE == 0) return flags
        return flags.withSecureFlag(secure = !allowScreenshots)
    }

    fun addFlags(flags: Int, allowScreenshots: Boolean): Int =
        flags.withSecureFlag(secure = !allowScreenshots)

    fun clearFlags(flags: Int, allowScreenshots: Boolean): Int =
        if (allowScreenshots) flags else flags and FLAG_SECURE.inv()

    fun layoutFlags(flags: Int, allowScreenshots: Boolean): Int =
        flags.withSecureFlag(secure = !allowScreenshots)

    private fun Int.withSecureFlag(secure: Boolean): Int =
        if (secure) this or FLAG_SECURE else this and FLAG_SECURE.inv()
}
