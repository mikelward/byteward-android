package com.x8bit.bitwarden.data.platform.manager.ciphermatching

import com.bitwarden.core.data.manager.model.FlagKey
import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.LoginUriView
import com.bitwarden.vault.UriMatchType
import com.x8bit.bitwarden.data.autofill.util.login
import com.x8bit.bitwarden.data.platform.manager.FeatureFlagManager
import com.x8bit.bitwarden.data.platform.manager.ResourceCacheManager
import com.x8bit.bitwarden.data.platform.manager.applink.AppWebsiteManager
import com.x8bit.bitwarden.data.platform.repository.SettingsRepository
import com.x8bit.bitwarden.data.platform.util.firstWithTimeoutOrNull
import com.x8bit.bitwarden.data.platform.util.getDomainOrNull
import com.x8bit.bitwarden.data.platform.util.getHostOrNull
import com.x8bit.bitwarden.data.platform.util.getHostWithPortOrNull
import com.x8bit.bitwarden.data.platform.util.getWebHostFromAndroidUriOrNull
import com.x8bit.bitwarden.data.platform.util.hasPort
import com.x8bit.bitwarden.data.platform.util.isAndroidApp
import com.x8bit.bitwarden.data.platform.util.isDesktopAppUri
import com.x8bit.bitwarden.data.platform.util.regexOrNull
import com.x8bit.bitwarden.data.platform.util.toAndroidAppPackageNameOrNull
import com.x8bit.bitwarden.data.vault.repository.VaultRepository
import com.x8bit.bitwarden.data.vault.repository.model.DomainsData
import com.x8bit.bitwarden.ui.platform.feature.settings.autofill.util.toSdkUriMatchType
import kotlinx.coroutines.flow.mapNotNull

/**
 * The duration, in milliseconds, we should wait while retrieving domain data before we proceed.
 */
private const val GET_DOMAINS_TIMEOUT_MS: Long = 1_000L

/**
 * The default [CipherMatchingManager] implementation. This class is responsible for matching
 * ciphers based on special criteria.
 */
internal class CipherMatchingManagerImpl(
    private val resourceCacheManager: ResourceCacheManager,
    private val settingsRepository: SettingsRepository,
    private val vaultRepository: VaultRepository,
    private val featureFlagManager: FeatureFlagManager,
    private val appWebsiteManager: AppWebsiteManager,
) : CipherMatchingManager {
    override suspend fun filterCiphersForMatches(
        cipherListViews: List<CipherListView>,
        matchUri: String,
    ): List<CipherListView> =
        findMatches(cipherListViews = cipherListViews, matchUri = matchUri).map { it.first }

    override suspend fun getUnverifiedMatchIds(
        cipherListViews: List<CipherListView>,
        matchUri: String,
    ): Set<String> =
        // Only apps are ever matched by a guess, so skip the work for websites.
        if (matchUri.isAndroidApp()) {
            findMatches(cipherListViews = cipherListViews, matchUri = matchUri)
                .filter { (_, result) -> result == MatchResult.UNVERIFIED }
                .mapNotNull { (cipherListView, _) -> cipherListView.id }
                .toSet()
        } else {
            emptySet()
        }

    /**
     * Returns the [cipherListViews] that match [matchUri] with the quality of each match, best
     * matches first.
     */
    private suspend fun findMatches(
        cipherListViews: List<CipherListView>,
        matchUri: String,
    ): List<Pair<CipherListView, MatchResult>> {
        val equivalentDomainsData = vaultRepository
            .domainsStateFlow
            .mapNotNull { it.data }
            .firstWithTimeoutOrNull(timeMillis = GET_DOMAINS_TIMEOUT_MS)
            ?: return emptyList()

        val isAndroidApp = matchUri.isAndroidApp()
        val defaultUriMatchType = settingsRepository.defaultUriMatchType.toSdkUriMatchType()
        val domain = matchUri
            .getDomainOrNull(resourceCacheManager = resourceCacheManager)
            ?.lowercase()

        // Retrieve domains that are considered equivalent to the specified matchUri for cipher
        // comparison. If a cipher doesn't have a URI matching the matchUri, but matches a domain in
        // matchingDomains, it's considered a match.
        val matchingDomains = getMatchingDomains(
            domainsData = equivalentDomainsData,
            isAndroidApp = isAndroidApp,
            matchDomain = domain,
            matchUri = matchUri,
            appWebsiteDomains = getAppWebsiteDomains(matchUri = matchUri),
        )

        val isDesktopAutoTypeEnabled = featureFlagManager.getFeatureFlag(
            key = FlagKey.DesktopAutoType,
        )
        return cipherListViews
            .map { cipherListView ->
                cipherListView to checkForCipherMatch(
                    resourceCacheManager = resourceCacheManager,
                    cipherListView = cipherListView,
                    defaultUriMatchType = defaultUriMatchType,
                    isAndroidApp = isAndroidApp,
                    matchUri = matchUri,
                    matchingDomains = matchingDomains,
                    isDesktopAutoTypeEnabled = isDesktopAutoTypeEnabled,
                )
            }
            .filter { (_, result) -> result != MatchResult.NONE }
            // The sort is stable, so equally good matches keep their order.
            .sortedBy { (_, result) -> result }
    }

    /**
     * Returns the domains of the websites that Android has verified belong to the app that
     * [matchUri] represents, or an empty set if it doesn't represent an app.
     */
    private fun getAppWebsiteDomains(matchUri: String): Set<String> =
        matchUri
            .toAndroidAppPackageNameOrNull()
            ?.let { appWebsiteManager.getVerifiedHosts(packageName = it) }
            .orEmpty()
            .mapNotNull { host ->
                host.getDomainOrNull(resourceCacheManager = resourceCacheManager)?.lowercase()
            }
            .toSet()
}

/**
 * Returns a list of domains that match the specified domain. If the domain is contained within
 * the [DomainsData], this will return all matching domains. Otherwise, it will return
 * [matchDomain] or [matchUri] depending on [isAndroidApp].
 *
 * The [appWebsiteDomains], and any domains equivalent to them, are verified matches. Domains that
 * are only suggested by the app's package name are unverified matches.
 */
private fun getMatchingDomains(
    domainsData: DomainsData,
    isAndroidApp: Boolean,
    matchDomain: String?,
    matchUri: String,
    appWebsiteDomains: Set<String>,
): MatchingDomains {
    val androidAppWebHost = matchUri.getWebHostFromAndroidUriOrNull()
    val equivalentDomainsList = domainsData
        .equivalentDomains
        .plus(
            elements = domainsData
                .globalEquivalentDomains
                .map { it.domains },
        )

    val exactMatchDomains = mutableListOf<String>()
    val verifiedMatchDomains = appWebsiteDomains.toMutableList()
    val unverifiedMatchDomains = mutableListOf<String>()
    equivalentDomainsList
        .forEach { equivalentDomains ->
            when {
                isAndroidApp && equivalentDomains.contains(matchUri) -> {
                    exactMatchDomains.addAll(equivalentDomains)
                }

                isAndroidApp && equivalentDomains.any { it in appWebsiteDomains } -> {
                    verifiedMatchDomains.addAll(equivalentDomains)
                }

                isAndroidApp && equivalentDomains.contains(androidAppWebHost) -> {
                    unverifiedMatchDomains.addAll(equivalentDomains)
                }

                !isAndroidApp && equivalentDomains.contains(matchDomain) -> {
                    exactMatchDomains.addAll(equivalentDomains)
                }
            }
        }

    // If there are no equivalent domains, add a version of the original URI to the list.
    when {
        exactMatchDomains.isEmpty() && isAndroidApp -> exactMatchDomains.add(matchUri)
        exactMatchDomains.isEmpty() && matchDomain != null -> exactMatchDomains.add(matchDomain)
    }

    return MatchingDomains(
        exactMatches = exactMatchDomains,
        verifiedMatches = verifiedMatchDomains,
        unverifiedMatches = unverifiedMatchDomains,
    )
}

/**
 * Check to see if [cipherListView] matches [matchUri] in some way. The returned [MatchResult] will
 * provide details on the match quality.
 *
 * @param cipherListView The cipher to be judged for a match.
 * @param resourceCacheManager The [ResourceCacheManager] for fetching cached resources.
 * @param defaultUriMatchType The global default [UriMatchType].
 * @param isAndroidApp Whether the [matchUri] belongs to an Android app.
 * @param matchingDomains The set of domains that match the domain of [matchUri].
 * @param matchUri The uri that this cipher is being matched to.
 * @param isDesktopAutoTypeEnabled Indicates that Desktop AutoType is enabled.
 */
@Suppress("LongParameterList")
private fun checkForCipherMatch(
    resourceCacheManager: ResourceCacheManager,
    cipherListView: CipherListView,
    defaultUriMatchType: UriMatchType,
    isAndroidApp: Boolean,
    matchingDomains: MatchingDomains,
    matchUri: String,
    isDesktopAutoTypeEnabled: Boolean,
): MatchResult {
    val matchResults = cipherListView
        .login
        ?.uris
        ?.map { loginUriView ->
            loginUriView.checkForMatch(
                resourceCacheManager = resourceCacheManager,
                defaultUriMatchType = defaultUriMatchType,
                isAndroidApp = isAndroidApp,
                matchingDomains = matchingDomains,
                matchUri = matchUri,
                isDesktopAutoTypeEnabled = isDesktopAutoTypeEnabled,
            )
        }

    return matchResults?.minOrNull() ?: MatchResult.NONE
}

/**
 * Check to see how well this [LoginUriView] matches [matchUri].
 *
 * @param resourceCacheManager The [ResourceCacheManager] for fetching cached resources.
 * @param defaultUriMatchType The global default [UriMatchType].
 * @param isAndroidApp Whether the [matchUri] belongs to an Android app.
 * @param matchingDomains The set of domains that match the domain of [matchUri].
 * @param matchUri The uri that this [LoginUriView] is being matched to.
 * @param isDesktopAutoTypeEnabled Indicates that Desktop AutoType is enabled.
 */
@Suppress("CyclomaticComplexMethod", "LongParameterList")
private fun LoginUriView.checkForMatch(
    resourceCacheManager: ResourceCacheManager,
    defaultUriMatchType: UriMatchType,
    isAndroidApp: Boolean,
    matchingDomains: MatchingDomains,
    matchUri: String,
    isDesktopAutoTypeEnabled: Boolean,
): MatchResult {
    val matchType = this.match ?: defaultUriMatchType
    val loginViewUri = this.uri

    // Desktop app URIs (such as Autotype pairings) are only used by the desktop app and must
    // never be used for matching.
    return if (!loginViewUri.isNullOrBlank() &&
        (!loginViewUri.isDesktopAppUri() || !isDesktopAutoTypeEnabled)
    ) {
        when (matchType) {
            UriMatchType.DOMAIN -> {
                checkUriForDomainMatch(
                    resourceCacheManager = resourceCacheManager,
                    isAndroidApp = isAndroidApp,
                    matchingDomains = matchingDomains,
                    uri = loginViewUri,
                )
            }

            UriMatchType.EXACT -> exactIfTrue(loginViewUri == matchUri)

            UriMatchType.HOST -> {
                if (loginViewUri.hasPort() && matchUri.hasPort()) {
                    val loginUriHost = loginViewUri.getHostWithPortOrNull()
                    val matchUriHost = matchUri.getHostWithPortOrNull()
                    exactIfTrue(matchUriHost != null && loginUriHost == matchUriHost)
                } else {
                    val loginUriHost = loginViewUri.getHostOrNull()
                    val matchUriHost = matchUri.getHostOrNull()
                    exactIfTrue(matchUriHost != null && loginUriHost == matchUriHost)
                }
            }

            UriMatchType.NEVER -> MatchResult.NONE

            UriMatchType.REGULAR_EXPRESSION -> {
                regexOrNull(loginViewUri, RegexOption.IGNORE_CASE)
                    ?.let { exactIfTrue(matchUri.matches(it)) }
                    ?: MatchResult.NONE
            }

            UriMatchType.STARTS_WITH -> exactIfTrue(matchUri.startsWith(loginViewUri))
        }
    } else {
        MatchResult.NONE
    }
}

/**
 * Check to see if [uri] matches [matchingDomains] in some way.
 */
private fun checkUriForDomainMatch(
    resourceCacheManager: ResourceCacheManager,
    isAndroidApp: Boolean,
    matchingDomains: MatchingDomains,
    uri: String,
): MatchResult =
    matchingDomains
        .check(domain = uri, isAndroidApp = isAndroidApp)
        .takeUnless { it == MatchResult.NONE }
        ?: matchingDomains.check(
            domain = uri
                .getDomainOrNull(resourceCacheManager = resourceCacheManager)
                ?.lowercase(),
            isAndroidApp = isAndroidApp,
        )

/**
 * Check which kind of match [domain] is.
 */
private fun MatchingDomains.check(
    domain: String?,
    isAndroidApp: Boolean,
): MatchResult = when {
    exactMatches.contains(domain) -> MatchResult.EXACT
    // The other matches come from the app's verified websites or its package name, so they only
    // apply to apps.
    !isAndroidApp -> MatchResult.NONE
    verifiedMatches.contains(domain) -> MatchResult.VERIFIED
    unverifiedMatches.contains(domain) -> MatchResult.UNVERIFIED
    else -> MatchResult.NONE
}

/**
 * Simple function to return [MatchResult.EXACT] if [condition] is true, and
 * [MatchResult.NONE] otherwise.
 */
private fun exactIfTrue(condition: Boolean): MatchResult =
    if (condition) MatchResult.EXACT else MatchResult.NONE

/**
 * A convenience data class for holding domain matches.
 */
private data class MatchingDomains(
    val exactMatches: List<String>,
    val verifiedMatches: List<String>,
    val unverifiedMatches: List<String>,
)

/**
 * A enum to represent the quality of a match, from best to worst.
 */
private enum class MatchResult {
    EXACT,

    /**
     * The website belongs to the app, according to Android's link verification.
     */
    VERIFIED,

    /**
     * The app's package name looks like the website's, but nothing confirms that they are related.
     */
    UNVERIFIED,
    NONE,
}
