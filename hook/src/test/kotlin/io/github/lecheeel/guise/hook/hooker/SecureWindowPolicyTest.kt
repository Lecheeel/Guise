package io.github.lecheeel.guise.hook.hooker

import org.junit.Assert.assertEquals
import org.junit.Test

class SecureWindowPolicyTest {
    private val secure = SecureWindowPolicy.FLAG_SECURE
    private val unrelated = 0x00000400

    @Test
    fun setFlagsChangesOnlyTheSecureBitWhenTheMaskIncludesIt() {
        assertEquals(
            unrelated,
            SecureWindowPolicy.setFlags(secure or unrelated, secure, allowScreenshots = true),
        )
        assertEquals(
            secure or unrelated,
            SecureWindowPolicy.setFlags(unrelated, secure, allowScreenshots = false),
        )
        assertEquals(
            secure or unrelated,
            SecureWindowPolicy.setFlags(secure or unrelated, unrelated, allowScreenshots = true),
        )
    }

    @Test
    fun addFlagsAndLayoutParametersFollowBothPolicies() {
        assertEquals(unrelated, SecureWindowPolicy.addFlags(secure or unrelated, allowScreenshots = true))
        assertEquals(secure or unrelated, SecureWindowPolicy.addFlags(unrelated, allowScreenshots = false))
        assertEquals(secure or unrelated, SecureWindowPolicy.clearFlags(secure or unrelated, allowScreenshots = true))
        assertEquals(unrelated, SecureWindowPolicy.clearFlags(secure or unrelated, allowScreenshots = false))
        assertEquals(unrelated, SecureWindowPolicy.layoutFlags(secure or unrelated, allowScreenshots = true))
        assertEquals(secure or unrelated, SecureWindowPolicy.layoutFlags(unrelated, allowScreenshots = false))
    }
}
