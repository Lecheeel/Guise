package io.github.lecheeel.guise.util.app

import android.icu.text.Collator


internal fun appNameComparator(): Comparator<App> {
    val collator = Collator.getInstance()
    return Comparator { first, second -> collator.compare(first.name, second.name) }
}
