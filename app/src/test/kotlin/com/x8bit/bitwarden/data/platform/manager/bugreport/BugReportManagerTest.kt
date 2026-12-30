package com.x8bit.bitwarden.data.platform.manager.bugreport

import android.content.Context
import android.widget.Toast
import com.bitwarden.core.data.manager.BuildInfoManager
import com.bitwarden.core.data.manager.dispatcher.FakeDispatcherManager
import com.bitwarden.core.data.manager.toast.ToastManager
import com.bitwarden.core.data.manager.util.deviceData
import com.bitwarden.data.repository.ServerConfigRepository
import com.mikelward.androidlog.DebugLog
import com.mikelward.androidlog.android.CollectedReport
import com.mikelward.androidlog.android.DebugReport
import com.mikelward.androidlog.android.ShareOutcome
import com.x8bit.bitwarden.R
import com.x8bit.bitwarden.data.platform.manager.log.SettingsLogManager
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class BugReportManagerTest {
    private val context: Context = mockk {
        every { getString(any()) } returns "text"
    }
    private val log = DebugLog()
    private val buildInfoManager: BuildInfoManager = mockk {
        every { versionData } returns "2026.11.0 (72)"
        every { buildAndFlavor } returns "release/standard"
        every { ciBuildInfo } returns null
        every { sdkData } returns "3.0.0"
    }
    private val serverConfigRepository: ServerConfigRepository = mockk {
        every { serverConfigStateFlow } returns MutableStateFlow(null)
    }
    private val settingsLogManager: SettingsLogManager = mockk {
        every { data } returns "Unlock with PIN: Enabled"
    }
    private val toastManager: ToastManager = mockk {
        every { show(messageId = any(), duration = any()) } just runs
    }

    private val manager: BugReportManager = BugReportManagerImpl(
        context = context,
        log = log,
        files = { null },
        buildInfoManager = buildInfoManager,
        dispatcherManager = FakeDispatcherManager(),
        serverConfigRepository = serverConfigRepository,
        settingsLogManager = settingsLogManager,
        toastManager = toastManager,
    )

    @BeforeEach
    fun setup() {
        mockkStatic(BuildInfoManager::deviceData)
        every { buildInfoManager.deviceData } returns "device_data"
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(BuildInfoManager::deviceData)
        unmockkObject(DebugReport)
    }

    @Test
    fun `createReport should include the version, settings and log`() = runTest {
        log.event("Sync finished")

        val text = manager.createReport().text

        assertTrue(text.contains("Byteward 2026.11.0 (72)"))
        assertTrue(text.contains("Unlock with PIN: Enabled"))
        assertTrue(text.contains("Sync finished"))
    }

    @Test
    fun `createReport should mask secrets in error messages`() = runTest {
        log.error(IllegalStateException("""Bad input: {"password":"hunter2"}"""), "Import failed")

        val text = manager.createReport().text

        assertTrue(text.contains("Import failed"))
        assertTrue(text.contains("Bad input"))
        assertFalse(text.contains("hunter2"))
    }

    @Test
    fun `createReport should keep the newest lines and fit the size limit`() = runTest {
        repeat(times = 300) { log.event("Line %s %s", it, "x".repeat(n = 200)) }

        val text = manager.createReport().text

        assertTrue(text.contains("Line 299 "))
        assertFalse(text.contains("Line 0 "))
        assertTrue(text.length <= DebugReport.MAX_REPORT_CHARS)
    }

    @Test
    fun `shareReport should show a toast only when the share sheet did not open`() {
        mockkObject(DebugReport)
        val report: CollectedReport = mockk()
        every {
            DebugReport.deliver(any(), any(), report, any(), any(), any(), any())
        } returnsMany listOf(ShareOutcome.SHARED, ShareOutcome.COPIED_ONLY, ShareOutcome.FAILED)

        manager.shareReport(report = report)
        verify(exactly = 0) { toastManager.show(messageId = any(), duration = any()) }

        manager.shareReport(report = report)
        verify(exactly = 1) { toastManager.show(R.string.bug_report_copied, Toast.LENGTH_LONG) }

        manager.shareReport(report = report)
        verify(exactly = 1) {
            toastManager.show(R.string.could_not_share_bug_report, Toast.LENGTH_LONG)
        }
    }
}
