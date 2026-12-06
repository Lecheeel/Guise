package io.github.lecheeel.guise.hook.diagnostics

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicReference

@Serializable
data class HookInstallationReport(
    val interceptors: Int,
    val staticFields: Int,
    val warnings: Int,
    val camera: CameraOutputReport? = null,
)

@Serializable
data class CameraOutputReport(
    val routedPreview: Int,
    val unroutedPreview: Int,
    val previewAgeMs: Long?,
    val realPreviewAgeMs: Long?,
    val analysisAgeMs: Long?,
    val jpegAgeMs: Long?,
    val camera1PreviewAgeMs: Long?,
    val camera1JpegAgeMs: Long?,
    val sourceError: Boolean,
    val previewError: Boolean,
)

class HookInstallationReply(private val targetUid: Int, private val targetPid: Int) : Binder() {
    private val received = AtomicReference<HookInstallationReport?>(null)
    val report: HookInstallationReport? get() = received.get()

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
        if (Binder.getCallingUid() != targetUid || Binder.getCallingPid() != targetPid) return false
        val bytes = data.dataAvail()
        if (bytes !in REPORT_BYTES..MAX_REPORT_BYTES) return false
        val version = data.readInt()
        if (version != LEGACY_VERSION && version != VERSION) return false
        val interceptors = data.readInt()
        val staticFields = data.readInt()
        val warnings = data.readInt()
        val camera = when {
            version == LEGACY_VERSION && bytes == REPORT_BYTES -> null
            version == VERSION && data.dataAvail() >= Int.SIZE_BYTES -> {
                val serialized = data.readString()
                if (data.dataAvail() != 0) return false
                if (serialized == null) null else try {
                    Json.decodeFromString<CameraOutputReport>(serialized)
                } catch (_: IllegalArgumentException) {
                    return false
                }
            }
            else -> return false
        }
        val report = HookInstallationReport(interceptors, staticFields, warnings, camera)
        if (report.interceptors < 0 || report.staticFields < 0 || report.warnings < 0) return false
        if (!received.compareAndSet(null, report)) return false
        reply?.writeNoException()
        return true
    }

    companion object {
        const val EXTRA_REPLY = "io.github.lecheeel.guise.hook.INSTALLATION_REPLY"
        private const val LEGACY_VERSION = 1
        private const val VERSION = 2
        private const val REPORT_BYTES = 4 * Int.SIZE_BYTES
        private const val MAX_REPORT_BYTES = 2048

        internal fun send(receiver: IBinder, report: HookInstallationReport): Boolean {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInt(if (report.camera == null) LEGACY_VERSION else VERSION)
                data.writeInt(report.interceptors)
                data.writeInt(report.staticFields)
                data.writeInt(report.warnings)
                if (report.camera != null) data.writeString(Json.encodeToString(report.camera))
                // A synchronous transaction supplies the real caller PID to the receiver.
                receiver.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }
}

internal class HookInstallationAudit {
    private var thread: Thread? = Thread.currentThread()
    private var interceptors = 0
    private var fields = 0
    private var warnings = 0

    fun interceptorRegistered() {
        if (Thread.currentThread() === thread) interceptors++
    }

    fun staticFieldWritten() {
        if (Thread.currentThread() === thread) fields++
    }

    fun warning() {
        if (Thread.currentThread() === thread) warnings++
    }

    fun finish(): HookInstallationReport {
        thread = null
        return HookInstallationReport(interceptors, fields, warnings)
    }
}
