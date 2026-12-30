package com.x8bit.bitwarden.data.platform.manager.applink

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.Build
import com.bitwarden.core.util.isBuildVersionAtLeast
import com.bitwarden.ui.platform.base.util.toAndroidAppUriString
import com.x8bit.bitwarden.data.platform.manager.ResourceCacheManager
import com.x8bit.bitwarden.data.platform.util.getDomainOrNull
import com.x8bit.bitwarden.data.platform.util.getWebHostFromAndroidUriOrNull
import timber.log.Timber

/**
 * The most websites to save with one login. Some apps have dozens, which would bury the rest of
 * the login.
 */
private const val MAX_LOGIN_WEBSITES: Int = 5

/**
 * The default [AppWebsiteManager], which reads the results of Android's own link verification.
 */
internal class AppWebsiteManagerImpl(
    private val context: Context,
    private val resourceCacheManager: ResourceCacheManager,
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

    override fun getLoginWebsites(packageName: String): List<AppLoginWebsite> {
        val hosts = getVerifiedHosts(packageName = packageName)
        val ownDomain = packageName.toAndroidAppUriString().getWebHostFromAndroidUriOrNull()
        val isOwnDomainVerified = hosts.any {
            it.getDomainOrNull(resourceCacheManager = resourceCacheManager)
                .equals(other = ownDomain, ignoreCase = true)
        }
        return if (ownDomain != null && isOwnDomainVerified) {
            listOf(AppLoginWebsite(uri = "https://$ownDomain", isExactHostOnly = false))
        } else {
            hosts
                .sorted()
                .take(MAX_LOGIN_WEBSITES)
                .map { AppLoginWebsite(uri = "https://$it", isExactHostOnly = true) }
        }
    }
}
