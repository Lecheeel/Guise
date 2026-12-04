package io.github.lecheeel.guise.ui.screen.launch.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class HomeViewModel(
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _stateFlow = MutableStateFlow(HomeState(appQuery = savedStateHandle.get<String>(QUERY).orEmpty()))

    val stateFlow: StateFlow<HomeState> = _stateFlow.asStateFlow()

    fun onAppQueryChange(query: String) {
        savedStateHandle[QUERY] = query
        _stateFlow.update { it.copy(appQuery = query) }
    }

    private companion object {
        const val QUERY = "appQuery"
    }
}
