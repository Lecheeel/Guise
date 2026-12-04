package io.github.lecheeel.guise.data.repository.profile

import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

internal enum class BackupSection { PROFILE, OVERRIDES, SCOPE, DEVICE }

internal object ProfileBackup {
    private const val FORMAT = "guise-profile-backup"
    private const val VERSION = 1
    private val json = Json { prettyPrint = true }
    private val packageName = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)*")

    @Serializable
    private data class Backup(val format: String, val version: Int, val configuration: ModuleConfiguration)

    fun write(output: OutputStream, configuration: ModuleConfiguration) {
        output.writeProfileDocument(json.encodeToString(Backup(
            FORMAT, VERSION, configuration.copy(environmentReplay = null, virtualCamera = null),
        )))
    }

    fun read(input: InputStream): ModuleConfiguration {
        val backup = json.decodeFromString<Backup>(input.readProfileDocument())
        require(backup.format == FORMAT && backup.version == VERSION) { "Unsupported backup format" }
        val configuration = backup.configuration.copy(environmentReplay = null, virtualCamera = null)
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
