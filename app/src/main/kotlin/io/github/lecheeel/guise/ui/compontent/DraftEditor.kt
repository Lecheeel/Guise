package io.github.lecheeel.guise.ui.compontent

import android.util.Log
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.currentBackStackEntryAsState
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalNavigationMotion
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.NavigationMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class DraftEditorActions(
    val saving: Boolean,
    val save: () -> Unit,
    val back: () -> Unit,
    val backMotion: Modifier,
)

@Composable
internal fun rememberDraftEditor(
    changed: Boolean,
    fieldEditorOpen: Boolean = false,
    canSave: Boolean = true,
    @StringRes failureMessage: Int = R.string.profile_save_failed,
    @StringRes unsavedMessage: Int = R.string.draft_unsaved_detail,
    onSaved: () -> Unit = {},
    write: suspend () -> Int,
): DraftEditorActions {
    val nav = LocalNavHostController.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val top by nav.currentBackStackEntryAsState()
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val animateBack = LocalNavigationMotion.current == NavigationMotion.FULL
    var saving by remember { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val preview = remember { Animatable(0f) }

    fun save(leave: Boolean) {
        if (saving || !changed || !canSave) return
        saving = true
        scope.launch {
            try {
                val savedMessage = withContext(Dispatchers.IO) { write() }
                onSaved()
                confirm = false
                showMessage(savedMessage)
                if (leave) nav.popBackStack()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("GuiseEditor", "Could not save profile", error)
                confirm = false
                showMessage(failureMessage)
            } finally {
                saving = false
            }
        }
    }

    fun back() {
        if (saving || fieldEditorOpen) return
        if (changed) confirm = true else nav.popBackStack()
    }

    PredictiveBackHandler(
        enabled = top?.lifecycle === lifecycle && (changed || saving) && !confirm && !fieldEditorOpen,
    ) { progress ->
        try {
            progress.collect { event ->
                if (animateBack && !saving) {
                    val direction = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
                    preview.snapTo(direction * event.progress)
                }
            }
        } catch (cancelled: CancellationException) {
            if (animateBack) scope.launch { preview.animateTo(0f, tween(durationMillis = 140)) }
            throw cancelled
        }
        if (animateBack) preview.snapTo(0f)
        back()
    }

    if (confirm && (changed || saving)) AlertDialog(
        onDismissRequest = { if (!saving) confirm = false },
        title = { Text(stringResource(R.string.draft_unsaved_title)) },
        text = { Text(stringResource(unsavedMessage)) },
        dismissButton = {
            FlowRow {
                TextButton(enabled = !saving, onClick = { confirm = false }) {
                    Text(stringResource(R.string.draft_keep_editing))
                }
                TextButton(enabled = !saving, onClick = {
                    confirm = false
                    nav.popBackStack()
                }) { Text(stringResource(R.string.draft_discard)) }
            }
        },
        confirmButton = {
            if (canSave) {
                TextButton(enabled = !saving, onClick = { save(leave = true) }) {
                    Text(stringResource(R.string.draft_save_and_leave))
                }
            }
        },
    )

    val backMotion = if (changed && animateBack) Modifier.graphicsLayer { translationX = 24.dp.toPx() * preview.value }
    else Modifier
    return DraftEditorActions(saving, { save(leave = false) }, ::back, backMotion)
}
