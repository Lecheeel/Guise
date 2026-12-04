package io.github.lecheeel.guise

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.PendingDeviceScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class PendingDeviceScopeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test.pending.device.scope"
    private var enabled = true
    private var connected = false
    private var submitted = 0

    private fun requests() = PendingDeviceScope(
        context.getSharedPreferences(name, Context.MODE_PRIVATE),
        isDeviceProfileEnabled = { enabled },
        submit = {
            if (connected) submitted++
            connected
        },
    )

    @After
    fun removeTestPreferences() {
        context.deleteSharedPreferences(name)
    }

    @Test
    fun disconnectedSaveResumesOnceWithANewRequestHandler() = runBlocking {
        requests().onProfileSaved(wasEnabled = false)
        assertEquals(0, submitted)
        connected = true
        requests().onFrameworkAvailable()
        assertEquals(1, submitted)
        requests().onFrameworkAvailable()
        requests().onProfileSaved(wasEnabled = true)
        assertEquals(1, submitted)
    }

    @Test
    fun disablingTheDeviceProfileCancelsPendingDelivery() = runBlocking {
        val pending = requests()
        pending.onProfileSaved(wasEnabled = false)
        enabled = false
        pending.onProfileSaved(wasEnabled = true)
        enabled = true
        connected = true
        requests().onFrameworkAvailable()
        assertEquals(0, submitted)
    }

    @Test
    fun restoringAnAlreadyEnabledProfileDoesNotCreateARequest() = runBlocking {
        connected = true
        val pending = requests()
        pending.onProfileSaved(wasEnabled = true)
        pending.onFrameworkAvailable()
        assertEquals(0, submitted)
    }
}
