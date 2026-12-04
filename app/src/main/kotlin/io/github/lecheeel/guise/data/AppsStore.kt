package io.github.lecheeel.guise.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppScanner
import io.github.lecheeel.guise.util.app.appNameComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AppsStore(
    private val appScanner: AppScanner
) : ViewModel() {

    private val _appState = MutableStateFlow(AppState())
    val appState = _appState.asStateFlow()
    private var refreshJob: Job? = null

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch(Dispatchers.Default) {
            _appState.update { it.copy(isLoading = true) }
            try {
                val (system, user) = appScanner.scanAppsAsUser()
                    .sortedWith(appNameComparator())
                    .partition(App::isSystemApp)
                _appState.value = AppState(apps = user + system, isLoading = false)
            } finally {
                _appState.update { it.copy(isLoading = false) }
            }
        }
    }

    data class AppState(
        val apps: List<App> = emptyList(),
        val isLoading: Boolean = true,
    )

}
