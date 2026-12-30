package com.x8bit.bitwarden.data.platform.manager.bugreport

import android.util.Log
import com.mikelward.androidlog.DebugLog
import timber.log.Timber
import java.io.PrintWriter
import java.io.StringWriter

private const val NETWORK_TAG = "BitwardenNetworkClient"
private const val MAX_MESSAGE_CHARS = 2_000

/**
 * Copies what the app logs through [Timber] into [log], so that Bitwarden's log calls end up in
 * bug reports without changing any of them.
 */
internal class BytewardLogTree(
    private val log: DebugLog,
) : Timber.DebugTree() {
    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        // Developer builds also log request headers and bodies, which hold sign-in details and
        // would push everything else out of the log.
        if (tag == NETWORK_TAG && !message.isRequestSummary()) return
        val text = maskSecrets(message.withoutStackTrace(t).take(MAX_MESSAGE_CHARS))
        val line = tag?.let { "$it: $text" } ?: text
        if (t != null) record(priority, line, t) else record(priority, line)
    }

    private fun record(priority: Int, line: String, throwable: Throwable) {
        when (priority) {
            Log.ERROR, Log.ASSERT -> log.error(throwable, "%s", line)
            else -> log.failure(throwable, "%s", line)
        }
    }

    private fun record(priority: Int, line: String) {
        when (priority) {
            Log.ERROR, Log.ASSERT -> log.error("%s", line)
            Log.WARN -> log.warning("%s", line)
            Log.INFO -> log.info("%s", line)
            Log.VERBOSE -> log.verbose("%s", line)
            else -> log.event("%s", line)
        }
    }
}

private fun String.isRequestSummary(): Boolean = startsWith("--> ") || startsWith("<-- ")

/**
 * The message without the full stack trace that [Timber] adds to it. The log records its own,
 * shorter one, which keeps every cause.
 */
private fun String.withoutStackTrace(throwable: Throwable?): String {
    throwable ?: return this
    val trace = StringWriter().also { throwable.printStackTrace(PrintWriter(it, true)) }.toString()
    return removeSuffix(trace).trimEnd()
}
