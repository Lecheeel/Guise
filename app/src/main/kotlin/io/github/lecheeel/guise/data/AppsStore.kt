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
            launch { loadApp(Member.USER) }
            launch { loadApp(Member.SYSTEM) }
        }
    }

    private suspend fun loadApp(member: Member) {
        val stateFlow = member.stateFlow
        stateFlow.update { it.copy(isLoading = true) }
        try {
            val apps = appScanner.scanAppsAsUser(member.scanMode).sortedWith(AppSortComparator.AppNameLocaleComparator)
            stateFlow.update { it.copy(apps = apps) }
        } finally {
            stateFlow.update { it.copy(isLoading = false) }
        }
    }

    private val Member.stateFlow: MutableStateFlow<AppState>
        get() = when (this) {
            Member.SYSTEM -> _sysAppsState
            Member.USER -> _userAppsState
        }

    data class AppState(
        val apps: List<App> = emptyList(),
        val isLoading: Boolean = true,
    )

    enum class Member(val scanMode: AppScanner.ScanMode) {
        USER(
            scanMode = AppScanner.ScanMode.USER
        ),
        SYSTEM(
            scanMode = AppScanner.ScanMode.SYSTEM
        );
    }

}
