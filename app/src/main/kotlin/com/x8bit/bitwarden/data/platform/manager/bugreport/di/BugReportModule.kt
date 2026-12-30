package com.x8bit.bitwarden.data.platform.manager.bugreport.di

import android.content.Context
import com.bitwarden.core.data.manager.BuildInfoManager
import com.bitwarden.core.data.manager.dispatcher.DispatcherManager
import com.bitwarden.core.data.manager.toast.ToastManager
import com.bitwarden.data.repository.ServerConfigRepository
import com.x8bit.bitwarden.data.platform.manager.bugreport.BugReportManager
import com.x8bit.bitwarden.data.platform.manager.bugreport.BugReportManagerImpl
import com.x8bit.bitwarden.data.platform.manager.bugreport.BytewardLog
import com.x8bit.bitwarden.data.platform.manager.log.SettingsLogManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Provides what bug reports need.
 */
@Module
@InstallIn(SingletonComponent::class)
object BugReportModule {

    @Provides
    @Singleton
    fun provideBugReportManager(
        @ApplicationContext context: Context,
        buildInfoManager: BuildInfoManager,
        dispatcherManager: DispatcherManager,
        serverConfigRepository: ServerConfigRepository,
        settingsLogManager: SettingsLogManager,
        toastManager: ToastManager,
    ): BugReportManager = BugReportManagerImpl(
        context = context,
        log = BytewardLog,
        files = { BytewardLog.files },
        buildInfoManager = buildInfoManager,
        dispatcherManager = dispatcherManager,
        serverConfigRepository = serverConfigRepository,
        settingsLogManager = settingsLogManager,
        toastManager = toastManager,
    )
}
