package io.github.lecheeel.guise.ui.screen.profile.components

import java.text.Normalizer
import java.util.Locale

private val wordSeparator = Regex("[^\\p{L}\\p{N}]+")
private val arabicMarks = Regex("[\u0640\u064B-\u065F\u0670]")

internal fun profileFieldSearchKey(text: String): String {
    val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    return wordSeparator.replace(arabicMarks.replace(normalized, ""), " ").trim()
}

internal data class ProfileEditorSection(
    val header: ProfileReviseHeader,
    val entries: List<ProfileReviseEditor>,
    val searchKeys: List<String>,
) {
    fun matching(profile: Profiles, terms: List<String>, configuredOnly: Boolean): List<ProfileReviseEditor> =
        entries.filterIndexed { index, editor ->
            (!configuredOnly || (editor is ProfileReviseEditor.Editor<*> && editor.isEdited(profile))) &&
                terms.all { it in searchKeys[index] }
        }
}
