package com.x8bit.bitwarden.ui.vault.feature.addedit.util

import com.bitwarden.vault.UriMatchType
import com.x8bit.bitwarden.data.platform.manager.applink.AppLoginWebsite
import com.x8bit.bitwarden.data.platform.manager.applink.AppWebsiteManager
import com.x8bit.bitwarden.ui.vault.feature.addedit.VaultAddEditState
import com.x8bit.bitwarden.ui.vault.feature.addedit.model.UriItem
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AppWebsiteExtensionsTest {
    private val appWebsiteManager: AppWebsiteManager = mockk {
        every { getLoginWebsites(packageName = any()) } returns emptyList()
        every { getLoginWebsites(packageName = "com.example.shop") } returns listOf(
            AppLoginWebsite(uri = "https://example.com", isExactHostOnly = false),
            AppLoginWebsite(uri = "https://shop.shared.example", isExactHostOnly = true),
        )
    }

    @Test
    fun `addAppWebsites should add the app's websites after the app`() {
        val content = createLoginContent(uri = "androidapp://com.example.shop")

        val login = content
            .addAppWebsites(appWebsiteManager = appWebsiteManager)
            .type as VaultAddEditState.ViewState.Content.ItemType.Login

        assertEquals(
            listOf(
                "androidapp://com.example.shop" to null,
                "https://example.com" to null,
                "https://shop.shared.example" to UriMatchType.HOST,
            ),
            login.uriList.map { it.uri to it.match },
        )
    }

    @Test
    fun `addAppWebsites should not change a login for a website or an app without websites`() {
        listOf("https://example.com", "androidapp://com.example.other", null).forEach { uri ->
            val content = createLoginContent(uri = uri)

            assertEquals(content, content.addAppWebsites(appWebsiteManager = appWebsiteManager))
        }
    }

    @Test
    fun `addAppWebsites should not change other item types`() {
        val content = VaultAddEditState.ViewState.Content(
            common = VaultAddEditState.ViewState.Content.Common(),
            isIndividualVaultDisabled = false,
            type = VaultAddEditState.ViewState.Content.ItemType.Card(),
        )

        assertEquals(content, content.addAppWebsites(appWebsiteManager = appWebsiteManager))
    }

    private fun createLoginContent(uri: String?): VaultAddEditState.ViewState.Content =
        VaultAddEditState.ViewState.Content(
            common = VaultAddEditState.ViewState.Content.Common(),
            isIndividualVaultDisabled = false,
            type = VaultAddEditState.ViewState.Content.ItemType.Login(
                uriList = persistentListOf(
                    UriItem(
                        id = "id",
                        uri = uri,
                        desktopAppDisplay = null,
                        match = null,
                        checksum = null,
                    ),
                ),
            ),
        )
}
