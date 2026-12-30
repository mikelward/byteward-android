package com.x8bit.bitwarden.data.platform.manager.applink

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.Build
import com.bitwarden.core.util.isBuildVersionAtLeast
import com.x8bit.bitwarden.data.platform.manager.ResourceCacheManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class AppWebsiteManagerTest {
    private val domainVerificationManager: DomainVerificationManager = mockk()
    private val context: Context = mockk {
        every {
            getSystemService(DomainVerificationManager::class.java)
        } returns domainVerificationManager
    }

    private val resourceCacheManager: ResourceCacheManager = mockk {
        every { domainExceptionSuffixes } returns emptyList()
        every { domainNormalSuffixes } returns listOf("com", "org", "example", "uk", "co.uk")
        every { domainWildCardSuffixes } returns emptyList()
    }

    private val appWebsiteManager: AppWebsiteManager = AppWebsiteManagerImpl(
        context = context,
        resourceCacheManager = resourceCacheManager,
    )

    @BeforeEach
    fun setup() {
        mockkStatic(::isBuildVersionAtLeast)
        every { isBuildVersionAtLeast(Build.VERSION_CODES.S) } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(::isBuildVersionAtLeast)
    }

    @Test
    fun `getVerifiedHosts should return only the hosts that Android verified`() {
        val userState: DomainVerificationUserState = mockk {
            every { hostToStateMap } returns mapOf(
                "www.example.com" to DomainVerificationUserState.DOMAIN_STATE_VERIFIED,
                "selected.example" to DomainVerificationUserState.DOMAIN_STATE_SELECTED,
                "unverified.example" to DomainVerificationUserState.DOMAIN_STATE_NONE,
            )
        }
        every {
            domainVerificationManager.getDomainVerificationUserState(PACKAGE_NAME)
        } returns userState

        assertEquals(
            setOf("www.example.com"),
            appWebsiteManager.getVerifiedHosts(packageName = PACKAGE_NAME),
        )
    }

    @Test
    fun `getVerifiedHosts should return the parent host for a verified wildcard`() {
        val userState: DomainVerificationUserState = mockk {
            every { hostToStateMap } returns mapOf(
                "*.example.com" to DomainVerificationUserState.DOMAIN_STATE_VERIFIED,
            )
        }
        every {
            domainVerificationManager.getDomainVerificationUserState(PACKAGE_NAME)
        } returns userState

        assertEquals(
            setOf("example.com"),
            appWebsiteManager.getVerifiedHosts(packageName = PACKAGE_NAME),
        )
    }

    @Test
    fun `getVerifiedHosts should return nothing when the app declares no websites`() {
        every {
            domainVerificationManager.getDomainVerificationUserState(PACKAGE_NAME)
        } returns null

        assertEquals(
            emptySet<String>(),
            appWebsiteManager.getVerifiedHosts(packageName = PACKAGE_NAME),
        )
    }

    @Test
    fun `getVerifiedHosts should return nothing when the app cannot be found`() {
        every {
            domainVerificationManager.getDomainVerificationUserState(PACKAGE_NAME)
        } throws PackageManager.NameNotFoundException()

        assertEquals(
            emptySet<String>(),
            appWebsiteManager.getVerifiedHosts(packageName = PACKAGE_NAME),
        )
    }

    @Test
    fun `getVerifiedHosts should return nothing on Android 11 and older`() {
        every { isBuildVersionAtLeast(Build.VERSION_CODES.S) } returns false

        assertEquals(
            emptySet<String>(),
            appWebsiteManager.getVerifiedHosts(packageName = PACKAGE_NAME),
        )
        verify(exactly = 0) {
            domainVerificationManager.getDomainVerificationUserState(any())
        }
    }

    @Test
    fun `getLoginWebsites should return only the app's own website when Android verified it`() {
        setupVerifiedHosts("links.shared.example", "www.example.org")

        assertEquals(
            listOf(AppLoginWebsite(uri = "https://example.org", isExactHostOnly = false)),
            appWebsiteManager.getLoginWebsites(packageName = PACKAGE_NAME),
        )
    }

    @Test
    fun `getLoginWebsites should limit other websites to their exact host`() {
        setupVerifiedHosts("shop.shared.example", "login.other.com")

        assertEquals(
            listOf(
                AppLoginWebsite(uri = "https://login.other.com", isExactHostOnly = true),
                AppLoginWebsite(uri = "https://shop.shared.example", isExactHostOnly = true),
            ),
            appWebsiteManager.getLoginWebsites(packageName = PACKAGE_NAME),
        )
    }

    @Test
    fun `getLoginWebsites should not treat a public suffix as the app's own website`() {
        setupVerifiedHosts("shop.co.uk", packageName = "uk.co.shop")

        assertEquals(
            listOf(AppLoginWebsite(uri = "https://shop.co.uk", isExactHostOnly = true)),
            appWebsiteManager.getLoginWebsites(packageName = "uk.co.shop"),
        )
    }

    @Test
    fun `getLoginWebsites should return at most five websites`() {
        setupVerifiedHosts(*Array(size = 8) { "shop$it.example" })

        assertEquals(5, appWebsiteManager.getLoginWebsites(packageName = PACKAGE_NAME).size)
    }

    @Test
    fun `getLoginWebsites should return nothing when the app has no verified websites`() {
        setupVerifiedHosts()

        assertEquals(
            emptyList<AppLoginWebsite>(),
            appWebsiteManager.getLoginWebsites(packageName = PACKAGE_NAME),
        )
    }

    private fun setupVerifiedHosts(vararg hosts: String, packageName: String = PACKAGE_NAME) {
        val userState: DomainVerificationUserState = mockk {
            every { hostToStateMap } returns hosts.associateWith {
                DomainVerificationUserState.DOMAIN_STATE_VERIFIED
            }
        }
        every {
            domainVerificationManager.getDomainVerificationUserState(packageName)
        } returns userState
    }
}

private const val PACKAGE_NAME = "org.example.shop"
