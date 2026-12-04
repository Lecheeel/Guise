package io.github.lecheeel.guise.util.app

import android.icu.text.Collator
import java.util.Locale

internal enum class AppSortOrder { NAME, PACKAGE, INSTALL_TIME, UPDATE_TIME }

internal class AppCatalog(
    val sequence: Int,
    val packageGeneration: Int,
    val localeTags: String,
    apps: List<App>,
    locale: Locale,
) {
    private val orders = run {
        val names = Collator.getInstance(locale)
        val byName = compareBy<App> { it.isSystemApp }
            .thenComparator { first, second -> names.compare(first.name, second.name) }
            .thenBy(App::packageName)
        mapOf(
            AppSortOrder.NAME to apps.sortedWith(byName),
            AppSortOrder.PACKAGE to apps.sortedBy(App::packageName),
            AppSortOrder.INSTALL_TIME to apps.sortedWith(compareByDescending(App::firstInstallTime).thenBy(App::packageName)),
            AppSortOrder.UPDATE_TIME to apps.sortedWith(compareByDescending(App::lastUpdateTime).thenBy(App::packageName)),
        )
    }

    fun ordered(order: AppSortOrder): List<App> = orders.getValue(order)
}
