package io.github.lecheeel.guise.util

internal fun String.asciiDecimalDigits(): String = buildString(length) {
    for (character in this@asciiDecimalDigits) {
        val digit = character.digitToIntOrNull()
        append(if (digit == null) character else '0' + digit)
    }
}
