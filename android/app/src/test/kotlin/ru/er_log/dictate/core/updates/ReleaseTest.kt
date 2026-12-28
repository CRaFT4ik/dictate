package ru.er_log.dictate.core.updates

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    private val release = Release(42, "dictate-build-123", "Dictate-android.apk", 3,
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")

    @Test fun rejectsSubstitutedAndTruncatedApks() = runTest {
        val out = ByteArrayOutputStream()
        release.copyVerified("abc".byteInputStream(), out) {}
        assertEquals("abc", out.toString())
        for (invalid in listOf("ab", "abd", "abcd")) {
            val result = runCatching { release.copyVerified(invalid.byteInputStream(), ByteArrayOutputStream()) {} }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun acceptsOnlyKnownAssetsAndReleaseTags() {
        assertEquals(1042, release.versionCode)
        assertThrows(IllegalArgumentException::class.java) { release.copy(tag = "../releases") }
        assertThrows(IllegalArgumentException::class.java) { release.copy(filename = "untrusted.apk") }
        assertThrows(IllegalArgumentException::class.java) { release.copy(bytes = Long.MAX_VALUE) }
    }
}
