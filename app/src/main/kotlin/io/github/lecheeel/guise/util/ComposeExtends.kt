package io.github.lecheeel.guise.util

import androidx.compose.runtime.MutableState

inline fun <T> MutableState<T>.update(function: (T) -> T) {
    value = function(value)
}
