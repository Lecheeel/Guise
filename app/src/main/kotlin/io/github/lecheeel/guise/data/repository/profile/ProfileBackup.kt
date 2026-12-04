package io.github.lecheeel.guise.data.repository.profile

import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer

internal enum class BackupSection { PROFILE, OVERRIDES, SCOPE, DEVICE }

internal object ProfileBackup {
    private const val FORMAT = "guise-profile-backup"
    private const val VERSION = 1
    private const val MAX_BYTES = 2 * 1024 * 1024
    private val json = Json { prettyPrint = true }
    private val packageName = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)*")

    @Serializable
    private data class Backup(val format: String, val version: Int, val configuration: ModuleConfiguration)

    fun write(output: OutputStream, configuration: ModuleConfiguration) {
        val bytes = json.encodeToString(Backup(FORMAT, VERSION, configuration)).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES) { "Backup is too large" }
        output.write(bytes)
    }

    fun read(input: InputStream): ModuleConfiguration {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val length = input.read(buffer)
            if (length < 0) break
            require(bytes.size() + length <= MAX_BYTES) { "Backup is too large" }
            bytes.write(buffer, 0, length)
        }
        val source = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        val backup = json.decodeFromString<Backup>(source)
        require(backup.format == FORMAT && backup.version == VERSION) { "Unsupported backup format" }
        val configuration = backup.configuration
        val packages = configuration.overrides.keys.asSequence() + configuration.scope.allowlist.orEmpty() + configuration.scope.blocklist
        require(packages.all { it.length <= 255 && packageName.matches(it) }) { "Invalid package name in backup" }
        return configuration
    }

    fun restore(
        current: ModuleConfiguration,
        imported: ModuleConfiguration,
        sections: Set<BackupSection>,
        replaceOverrides: Boolean,
    ): ModuleConfiguration {
        val overrides = when {
            BackupSection.OVERRIDES !in sections -> current.overrides
            replaceOverrides -> imported.overrides
            else -> current.overrides + imported.overrides
        }
        val scopeSource = if (BackupSection.SCOPE in sections) imported else current
        val scope = scopeSource.scope
        return current.copy(
            profile = if (BackupSection.PROFILE in sections) imported.profile else current.profile,
            overrides = overrides,
            // A legacy implicit allowlist follows overrides until a different set of apps is restored.
            scope = if (scope.allowlist == null && overrides.keys != scopeSource.overrides.keys) {
                scope.copy(allowlist = scopeSource.allowedPackages)
            } else scope,
            device = if (BackupSection.DEVICE in sections) imported.device else current.device,
        )
    }
}
