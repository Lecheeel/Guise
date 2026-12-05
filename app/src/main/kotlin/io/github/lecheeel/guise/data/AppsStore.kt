package io.github.lecheeel.guise.data

import android.content.Context
import androidx.annotation.MainThread
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.lecheeel.guise.util.app.AppCatalog
import io.github.lecheeel.guise.util.app.AppScanner
import io.github.lecheeel.guise.util.app.AppSortOrder
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class AppListScreen(val preferenceKey: String) { SCOPE("scope_order"), OVERRIDES("overrides_order") }

class AppsStore(
    private val appScanner: AppScanner,
    context: Context,
) : ViewModel() {

    private val _appState = MutableStateFlow(AppState())
    internal val appState = _appState.asStateFlow()
    private var refreshJob: Job? = null
    private var publishedGeneration = -1

    init {
        viewModelScope.launch {
            appScanner.packageChanges.collect {
                if (_appState.value.catalog != null) refresh()
            }
        }
    }

    private val preferences by lazy { context.getSharedPreferences("guise.app-lists", Context.MODE_PRIVATE) }
    private val sortOrders by lazy {
        AppListScreen.entries.associateWith { screen ->
            val saved = preferences.getString(screen.preferenceKey, null)
            MutableStateFlow(AppSortOrder.entries.firstOrNull { it.name == saved } ?: AppSortOrder.NAME)
        }
    }

    internal fun sortOrder(screen: AppListScreen): StateFlow<AppSortOrder> = sortOrders.getValue(screen)

    @MainThread
    internal fun setSortOrder(screen: AppListScreen, order: AppSortOrder) {
        preferences.edit { putString(screen.preferenceKey, order.name) }
        sortOrders.getValue(screen).value = order
    }

    @MainThread
    internal fun refreshIfStale() {
        val catalog = _appState.value.catalog
        if (catalog == null || publishedGeneration != catalogGeneration ||
            catalog.packageGeneration != appScanner.packageChanges.value
        ) refresh()
    }

    @MainThread
    fun refresh(force: Boolean = false) {
        if (force) invalidateCatalog()
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            if (force || _appState.value.catalog == null) _appState.update { it.copy(isLoading = true) }
            try {
                while (true) {
                    val generation = catalogGeneration
                    val previous = _appState.value.catalog.takeIf { publishedGeneration == generation }
                    val catalog = appScanner.refreshCatalog(previous)
                    if (generation == catalogGeneration && catalog.packageGeneration == appScanner.packageChanges.value) {
                        publishedGeneration = generation
                        _appState.value = AppState(catalog, isLoading = false)
                        break
                    }
                }
            } finally {
                _appState.update { it.copy(isLoading = false) }
            }
        }
    }

    internal data class AppState(
        val catalog: AppCatalog? = null,
        val isLoading: Boolean = true,
    )

    internal companion object {
        // Activity startup can invalidate a previously used catalog without constructing the app-list store.
        private var catalogGeneration = 0

        @MainThread
        fun invalidateCatalog() {
            catalogGeneration++
        }
    }
}
