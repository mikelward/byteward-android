package com.x8bit.bitwarden.data.platform.manager.bugreport

import android.content.Context
import com.bitwarden.annotation.OmitFromCoverage
import com.mikelward.androidlog.DebugLog
import com.mikelward.androidlog.android.DebugFileSink
import com.mikelward.androidlog.android.ProcessExits
import com.x8bit.bitwarden.BuildConfig
import timber.log.Timber
import kotlin.concurrent.thread

private const val MAX_TRACE_FRAMES = 12

/**
 * Byteward's debug log. It stays on the device, and leaves only in a bug report that the user
 * chooses to share.
 */
@OmitFromCoverage
object BytewardLog : DebugLog(maxTraceFrames = MAX_TRACE_FRAMES) {
    /**
     * The saved log of this run and the last few, or `null` before [start].
     */
    var files: DebugFileSink? = null
        private set

    /**
     * Starts recording what the app logs, crashes, and why the app last closed. Call before
     * anything else in the app logs. Calling again changes nothing.
     */
    fun start(context: Context) {
        if (files != null) return
        val sink = DebugFileSink.scrubbing(
            log = this,
            context = context,
            persistLine = ::maskSecrets,
        )
        sink.start()
        addSink(sink, Destination.DEVICE)
        files = sink
        Timber.plant(BytewardLogTree(log = this))
        pinnedEvent(
            "App started, version %s (%s)",
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE,
        )
        // Asks the system, so it can't hold up the app's start.
        thread(name = "process-exits") {
            ProcessExits.logRecent(context = context, log = this, includeDescription = true)
        }
    }
}
