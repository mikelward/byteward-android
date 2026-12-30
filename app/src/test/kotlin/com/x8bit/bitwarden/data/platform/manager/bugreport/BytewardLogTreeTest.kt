package com.x8bit.bitwarden.data.platform.manager.bugreport

import com.mikelward.androidlog.DebugLog
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import timber.log.Timber
import java.io.IOException

class BytewardLogTreeTest {
    private val log = DebugLog()
    private val tree = BytewardLogTree(log = log)

    @BeforeEach
    fun setup() {
        Timber.plant(tree)
    }

    @AfterEach
    fun tearDown() {
        Timber.uproot(tree)
    }

    @Test
    fun `a Timber call should be logged with the name of the class that made it`() {
        Timber.d("Sync finished")

        assertTrue(lastEntry().endsWith("BytewardLogTreeTest: Sync finished"))
    }

    @Test
    fun `a Timber call with an error should log the message, the error and its cause once`() {
        Timber.e(IOException("Unreachable", IllegalStateException("Closed")), "Sync failed")

        val entry = lastEntry()
        assertTrue(entry.contains("Sync failed"))
        assertEquals(1, entry.split("java.io.IOException: Unreachable").size - 1)
        assertEquals(1, entry.split("IllegalStateException: Closed").size - 1)
    }

    @Test
    fun `a Timber call should be masked`() {
        Timber.w("Login(password=hunter2)")

        assertTrue(lastEntry().endsWith("Login(password=•••)"))
    }

    @Test
    fun `network requests should be logged without their headers and bodies`() {
        val network = "BitwardenNetworkClient"
        Timber.tag(network).d("--> POST https://example.com/identity/connect/token")
        Timber.tag(network).d("Device-Type: 0")
        Timber.tag(network).d("grant_type: hunter2")
        Timber.tag(network).d("<-- 400 https://example.com/identity/connect/token (9ms)")

        val lines = log.snapshot().joinToString(separator = "\n")
        assertTrue(lines.contains("--> POST https://example.com/identity/connect/token"))
        assertTrue(lines.contains("<-- 400 https://example.com/identity/connect/token (9ms)"))
        assertFalse(lines.contains("Device-Type"))
        assertFalse(lines.contains("hunter2"))
    }

    private fun lastEntry(): String = log.snapshot().last()
}
