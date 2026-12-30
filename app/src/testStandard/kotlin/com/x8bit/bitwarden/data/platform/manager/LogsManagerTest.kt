package com.x8bit.bitwarden.data.platform.manager

import com.bitwarden.data.repository.model.Environment
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.x8bit.bitwarden.data.platform.repository.SettingsRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import timber.log.Timber

class LogsManagerTest {
    private val crashlytics: FirebaseCrashlytics = mockk(relaxed = true)
    private val settingsRepository: SettingsRepository = mockk(relaxed = true) {
        every { isCrashLoggingEnabled } returns true
    }

    @BeforeEach
    fun setUp() {
        mockkStatic(FirebaseCrashlytics::class)
        every { FirebaseCrashlytics.getInstance() } returns crashlytics
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(FirebaseCrashlytics::class)
        Timber.uprootAll()
    }

    @Test
    fun `crash reports should be turned off for a user who had them on`() {
        val logsManager = createLogsManager()

        assertFalse(logsManager.isEnabled)
        verify(exactly = 1) { crashlytics.isCrashlyticsCollectionEnabled = false }
        verify(exactly = 0) { crashlytics.isCrashlyticsCollectionEnabled = true }
    }

    @Test
    fun `crash reports should stay off when something turns them on`() {
        val logsManager = createLogsManager()

        logsManager.isEnabled = true

        assertFalse(logsManager.isEnabled)
        verify(exactly = 0) { crashlytics.isCrashlyticsCollectionEnabled = true }
    }

    @Test
    fun `errors and the user's ID should not be given to Crashlytics`() {
        val logsManager = createLogsManager()

        logsManager.trackNonFatalException(IllegalStateException("Fail!"))
        logsManager.setUserData(userId = "userId", environmentType = Environment.Type.US)

        verify(exactly = 0) {
            crashlytics.recordException(any())
            crashlytics.setUserId(any())
        }
    }

    private fun createLogsManager(): LogsManager = LogsManagerImpl(
        settingsRepository = settingsRepository,
        legacyAppCenterMigrator = mockk(relaxed = true),
    )
}
