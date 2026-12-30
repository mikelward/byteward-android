package com.x8bit.bitwarden.data.platform.manager.ciphermatching

import com.bitwarden.core.data.manager.model.FlagKey
import com.bitwarden.core.data.repository.model.DataState
import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherListViewType
import com.bitwarden.vault.LoginListView
import com.bitwarden.vault.LoginUriView
import com.bitwarden.vault.UriMatchType
import com.x8bit.bitwarden.data.autofill.util.login
import com.x8bit.bitwarden.data.platform.manager.FeatureFlagManager
import com.x8bit.bitwarden.data.platform.manager.ResourceCacheManager
import com.x8bit.bitwarden.data.platform.manager.applink.AppWebsiteManager
import com.x8bit.bitwarden.data.platform.repository.SettingsRepository
import com.x8bit.bitwarden.data.platform.util.getDomainOrNull
import com.x8bit.bitwarden.data.platform.util.getHostOrNull
import com.x8bit.bitwarden.data.platform.util.getHostWithPortOrNull
import com.x8bit.bitwarden.data.platform.util.getWebHostFromAndroidUriOrNull
import com.x8bit.bitwarden.data.platform.util.hasPort
import com.x8bit.bitwarden.data.platform.util.isAndroidApp
import com.x8bit.bitwarden.data.vault.repository.VaultRepository
import com.x8bit.bitwarden.data.vault.repository.model.DomainsData
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CipherMatchingManagerTest {
    private lateinit var cipherMatchingManager: CipherMatchingManager

    // Setup dependencies
    private val resourceCacheManager: ResourceCacheManager = mockk()
    private val settingsRepository: SettingsRepository = mockk {
        every { defaultUriMatchType } returns DEFAULT_URI_MATCH_TYPE
    }
    private val featureFlagManager: FeatureFlagManager = mockk {
        every { getFeatureFlag(key = FlagKey.DesktopAutoType) } returns true
    }
    private val appWebsiteManager: AppWebsiteManager = mockk {
        every { getVerifiedHosts(packageName = any()) } returns emptySet()
    }
    private val mutableDomainsStateFlow = MutableStateFlow<DataState<DomainsData>>(
        value = DataState.Loaded(DOMAINS_DATA),
    )
    private val vaultRepository: VaultRepository = mockk {
        every { domainsStateFlow } returns mutableDomainsStateFlow
    }

    // Setup test ciphers
    private val defaultMatchLoginUriViewOne: LoginUriView = mockk {
        every { match } returns null
        every { uri } returns DEFAULT_LOGIN_VIEW_URI_ONE
    }
    private val defaultMatchLoginUriViewTwo: LoginUriView = mockk {
        every { match } returns null
        every { uri } returns DEFAULT_LOGIN_VIEW_URI_TWO
    }
    private val defaultMatchLoginUriViewThree: LoginUriView = mockk {
        every { match } returns null
        every { uri } returns DEFAULT_LOGIN_VIEW_URI_THREE
    }
    private val defaultMatchLoginUriViewFour: LoginUriView = mockk {
        every { match } returns null
        every { uri } returns DEFAULT_LOGIN_VIEW_URI_FOUR
    }
    private val defaultMatchLoginUriViewFive: LoginUriView = mockk {
        every { match } returns null
        every { uri } returns DEFAULT_LOGIN_VIEW_URI_FIVE
    }
    private val defaultMatchLoginView: LoginListView = mockk {
        every { uris } returns listOf(
            defaultMatchLoginUriViewOne,
            defaultMatchLoginUriViewTwo,
            defaultMatchLoginUriViewThree,
            defaultMatchLoginUriViewFour,
            defaultMatchLoginUriViewFive,
        )
    }
    private val defaultMatchCipher: CipherListView = mockk {
        every { type } returns CipherListViewType.Login(defaultMatchLoginView)
    }
    private val exactMatchLoginUriViewOne: LoginUriView = mockk {
        every { match } returns UriMatchType.EXACT
        every { uri } returns "google.com"
    }
    private val exactMatchLoginUriViewTwo: LoginUriView = mockk {
        every { match } returns UriMatchType.EXACT
        every { uri } returns "notExactMatch.com"
    }
    private val exactMatchLoginView: LoginListView = mockk {
        every { uris } returns listOf(
            exactMatchLoginUriViewOne,
            exactMatchLoginUriViewTwo,
        )
    }
    private val exactMatchCipher: CipherListView = mockk {
        every { type } returns CipherListViewType.Login(exactMatchLoginView)
    }
    private val hostMatchLoginUriViewMatching: LoginUriView = mockk {
        every { match } returns UriMatchType.HOST
        every { uri } returns HOST_LOGIN_VIEW_URI_MATCHING
    }
    private val hostMatchLoginUriViewNotMatching: LoginUriView = mockk {
        every { match } returns UriMatchType.HOST
        every { uri } returns HOST_LOGIN_VIEW_URI_NOT_MATCHING
    }
    private val hostMatchLoginView: LoginListView = mockk {
        every { uris } returns listOf(
            hostMatchLoginUriViewMatching,
            hostMatchLoginUriViewNotMatching,
        )
    }
    private val hostMatchCipher: CipherListView = mockk {
        every { type } returns CipherListViewType.Login(hostMatchLoginView)
    }
    private val hostNoPortMatchLoginUriViewMatching: LoginUriView = mockk {
        every { match } returns UriMatchType.HOST
        every { uri } returns HOST_NO_PORT_LOGIN_VIEW_URI_MATCHING
    }
    private val hostNoPortMatchLoginUriViewNotMatching: LoginUriView = mockk {
        every { match } returns UriMatchType.HOST
        every { uri } returns HOST_NO_PORT_LOGIN_VIEW_URI_NOT_MATCHING
    }
    private val hostNoPortMatchLoginView: LoginListView = mockk {
        every { uris } returns listOf(
            hostNoPortMatchLoginUriViewMatching,
            hostNoPortMatchLoginUriViewNotMatching,
        )
    }
    private val hostNoPortMatchCipher: CipherListView = mockk {
        every { type } returns CipherListViewType.Login(hostNoPortMatchLoginView)
    }
    private val neverMatchLoginUriView: LoginUriView = mockk {
        every { match } returns UriMatchType.NEVER
        every { uri } returns "google.com"
    }
    private val neverMatchLoginView: LoginListView = mockk {
        every { uris } returns listOf(neverMatchLoginUriView)
    }
    private val neverMatchCipher: CipherListView = mockk {
        every { type } returns CipherListViewType.Login(neverMatchLoginView)
    }
    private val regexMatchLoginUriViewMatching: LoginUriView = mockk {
        every { match } returns UriMatchType.REGULAR_EXPRESSION
        every { uri } returns ".*"
    }
    private val regexMatchLoginUriViewNotMatching: LoginUriView = mockk {
        every { match } returns UriMatchType.REGULAR_EXPRESSION
        every { uri } returns "$^"
    }
    private val regexMatchLoginView: LoginListView = mockk {
        every { uris } returns listOf(
            regexMatchLoginUriViewMatching,
            regexMatchLoginUriViewNotMatching,
        )
    }
    private val regexMatchCipher: CipherListView = mockk {
        every { type } returns CipherListViewType.Login(regexMatchLoginView)
    }
    private val startsWithMatchLoginUriViewMatching: LoginUriView = mockk {
        every { match } returns UriMatchType.STARTS_WITH
        every { uri } returns "g"
    }
    private val startsWithMatchLoginUriViewNotMatching: LoginUriView = mockk {
        every { match } returns UriMatchType.REGULAR_EXPRESSION
        every { uri } returns "!!!!!!"
    }
    private val startsWithMatchLoginView: LoginListView = mockk {
        every { uris } returns listOf(
            startsWithMatchLoginUriViewMatching,
            startsWithMatchLoginUriViewNotMatching,
        )
    }
    private val startsWithMatchCipher: CipherListView = mockk {
        every { type } returns CipherListViewType.Login(startsWithMatchLoginView)
    }
    private val ciphers: List<CipherListView> = listOf(
        defaultMatchCipher,
        exactMatchCipher,
        hostMatchCipher,
        hostNoPortMatchCipher,
        neverMatchCipher,
        regexMatchCipher,
        startsWithMatchCipher,
    )

    @BeforeEach
    fun setup() {
        mockkStatic(
            String::isAndroidApp,
            String::getDomainOrNull,
            String::getWebHostFromAndroidUriOrNull,
        )
        cipherMatchingManager = CipherMatchingManagerImpl(
            resourceCacheManager = resourceCacheManager,
            settingsRepository = settingsRepository,
            vaultRepository = vaultRepository,
            featureFlagManager = featureFlagManager,
            appWebsiteManager = appWebsiteManager,
        )
    }

    @AfterEach
    fun teardown() {
        unmockkStatic(
            String::isAndroidApp,
            String::getDomainOrNull,
            String::getWebHostFromAndroidUriOrNull,
        )
    }

    @Test
    fun `filterCiphersForMatches should return an empty list when retrieving domains times out`() =
        runTest {
            // Setup
            val uri = "google.com"
            mutableDomainsStateFlow.value = DataState.Loading

            // Test
            val actual = async {
                cipherMatchingManager.filterCiphersForMatches(
                    cipherListViews = ciphers,
                    matchUri = uri,
                )
            }

            testScheduler.runCurrent()
            assertFalse(actual.isCompleted)
            testScheduler.advanceTimeBy(delayTimeMillis = 1_000L)
            testScheduler.runCurrent()

            // Verify
            assertTrue(actual.isCompleted)
            assertEquals(emptyList<CipherListView>(), actual.await())
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should perform cipher matching when is android app and matching URI`() =
        runTest {
            // Setup
            val uri = "google.com"
            val expected = listOf(
                defaultMatchCipher,
                exactMatchCipher,
                hostMatchCipher,
                hostNoPortMatchCipher,
                regexMatchCipher,
                startsWithMatchCipher,
            )
            setupMocksForMatchingCiphers(
                isAndroidApp = true,
                uri = uri,
            )

            // Test
            val actual = cipherMatchingManager.filterCiphersForMatches(
                cipherListViews = ciphers,
                matchUri = uri,
            )

            // Verify
            assertEquals(expected, actual)
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should perform cipher matching when is android app and difficult to match URI`() =
        runTest {
            // Setup
            val uri = "difficultToMatch.com"
            // The default cipher only has a fuzzy match
            // and therefore is at the end of the list.
            val expected = listOf(
                hostMatchCipher,
                hostNoPortMatchCipher,
                regexMatchCipher,
                defaultMatchCipher,
            )
            setupMocksForMatchingCiphers(
                isAndroidApp = true,
                uri = uri,
            )

            // Test
            val actual = cipherMatchingManager.filterCiphersForMatches(
                cipherListViews = ciphers,
                matchUri = uri,
            )

            // Verify
            assertEquals(expected, actual)
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should perform cipher matching when not android app and matching URI`() =
        runTest {
            // Setup
            val uri = "google.com"
            val expected = listOf(
                defaultMatchCipher,
                exactMatchCipher,
                hostMatchCipher,
                hostNoPortMatchCipher,
                regexMatchCipher,
                startsWithMatchCipher,
            )
            setupMocksForMatchingCiphers(
                isAndroidApp = false,
                uri = uri,
            )

            // Test
            val actual = cipherMatchingManager.filterCiphersForMatches(
                cipherListViews = ciphers,
                matchUri = uri,
            )

            // Verify
            assertEquals(expected, actual)
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should perform cipher matching when not android app and difficult to match URI`() =
        runTest {
            // Setup
            val uri = "difficultToMatch.com"
            val expected = listOf(
                hostMatchCipher,
                hostNoPortMatchCipher,
                regexMatchCipher,
            )
            setupMocksForMatchingCiphers(
                isAndroidApp = false,
                uri = uri,
            )

            // Test
            val actual = cipherMatchingManager.filterCiphersForMatches(
                cipherListViews = ciphers,
                matchUri = uri,
            )

            // Verify
            assertEquals(expected, actual)
        }

    @Test
    fun `filterCiphersForMatches should skip ciphers without login details`() =
        runTest {
            // Setup
            val uri = "noMatches.com"
            val ciphers = listOf<CipherListView>(
                mockk {
                    every { login } returns null
                },
            )
            with(uri) {
                every { isAndroidApp() } returns false
                every { getDomainOrNull(resourceCacheManager = resourceCacheManager) } returns this
                every { getWebHostFromAndroidUriOrNull() } returns null
            }

            // Test
            val actual = cipherMatchingManager.filterCiphersForMatches(
                cipherListViews = ciphers,
                matchUri = uri,
            )

            // Verify
            assertEquals(emptyList<CipherListView>(), actual)
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should not match desktop app URIs when DesktopAutoType is enabled`() =
        runTest {
            // Setup
            val uri = "desktopapp://autotype?version=1.0.0"
            val exactDesktopAppCipher = createLoginCipherListView(
                match = UriMatchType.EXACT,
                uri = uri,
            )
            val regexDesktopAppCipher = createLoginCipherListView(
                match = UriMatchType.REGULAR_EXPRESSION,
                uri = "desktopapp://.*",
            )
            val regexWebsiteCipher = createLoginCipherListView(
                match = UriMatchType.REGULAR_EXPRESSION,
                uri = ".*",
            )
            with(uri) {
                every { isAndroidApp() } returns false
                every { getDomainOrNull(resourceCacheManager = resourceCacheManager) } returns null
                every { getWebHostFromAndroidUriOrNull() } returns null
            }

            // Test
            val actual = cipherMatchingManager.filterCiphersForMatches(
                cipherListViews = listOf(
                    exactDesktopAppCipher,
                    regexDesktopAppCipher,
                    regexWebsiteCipher,
                ),
                matchUri = uri,
            )

            // Verify
            assertEquals(listOf(regexWebsiteCipher), actual)
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should match desktop app URIs like any other URI when DesktopAutoType is disabled`() =
        runTest {
            // Setup
            every { featureFlagManager.getFeatureFlag(key = FlagKey.DesktopAutoType) } returns false
            val uri = "desktopapp://autotype?version=1.0.0"
            val exactDesktopAppCipher = createLoginCipherListView(
                match = UriMatchType.EXACT,
                uri = uri,
            )
            val regexDesktopAppCipher = createLoginCipherListView(
                match = UriMatchType.REGULAR_EXPRESSION,
                uri = "DesktopApp://.*",
            )
            val regexWebsiteCipher = createLoginCipherListView(
                match = UriMatchType.REGULAR_EXPRESSION,
                uri = ".*",
            )
            with(uri) {
                every { isAndroidApp() } returns false
                every { getDomainOrNull(resourceCacheManager = resourceCacheManager) } returns null
                every { getWebHostFromAndroidUriOrNull() } returns null
            }

            // Test
            val actual = cipherMatchingManager.filterCiphersForMatches(
                cipherListViews = listOf(
                    exactDesktopAppCipher,
                    regexDesktopAppCipher,
                    regexWebsiteCipher,
                ),
                matchUri = uri,
            )

            // Verify
            assertEquals(
                listOf(exactDesktopAppCipher, regexDesktopAppCipher, regexWebsiteCipher),
                actual,
            )
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should match an app to logins for its verified websites after logins for the app`() =
        runTest {
            setupMocksForVerifiedWebsite()
            val websiteCipher = createLoginCipherListView(
                match = UriMatchType.DOMAIN,
                uri = "https://login.example.org",
            )
            val otherWebsiteCipher = createLoginCipherListView(
                match = UriMatchType.DOMAIN,
                uri = "https://unrelated.example",
            )
            val neverCipher = createLoginCipherListView(
                match = UriMatchType.NEVER,
                uri = "https://login.example.org",
            )
            val appCipher = createLoginCipherListView(
                match = UriMatchType.DOMAIN,
                uri = SHOP_APP_URI,
            )

            assertEquals(
                listOf(appCipher, websiteCipher),
                cipherMatchingManager.filterCiphersForMatches(
                    cipherListViews = listOf(
                        websiteCipher,
                        otherWebsiteCipher,
                        neverCipher,
                        appCipher,
                    ),
                    matchUri = SHOP_APP_URI,
                ),
            )
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should match an app to logins equivalent to its verified websites`() =
        runTest {
            setupMocksForVerifiedWebsite()
            mutableDomainsStateFlow.value = DataState.Loaded(
                DomainsData(
                    equivalentDomains = listOf(listOf("example.org", "unrelated.example")),
                    globalEquivalentDomains = emptyList(),
                ),
            )
            val equivalentCipher = createLoginCipherListView(
                match = UriMatchType.DOMAIN,
                uri = "https://unrelated.example",
            )

            assertEquals(
                listOf(equivalentCipher),
                cipherMatchingManager.filterCiphersForMatches(
                    cipherListViews = listOf(equivalentCipher),
                    matchUri = SHOP_APP_URI,
                ),
            )
        }

    @Suppress("MaxLineLength")
    @Test
    fun `filterCiphersForMatches should not match an app to a website that is not verified`() =
        runTest {
            setupMocksForVerifiedWebsite()
            every { appWebsiteManager.getVerifiedHosts(packageName = any()) } returns emptySet()
            val websiteCipher = createLoginCipherListView(
                match = UriMatchType.DOMAIN,
                uri = "https://login.example.org",
            )

            assertEquals(
                emptyList<CipherListView>(),
                cipherMatchingManager.filterCiphersForMatches(
                    cipherListViews = listOf(websiteCipher),
                    matchUri = SHOP_APP_URI,
                ),
            )
        }

    @Suppress("MaxLineLength")
    @Test
    fun `getUnverifiedMatchIds should return only logins matched by the app's package name`() =
        runTest {
            setupMocksForVerifiedWebsite()
            mutableDomainsStateFlow.value = DataState.Loaded(
                DomainsData(
                    // The first of these is guessed from the package name.
                    equivalentDomains = listOf(listOf("fakeshop.com", "unrelated.example")),
                    globalEquivalentDomains = emptyList(),
                ),
            )
            val guessedCipher = createLoginCipherListView(
                match = UriMatchType.DOMAIN,
                uri = "https://unrelated.example",
                id = "guessed",
            )
            val verifiedCipher = createLoginCipherListView(
                match = UriMatchType.DOMAIN,
                uri = "https://login.example.org",
                id = "verified",
            )
            val appCipher = createLoginCipherListView(
                match = UriMatchType.DOMAIN,
                uri = SHOP_APP_URI,
                id = "app",
            )
            val ciphers = listOf(guessedCipher, verifiedCipher, appCipher)

            assertEquals(
                listOf(appCipher, verifiedCipher, guessedCipher),
                cipherMatchingManager.filterCiphersForMatches(
                    cipherListViews = ciphers,
                    matchUri = SHOP_APP_URI,
                ),
            )
            assertEquals(
                setOf("guessed"),
                cipherMatchingManager.getUnverifiedMatchIds(
                    cipherListViews = ciphers,
                    matchUri = SHOP_APP_URI,
                ),
            )
        }

    @Suppress("MaxLineLength")
    @Test
    fun `getUnverifiedMatchIds should return nothing when the guessed website is verified`() =
        runTest {
            setupMocksForVerifiedWebsite()
            val cipher = createLoginCipherListView(UriMatchType.DOMAIN, "https://unrelated.example")
            mutableDomainsStateFlow.value = DataState.Loaded(
                DomainsData(
                    equivalentDomains = listOf(listOf("fakeshop.com", "unrelated.example", "example.org")),
                    globalEquivalentDomains = emptyList(),
                ),
            )

            assertEquals(
                emptySet<String>(),
                cipherMatchingManager.getUnverifiedMatchIds(
                    cipherListViews = listOf(cipher),
                    matchUri = SHOP_APP_URI,
                ),
            )
        }

    @Test
    fun `getUnverifiedMatchIds should return nothing for a website`() = runTest {
        assertEquals(
            emptySet<String>(),
            cipherMatchingManager.getUnverifiedMatchIds(
                cipherListViews = ciphers,
                matchUri = "https://example.org",
            ),
        )
    }

    /**
     * Setup an app that Android has verified belongs to www.example.org.
     */
    private fun setupMocksForVerifiedWebsite() {
        every {
            appWebsiteManager.getVerifiedHosts(packageName = "com.fakeshop.android")
        } returns setOf("www.example.org")
        mapOf(
            SHOP_APP_URI to null,
            "www.example.org" to "example.org",
            "https://login.example.org" to "example.org",
            "https://unrelated.example" to "unrelated.example",
        )
            .forEach { (uri, domain) ->
                every {
                    uri.getDomainOrNull(resourceCacheManager = resourceCacheManager)
                } returns domain
            }
    }

    private fun createLoginCipherListView(
        match: UriMatchType,
        uri: String,
        id: String = "cipherId",
    ): CipherListView {
        val loginUriView: LoginUriView = mockk {
            every { this@mockk.match } returns match
            every { this@mockk.uri } returns uri
        }
        val loginListView: LoginListView = mockk {
            every { uris } returns listOf(loginUriView)
        }
        return mockk {
            every { this@mockk.id } returns id
            every { type } returns CipherListViewType.Login(loginListView)
        }
    }

    /**
     * Setup mocks for matching the massive list of [ciphers].
     */
    private fun setupMocksForMatchingCiphers(
        isAndroidApp: Boolean,
        uri: String,
        hasPort: Boolean = true,
    ) {
        with(uri) {
            every { isAndroidApp() } returns isAndroidApp
            every {
                getDomainOrNull(resourceCacheManager = resourceCacheManager)
            } returns this.takeIf { isAndroidApp }
            every { hasPort() } returns hasPort
            every { getHostOrNull() } returns HOST
            every { getHostWithPortOrNull() } returns HOST_WITH_PORT
            every {
                getWebHostFromAndroidUriOrNull()
            } returns ANDROID_APP_WEB_URL.takeIf { isAndroidApp }
        }
        every {
            DEFAULT_LOGIN_VIEW_URI_ONE.getDomainOrNull(resourceCacheManager = resourceCacheManager)
        } returns DEFAULT_LOGIN_VIEW_URI_ONE
        every {
            DEFAULT_LOGIN_VIEW_URI_TWO.getDomainOrNull(resourceCacheManager = resourceCacheManager)
        } returns null
        every {
            DEFAULT_LOGIN_VIEW_URI_THREE.getDomainOrNull(
                resourceCacheManager = resourceCacheManager,
            )
        } returns uri
        every {
            DEFAULT_LOGIN_VIEW_URI_FOUR.getDomainOrNull(resourceCacheManager = resourceCacheManager)
        } returns "bitwarden.com"
        every {
            DEFAULT_LOGIN_VIEW_URI_FIVE.getDomainOrNull(resourceCacheManager = resourceCacheManager)
        } returns null

        every { HOST_LOGIN_VIEW_URI_MATCHING.hasPort() } returns true
        every { HOST_LOGIN_VIEW_URI_MATCHING.getHostWithPortOrNull() } returns HOST_WITH_PORT
        every { HOST_LOGIN_VIEW_URI_NOT_MATCHING.hasPort() } returns true
        every { HOST_LOGIN_VIEW_URI_NOT_MATCHING.getHostWithPortOrNull() } returns null

        every { HOST_NO_PORT_LOGIN_VIEW_URI_MATCHING.hasPort() } returns false
        every { HOST_NO_PORT_LOGIN_VIEW_URI_MATCHING.getHostOrNull() } returns HOST
        every { HOST_NO_PORT_LOGIN_VIEW_URI_NOT_MATCHING.hasPort() } returns false
        every { HOST_NO_PORT_LOGIN_VIEW_URI_NOT_MATCHING.getHostOrNull() } returns null
    }
}

private const val SHOP_APP_URI = "androidapp://com.fakeshop.android"
private const val ANDROID_APP_WEB_URL = "ANDROID_APP_WEB_URL"
private val DEFAULT_URI_MATCH_TYPE =
    com.x8bit.bitwarden.data.platform.repository.model.UriMatchType.DOMAIN
private val EQUIVALENT_DOMAINS = listOf(
    "google.com",
    "google.co.uk",
)
private val GLOBAL_EQUIVALENT_DOMAINS_DATA = listOf(
    "bitwarden.com",
    "bitwarden.co.uk",
    ANDROID_APP_WEB_URL,
)
private val GLOBAL_EQUIVALENT_DOMAINS = DomainsData.GlobalEquivalentDomain(
    isExcluded = false,
    domains = GLOBAL_EQUIVALENT_DOMAINS_DATA,
    type = 0,
)
private val DOMAINS_DATA = DomainsData(
    equivalentDomains = listOf(EQUIVALENT_DOMAINS),
    globalEquivalentDomains = listOf(GLOBAL_EQUIVALENT_DOMAINS),
)

// Setup state for default ciphers
private const val DEFAULT_LOGIN_VIEW_URI_ONE: String = "google.com"
private const val DEFAULT_LOGIN_VIEW_URI_TWO: String = ANDROID_APP_WEB_URL
private const val DEFAULT_LOGIN_VIEW_URI_THREE: String = "DEFAULT_LOGIN_VIEW_URI_THREE"
private const val DEFAULT_LOGIN_VIEW_URI_FOUR: String = "DEFAULT_LOGIN_VIEW_URI_FOUR"
private const val DEFAULT_LOGIN_VIEW_URI_FIVE: String = "DEFAULT_LOGIN_VIEW_URI_FIVE"

// Setup state for host ciphers
private const val HOST_LOGIN_VIEW_URI_MATCHING: String = "DEFAULT_LOGIN_VIEW_URI_MATCHING"
private const val HOST_LOGIN_VIEW_URI_NOT_MATCHING: String = "DEFAULT_LOGIN_VIEW_URI_NOT_MATCHING"
private const val HOST_NO_PORT_LOGIN_VIEW_URI_MATCHING: String =
    "HOST_NO_PORT_LOGIN_VIEW_URI_MATCHING"
private const val HOST_NO_PORT_LOGIN_VIEW_URI_NOT_MATCHING: String =
    "HOST_NO_PORT_LOGIN_VIEW_URI_NOT_MATCHING"
private const val HOST_WITH_PORT: String = "HOST_WITH_PORT"
private const val HOST: String = "HOST"
