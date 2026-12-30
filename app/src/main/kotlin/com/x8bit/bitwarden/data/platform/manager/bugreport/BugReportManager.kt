package com.x8bit.bitwarden.data.platform.manager.bugreport

import com.mikelward.androidlog.android.CollectedReport

/**
 * Creates bug reports and lets the user share them. Nothing is ever sent automatically.
 */
interface BugReportManager {
    /**
     * Creates a report of the app's version, its settings, the device and what the app recently
     * logged, for the user to check before sharing it.
     */
    suspend fun createReport(): CollectedReport

    /**
     * Lets the user choose where to send the [report], which is also copied to the clipboard.
     */
    fun shareReport(report: CollectedReport)
}
