package io.github.lecheeel.guise

import android.os.IBinder
import android.os.Parcel
import android.os.Process
import io.github.lecheeel.guise.hook.diagnostics.CameraOutputReport
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationReply
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationReport
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookInstallationReplyTest {
    @Test
    fun rejectsWrongCallerMalformedPacketsAndDuplicateReports() {
        val payload = intArrayOf(1, 4, 2, 1)
        val wrongUid = HookInstallationReply(Process.myUid() + 1, Process.myPid())
        val wrongPid = HookInstallationReply(Process.myUid(), Process.myPid() + 1)
        assertFalse(send(wrongUid, payload))
        assertFalse(send(wrongPid, payload))
        assertNull(wrongUid.report)
        assertNull(wrongPid.report)

        val reply = HookInstallationReply(Process.myUid(), Process.myPid())
        assertFalse(send(reply, intArrayOf(1, 4, 2)))
        assertFalse(send(reply, intArrayOf(1, 4, 2, 0, 0)))
        assertFalse(send(reply, intArrayOf(1, -1, 2, 0)))
        assertFalse(send(reply, intArrayOf(2, 4, 2, 0)))
        assertNull(reply.report)
        assertTrue(send(reply, payload))
        assertFalse(send(reply, intArrayOf(1, 3, 0, 0)))
        assertEquals(HookInstallationReport(4, 2, 1), reply.report)
    }

    @Test
    fun receivesOutputReportFromExpectedProcess() {
        val output = CameraOutputReport(1, 0, 10, null, 17, 600, null, null, false, false)
        val report = HookInstallationReply(Process.myUid(), Process.myPid())
        val header = intArrayOf(2, 10, 0, 0)
        assertFalse(send(report, header, "{"))
        assertTrue(send(report, header, Json.encodeToString(output)))
        assertEquals(HookInstallationReport(10, 0, 0, output), report.report)
    }

    private fun send(receiver: IBinder, parts: IntArray, additional: String? = null): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            parts.forEach(data::writeInt)
            additional?.let(data::writeString)
            receiver.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)
        } finally {
            reply.recycle()
            data.recycle()
        }
    }
}
