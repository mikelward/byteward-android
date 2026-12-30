package com.x8bit.bitwarden.data.platform.manager.bugreport

import android.content.Context
import android.widget.Toast
import com.bitwarden.core.data.manager.BuildInfoManager
import com.bitwarden.core.data.manager.dispatcher.DispatcherManager
import com.bitwarden.core.data.manager.toast.ToastManager
import com.bitwarden.core.data.manager.util.deviceData
import com.bitwarden.data.repository.ServerConfigRepository
import com.mikelward.androidlog.DebugLog
import com.mikelward.androidlog.android.CollectedReport
import com.mikelward.androidlog.android.DebugFileSink
import com.mikelward.androidlog.android.DebugReport
import com.mikelward.androidlog.android.ShareOutcome
import com.x8bit.bitwarden.R
import com.x8bit.bitwarden.data.platform.manager.log.SettingsLogManager
import kotlinx.coroutines.withContext

/**
 * The default implementation of the [BugReportManager].
 */
@Suppress("LongParameterList")
internal class BugReportManagerImpl(
    private val context: Context,
    private val log: DebugLog,
    private val files: () -> DebugFileSink?,
    private val buildInfoManager: BuildInfoManager,
    private val dispatcherManager: DispatcherManager,
    private val serverConfigRepository: ServerConfigRepository,
    private val settingsLogManager: SettingsLogManager,
    private val toastManager: ToastManager,
) : BugReportManager {

    override suspend fun createReport(): CollectedReport = withContext(dispatcherManager.io) {
        DebugReport.collect(log, files()) {
            val details = details()
            val lines = DebugReport.logLines(
                log = log,
                budgetChars = (DebugReport.APP_SECTION_CHARS - details.length).coerceAtLeast(0),
            )
            // The lines hold error messages that weren't masked when they were logged.
            maskSecrets(details + lines.joinToString(separator = "\n"))
        }
    }

    override fun shareReport(report: CollectedReport) {
        val outcome = DebugReport.deliver(
            context = context,
            log = log,
            report = report,
            subject = context.getString(R.string.byteward_bug_report),
            chooserTitle = context.getString(R.string.send_bug_report),
            clipboardLabel = context.getString(R.string.byteward_bug_report),
        )
        log.event("Bug report: %s", outcome)
        when (outcome) {
            ShareOutcome.SHARED -> Unit
            ShareOutcome.COPIED_ONLY -> {
                toastManager.show(R.string.bug_report_copied, Toast.LENGTH_LONG)
            }

            ShareOutcome.FAILED -> {
                toastManager.show(R.string.could_not_share_bug_report, Toast.LENGTH_LONG)
            }
        }
    }

    private fun details(): String = buildString {
        val server = serverConfigRepository.serverConfigStateFlow.value?.serverData
        appendLine("Byteward ${buildInfoManager.versionData}")
        appendLine("Build: ${buildInfoManager.buildAndFlavor}")
        buildInfoManager.ciBuildInfo?.takeIf { it.isNotBlank() }?.let { appendLine("CI: $it") }
        appendLine("Bitwarden SDK: ${buildInfoManager.sdkData}")
        appendLine("Device: ${buildInfoManager.deviceData}")
        appendLine(
            listOfNotNull(
                "Server:",
                server?.server?.name ?: "Bitwarden",
                server?.version,
                server?.environment?.cloudRegion,
            )
                .joinToString(separator = " "),
        )
        appendLine()
        appendLine(settingsLogManager.data)
        appendLine("=== Log ===")
    }
}
