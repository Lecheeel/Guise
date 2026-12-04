package io.github.lecheeel.guise.data.repository.profile

import android.content.Context
import android.util.AtomicFile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale
import java.util.UUID

@Serializable
internal enum class ProfileTemplateKind {
    @SerialName("app") APP,
    @SerialName("device") DEVICE,
}

@Serializable
internal data class ProfileTemplate(
    val id: String,
    val name: String,
    val kind: ProfileTemplateKind,
    val profile: HookProfiles,
)

internal class DuplicateProfileTemplateName : IllegalArgumentException()

internal val ProfileTemplate.nameKey get() = kind to name.lowercase(Locale.ROOT)

internal class ProfileTemplateStore(context: Context) {
    private val path = File(context.filesDir, "profile-templates.json")
    private val file = AtomicFile(path)

    suspend fun list(): List<ProfileTemplate> = withContext(Dispatchers.IO) { mutex.withLock { read() } }

    suspend fun add(name: String, kind: ProfileTemplateKind, profile: HookProfiles): List<ProfileTemplate> {
        require(profile.isAvailable)
        val template = ProfileTemplate(UUID.randomUUID().toString(), validateName(name), kind, profile.copy(packageName = null))
        return update { templates ->
            if (templates.any { it.nameKey == template.nameKey }) {
                throw DuplicateProfileTemplateName()
            }
            listOf(template) + templates
        }
    }

    suspend fun rename(id: String, name: String): List<ProfileTemplate> {
        val title = validateName(name)
        return update { templates ->
            val updated = templates.single { it.id == id }.copy(name = title)
            if (templates.any { it.id != id && it.nameKey == updated.nameKey }) {
                throw DuplicateProfileTemplateName()
            }
            templates.map { if (it.id == id) updated else it }
        }
    }

    suspend fun replaceProfile(id: String, original: HookProfiles, profile: HookProfiles): List<ProfileTemplate> {
        require(profile.isAvailable)
        return update { templates ->
            val template = templates.single { it.id == id }
            check(template.profile == original) { "Template values changed while editing" }
            templates.map { if (it.id == id) template.copy(profile = profile.copy(packageName = null)) else it }
        }
    }

    suspend fun remove(id: String): List<ProfileTemplate> = update { it.filterNot { template -> template.id == id } }

    suspend fun merge(incoming: List<ProfileTemplate>): List<ProfileTemplate> = update { templates ->
        ProfileTemplateTransfer.newTemplates(templates, incoming) + templates
    }

    private suspend fun update(transform: (List<ProfileTemplate>) -> List<ProfileTemplate>): List<ProfileTemplate> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val current = read()
                val updated = transform(current)
                if (updated != current) write(updated)
                updated
            }
        }

    private fun read(): List<ProfileTemplate> {
        val bytes = try {
            file.readFully()
        } catch (error: FileNotFoundException) {
            if (path.exists()) throw error
            return emptyList()
        }
        val library = Json.decodeFromString<Library>(bytes.decodeToString())
        check(library.version == VERSION)
        return library.templates
    }

    private fun write(templates: List<ProfileTemplate>) {
        val bytes = Json.encodeToString(Library(VERSION, templates)).encodeToByteArray()
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
    }

    @Serializable
    private data class Library(val version: Int, val templates: List<ProfileTemplate>)

    companion object {
        const val MAX_NAME_LENGTH = 60
        fun validateName(name: String): String = name.trim().also {
            require(it.length in 1..MAX_NAME_LENGTH && it.none(Character::isISOControl))
        }

        private const val VERSION = 1
        private val mutex = Mutex()
    }
}
