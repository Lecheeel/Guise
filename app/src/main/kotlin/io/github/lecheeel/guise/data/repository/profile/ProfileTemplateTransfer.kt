package io.github.lecheeel.guise.data.repository.profile

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

internal object ProfileTemplateTransfer {
    private const val FORMAT = "guise-profile-templates"
    private const val VERSION = 1
    private val json = Json { prettyPrint = true }

    @Serializable
    private data class Export(val format: String, val version: Int, val templates: List<ProfileTemplate>)

    fun write(output: OutputStream, templates: List<ProfileTemplate>) {
        output.writeProfileDocument(json.encodeToString(Export(FORMAT, VERSION, templates)))
    }

    fun compactTemplate(template: ProfileTemplate): String =
        Json.encodeToString(Export(FORMAT, VERSION, listOf(template)))

    fun read(input: InputStream): List<ProfileTemplate> {
        val export = json.decodeFromString<Export>(input.readProfileDocument())
        require(export.format == FORMAT && export.version == VERSION) { "Unsupported template format" }
        val ids = mutableSetOf<String>()
        val names = mutableSetOf<Pair<ProfileTemplateKind, String>>()
        return export.templates.map { template ->
            val normalized = template.copy(name = ProfileTemplateStore.validateName(template.name))
            require(UUID.fromString(template.id).toString() == template.id && ids.add(template.id))
            require(normalized.profile.isAvailable && names.add(normalized.nameKey))
            normalized
        }
    }

    fun newTemplates(existing: List<ProfileTemplate>, incoming: List<ProfileTemplate>): List<ProfileTemplate> {
        val ids = existing.mapTo(mutableSetOf(), ProfileTemplate::id)
        val names = existing.mapTo(mutableSetOf(), ProfileTemplate::nameKey)
        return incoming.filter { template ->
            val key = template.nameKey
            if (template.id in ids || key in names) {
                false
            } else {
                ids.add(template.id)
                names.add(key)
                true
            }
        }
    }
}
