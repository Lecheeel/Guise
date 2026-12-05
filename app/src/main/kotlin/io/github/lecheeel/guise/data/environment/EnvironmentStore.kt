package io.github.lecheeel.guise.data.environment

import android.content.Context
import android.util.AtomicFile
import io.github.lecheeel.guise.util.readUtf8Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

internal data class EnvironmentRecord(val id: String, val timestamp: Long)

internal class EnvironmentStore(context: Context) {
    private val directory = File(context.noBackupFilesDir, "environment")
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    suspend fun list(): List<EnvironmentRecord> = withContext(Dispatchers.IO) {
        directory.listFiles().orEmpty().mapNotNull { file ->
            val match = filePattern.matchEntire(file.name) ?: return@mapNotNull null
            val time = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            EnvironmentRecord(file.name, time)
        }.sortedByDescending { it.timestamp }
    }

    suspend fun save(snapshot: EnvironmentSnapshot): EnvironmentRecord = withContext(Dispatchers.IO) {
        check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
        val record = EnvironmentRecord(
            "${snapshot.startedAtMillis}-${UUID.randomUUID()}.json",
            snapshot.startedAtMillis,
        )
        val file = AtomicFile(fileFor(record.id))
        val bytes = json.encodeToString(EnvironmentSnapshot.serializer(), snapshot).encodeToByteArray()
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
        record
    }

    suspend fun read(id: String): EnvironmentSnapshot = withContext(Dispatchers.IO) {
        val data = AtomicFile(fileFor(id)).readFully().decodeToString()
        json.decodeFromString(EnvironmentSnapshot.serializer(), data)
    }

    suspend fun readImport(open: () -> InputStream?): EnvironmentSnapshot = withContext(Dispatchers.IO) {
        val data = checkNotNull(open()).use { it.readUtf8Document(MAX_IMPORT_BYTES) }
        json.decodeFromString<EnvironmentSnapshot>(data).also { snapshot ->
            require(snapshot.schemaVersion == ENVIRONMENT_SCHEMA_VERSION) { "Unsupported environment record version" }
            require(snapshot.startedAtMillis >= 0 && snapshot.finishedAtMillis >= 0) { "Invalid capture time" }
            require(snapshot.wifi.data.orEmpty().size <= 128 && snapshot.satellites.data.orEmpty().size <= 192 &&
                snapshot.gnssMeasurements.data?.signals.orEmpty().size <= 192 &&
                snapshot.bluetooth.data.orEmpty().size <= 128 && snapshot.cells.data.orEmpty().size <= 128 &&
                snapshot.carriers.data.orEmpty().size <= 8
            ) { "Too many environment readings" }
        }
    }

    suspend fun writeExport(id: String, open: () -> OutputStream?) = withContext(Dispatchers.IO) {
        AtomicFile(fileFor(id)).openRead().use { input ->
            checkNotNull(open()).use { output -> input.copyTo(output) }
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val file = fileFor(id)
        AtomicFile(file).delete()
        check(!file.exists())
    }

    private fun fileFor(id: String): File {
        require(filePattern.matches(id))
        return File(directory, id)
    }

    private companion object {
        const val MAX_IMPORT_BYTES = 8 * 1024 * 1024
        val filePattern = Regex("""([0-9]+)-[0-9a-f-]{36}\.json""")
    }
}
