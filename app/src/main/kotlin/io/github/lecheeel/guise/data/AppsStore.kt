package io.github.lecheeel.guise.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppScanner
import io.github.lecheeel.guise.util.app.AppSortComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AppsStore(
    private val appScanner: AppScanner
) : ViewModel() {

    private val _userAppsState = MutableStateFlow(AppState())
    private val _sysAppsState = MutableStateFlow(AppState())
    val userAppState = _userAppsState.asStateFlow()
    val sysAppState = _sysAppsState.asStateFlow()
    private var refreshJob: Job? = null

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch(Dispatchers.Default) {
            _userAppsState.update { it.copy(isLoading = true) }
            _sysAppsState.update { it.copy(isLoading = true) }
            try {
                val (system, user) = appScanner.scanAppsAsUser()
                    .sortedWith(AppSortComparator.AppNameLocaleComparator)
                    .partition(App::isSystemApp)
                _userAppsState.value = AppState(apps = user, isLoading = false)
                _sysAppsState.value = AppState(apps = system, isLoading = false)
            } finally {
                _userAppsState.update { it.copy(isLoading = false) }
                _sysAppsState.update { it.copy(isLoading = false) }
            }
        }
    }

    data class AppState(
        val apps: List<App> = emptyList(),
        val isLoading: Boolean = true,
    )

}
