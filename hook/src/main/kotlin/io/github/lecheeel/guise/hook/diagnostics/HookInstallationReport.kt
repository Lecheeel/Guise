package io.github.lecheeel.guise.hook.diagnostics

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import kotlinx.serialization.Serializable
import java.util.concurrent.atomic.AtomicReference

@Serializable
data class HookInstallationReport(
    val interceptors: Int,
    val staticFields: Int,
    val warnings: Int,
)

class HookInstallationReply(private val targetUid: Int, private val targetPid: Int) : Binder() {
    private val received = AtomicReference<HookInstallationReport?>(null)
    val report: HookInstallationReport? get() = received.get()

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
        if (Binder.getCallingUid() != targetUid || Binder.getCallingPid() != targetPid) return false
        if (data.dataAvail() != REPORT_BYTES || data.readInt() != VERSION) return false
        val report = HookInstallationReport(data.readInt(), data.readInt(), data.readInt())
        if (report.interceptors < 0 || report.staticFields < 0 || report.warnings < 0) return false
        if (!received.compareAndSet(null, report)) return false
        reply?.writeNoException()
        return true
    }

    companion object {
        const val EXTRA_REPLY = "io.github.lecheeel.guise.hook.INSTALLATION_REPLY"
        private const val VERSION = 1
        private const val REPORT_BYTES = 4 * Int.SIZE_BYTES

        internal fun send(receiver: IBinder, report: HookInstallationReport): Boolean {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInt(VERSION)
                data.writeInt(report.interceptors)
                data.writeInt(report.staticFields)
                data.writeInt(report.warnings)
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
