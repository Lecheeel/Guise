package io.github.lecheeel.guise

import androidx.lifecycle.SavedStateHandle
import io.github.lecheeel.guise.ui.screen.profile.template.templateTargetSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateSelectionDraftTest {
    @Test
    fun selectionBelongsToItsPreviewAcrossMultipleVisitsToThePicker() {
        val preview = SavedStateHandle()
        val packages = arrayListOf("com.android.settings", "com.android.systemui")
        templateTargetSelection(preview, SavedStateHandle()).value = packages

        assertEquals(packages, templateTargetSelection(preview, SavedStateHandle()).value)
        assertTrue(templateTargetSelection(SavedStateHandle(), SavedStateHandle()).value.isEmpty())
    }

    @Test
    fun restoresThePreviousPickerStateWithoutRestoringRemovedSelections() {
        val preview = SavedStateHandle()
        val packages = arrayListOf("com.android.settings")
        val legacyPicker = SavedStateHandle(mapOf("appTemplateBatchTargets" to packages))
        val selection = templateTargetSelection(preview, legacyPicker)

        assertEquals(packages, selection.value)
        selection.value = arrayListOf()
        assertTrue(templateTargetSelection(preview, legacyPicker).value.isEmpty())
    }
}
