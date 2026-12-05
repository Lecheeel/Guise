package io.github.lecheeel.guise.ui.screen.environment

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.toRoute
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.environment.EnvironmentPlayback
import io.github.lecheeel.guise.data.environment.EnvironmentSnapshot
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.ui.EnvironmentDetailDestination
import io.github.lecheeel.guise.ui.EnvironmentImportDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.InputStream

@Composable
internal fun EnvironmentImportRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val store = koinInject<EnvironmentStore>()
    val playback = koinInject<EnvironmentPlayback>()
    val resolver = LocalContext.current.contentResolver
    val model = viewModel(viewModelStoreOwner = entry) {
        val uri = Uri.parse(entry.toRoute<EnvironmentImportDestination>().documentUri)
        EnvironmentImportModel(store, playback) { resolver.openInputStream(uri) }
    }
    val state by model.state.collectAsStateWithLifecycle()
    val saving = (state as? ImportState.Review)?.saving == true
    BackHandler(enabled = saving) {}
    LaunchedEffect(state) {
        val saved = state as? ImportState.Saved ?: return@LaunchedEffect
        if (nav.currentBackStackEntry == entry) nav.navigate(EnvironmentDetailDestination(saved.recordId)) {
            popUpTo<EnvironmentImportDestination> { inclusive = true }
        }
    }

    InformationScaffold(stringResource(R.string.environment_import_review), backEnabled = !saving) { modifier ->
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            when (val current = state) {
                ImportState.Loading, is ImportState.Saved -> CircularProgressIndicator(Modifier.padding(20.dp))
                ImportState.Unreadable -> Text(stringResource(R.string.environment_import_read_failed), Modifier.padding(20.dp))
                is ImportState.Review -> Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                    EnvironmentReadings(current.snapshot, Modifier.weight(1f)) {
                        EnvironmentReplayPanel(
                            title = stringResource(R.string.environment_replay_title),
                            detail = current.replay?.let { environmentReplayCoverage(it) }
                                ?: stringResource(R.string.environment_replay_unavailable),
                        )
                    }
                    if (current.saveFailed) Text(
                        stringResource(R.string.environment_import_save_failed),
                        Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(
                        onClick = model::save,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    ) { Text(stringResource(R.string.environment_import_save)) }
                }
            }
        }
    }
}

private sealed interface ImportState {
    data object Loading : ImportState
    data object Unreadable : ImportState
    data class Review(
        val snapshot: EnvironmentSnapshot,
        val replay: EnvironmentReplay?,
        val saving: Boolean = false,
        val saveFailed: Boolean = false,
    ) : ImportState
    data class Saved(val recordId: String) : ImportState
}

private class EnvironmentImportModel(
    private val store: EnvironmentStore,
    playback: EnvironmentPlayback,
    open: () -> InputStream?,
) : ViewModel() {
    private val current = MutableStateFlow<ImportState>(ImportState.Loading)
    val state = current.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                val snapshot = store.readImport(open)
                val replay = withContext(Dispatchers.IO) { playback.preview("", snapshot) }
                current.value = ImportState.Review(snapshot, replay)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                current.value = ImportState.Unreadable
            }
        }
    }

    fun save() {
        val review = current.value as? ImportState.Review ?: return
        if (review.saving) return
        current.value = review.copy(saving = true, saveFailed = false)
        viewModelScope.launch {
            try {
                current.value = ImportState.Saved(store.save(review.snapshot).id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                current.value = review.copy(saveFailed = true)
            }
        }
    }
}
