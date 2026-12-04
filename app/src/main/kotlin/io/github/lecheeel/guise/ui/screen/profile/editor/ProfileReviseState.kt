package io.github.lecheeel.guise.ui.screen.profile.editor

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

@Composable
fun rememberProfileReviseState(profiles: Profiles): ProfileReviseState =
    rememberSaveable(profiles, saver = profileStateSaver) { ProfileReviseState(profiles) }

@Stable
class ProfileReviseState(profiles: Profiles) {
    val profilesState = mutableStateOf(profiles)
    var editor: ProfileReviseEditor by mutableStateOf(ProfileReviseEditor.None)
        private set

    fun edit(editor: ProfileReviseEditor) {
        this.editor = editor
    }

    fun editNone() = edit(ProfileReviseEditor.None)

    fun update(profiles: Profiles) {
        profilesState.value = profiles
    }

    fun updateAndDone(profiles: Profiles) {
        update(profiles)
        editNone()
    }
}

private val profileStateSaver = Saver<ProfileReviseState, Bundle>(
    save = { state ->
        Bundle().apply {
            putString("profile", state.profilesState.value.toJsonStr())
            putString("package", state.profilesState.value.packageName)
            putInt("editor", state.editor.title)
        }
    },
    restore = {
        val profile = Profiles.fromJsonStr(it.getString("profile").orEmpty()).copy(packageName = it.getString("package"))
        val title = it.getInt("editor")
        ProfileReviseState(profile).apply {
            val restored = when {
                it.getBoolean("devicePreset") -> ProfileReviseEditor.DevicePreset
                else -> ProfilesReviseItemsDef.asSequence().flatten().filterIsInstance<ProfileReviseEditor>()
                    .firstOrNull { candidate -> candidate.title == title }
            }
            if (restored != null) edit(restored)
        }
    }
)
