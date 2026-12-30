package com.x8bit.bitwarden.data.platform.manager.applink

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.Build
import com.bitwarden.core.util.isBuildVersionAtLeast
import timber.log.Timber

/**
 * The default [AppWebsiteManager], which reads the results of Android's own link verification.
 */
internal class AppWebsiteManagerImpl(
    private val context: Context,
) : AppWebsiteManager {
    override fun getVerifiedHosts(packageName: String): Set<String> {
        if (!isBuildVersionAtLeast(Build.VERSION_CODES.S)) return emptySet()
        return try {
            context
                .getSystemService(DomainVerificationManager::class.java)
                ?.getDomainVerificationUserState(packageName)
                ?.hostToStateMap
                ?.filterValues { it == DomainVerificationUserState.DOMAIN_STATE_VERIFIED }
                ?.keys
                .orEmpty()
                // An app can declare "*.example.com", which Android verifies with example.com.
                .map { it.removePrefix("*.") }
                .toSet()
        } catch (_: PackageManager.NameNotFoundException) {
            // The app was removed or is hidden from us, so it has no websites we can trust. The
            // exception is not logged because its message contains the package name.
            Timber.d("App websites skipped: package not visible")
            emptySet()
        }
    }
}
