package io.github.lecheeel.guise.data.repository.profile

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.MainThread
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class BuiltInTemplateVisibility(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("guise.template-visibility", Context.MODE_PRIVATE))

    private val state = MutableStateFlow(ProfileTemplateKind.entries.associateWith { kind ->
        preferences.getStringSet(kind.name, null).orEmpty().toSet()
    })
    val hidden = state.asStateFlow()

    @MainThread
    fun setHidden(kind: ProfileTemplateKind, preset: BuiltInProfileTemplate, hidden: Boolean) {
        val current = state.value.getValue(kind)
        val updated = if (hidden) current + preset.id else current - preset.id
        if (updated == current) return
        preferences.edit { putStringSet(kind.name, updated) }
        state.value = state.value + (kind to updated)
    }
}
