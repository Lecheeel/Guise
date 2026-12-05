package io.github.lecheeel.guise

import io.github.lecheeel.guise.client.FrameworkScopes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameworkScopesTest {
    @Test
    fun overlappingRequestsSendOnlyNewPackagesAndReleasePartialApprovalsForManualRetry() {
        val service = Any()
        val scopes = FrameworkScopes { service }
        scopes.updateApproved(service, checkNotNull(scopes.beginRead(service)), setOf("already-approved"))
        val first = checkNotNull(scopes.reserve(service, setOf("already-approved", "first", "second")))
        val overlapping = checkNotNull(scopes.reserve(service, setOf("second", "third")))
        assertEquals(setOf("first", "second"), first.packages)
        assertEquals(setOf("third"), overlapping.packages)
        assertNull(scopes.reserve(service, setOf("first", "second", "third")))

        assertEquals(setOf("first"), scopes.finish(first, setOf("first", "outside-request")))
        assertEquals(setOf("already-approved", "first"), scopes.approvedPackages.value)
        assertEquals(setOf("third"), scopes.requestedPackages.value)
        val retry = checkNotNull(scopes.reserve(service, setOf("first", "second")))
        assertEquals(setOf("second"), retry.packages)
        assertNull(scopes.finish(first, setOf("second")))
        assertEquals(setOf("second", "third"), scopes.requestedPackages.value)
    }

    @Test
    fun anOlderScopeReadCannotEraseANewApproval() {
        val service = Any()
        val scopes = FrameworkScopes { service }
        scopes.updateApproved(service, checkNotNull(scopes.beginRead(service)), emptySet())
        val batch = checkNotNull(scopes.reserve(service, setOf("app")))
        val olderRead = checkNotNull(scopes.beginRead(service))
        scopes.finish(batch, setOf("app"))
        scopes.updateApproved(service, olderRead, emptySet())
        assertEquals(setOf("app"), scopes.approvedPackages.value)
        assertNull(scopes.reserve(service, setOf("app")))
    }

    @Test
    fun callbacksAndDisconnectFromTheOldServiceCannotChangeTheNewOne() {
        val firstService = Any()
        val secondService = Any()
        var connected: Any? = firstService
        val scopes = FrameworkScopes { connected }
        val firstRead = checkNotNull(scopes.beginRead(firstService))
        val first = checkNotNull(scopes.reserve(firstService, setOf("app")))
        connected = secondService
        scopes.updateApproved(secondService, checkNotNull(scopes.beginRead(secondService)), setOf("second-approved"))
        val second = checkNotNull(scopes.reserve(secondService, setOf("app")))
        scopes.disconnect(firstService)
        scopes.updateApproved(firstService, firstRead, setOf("first-approved"))
        assertNull(scopes.finish(first, setOf("app")))
        assertEquals(setOf("app"), scopes.requestedPackages.value)
        assertEquals(setOf("second-approved"), scopes.approvedPackages.value)
        assertEquals(setOf("app"), scopes.finish(second, setOf("app")))
    }
}
