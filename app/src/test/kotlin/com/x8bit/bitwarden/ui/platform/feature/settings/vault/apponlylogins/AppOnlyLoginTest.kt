package com.x8bit.bitwarden.ui.platform.feature.settings.vault.apponlylogins

import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherListViewType
import com.bitwarden.vault.CipherRepromptType
import com.bitwarden.vault.CipherView
import com.bitwarden.vault.LoginUriView
import com.bitwarden.vault.UriMatchType
import com.x8bit.bitwarden.data.platform.manager.applink.AppLoginWebsite
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginView
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AppOnlyLoginTest {
    @Test
    fun `toAppOnlyLoginOrNull should find the websites of every app`() {
        assertEquals(
            APP_ONLY_LOGIN.copy(
                packageNames = setOf("com.example.app", "com.other.app"),
                websites = listOf(OWN_WEBSITE, OTHER_WEBSITE),
            ),
            listItem(APP_URI, "androidapp://com.other.app").toAppOnlyLoginOrNull {
                if (it == "com.example.app") listOf(OWN_WEBSITE) else listOf(OTHER_WEBSITE)
            },
        )
    }

    @Test
    fun `toAppOnlyLoginOrNull should skip logins with a website or without an app`() {
        listOf(
            listItem(APP_URI, "https://example.com"),
            listItem(APP_URI, "HTTP://example.com"),
            listItem(APP_URI, "example.com"),
            listItem("iosapp://com.example.app"),
            listItem(),
        )
            .forEach { assertNull(it.toAppOnlyLoginOrNull { listOf(OWN_WEBSITE) }) }
    }

    @Test
    fun `toAppOnlyLoginOrNull should skip apps without websites`() {
        assertNull(listItem(APP_URI).toAppOnlyLoginOrNull { emptyList() })
    }

    @Test
    fun `toAppOnlyLoginOrNull should skip items that can't be changed`() {
        val item = listItem(APP_URI)
        listOf(
            item.copy(deletedDate = item.revisionDate),
            item.copy(archivedDate = item.revisionDate),
            item.copy(edit = false),
            item.copy(viewPassword = false),
            item.copy(partial = true),
            item.copy(type = CipherListViewType.SecureNote),
        )
            .forEach { assertNull(it.toAppOnlyLoginOrNull { listOf(OWN_WEBSITE) }) }
    }

    @Test
    fun `withWebsitesOrNull should add the websites and keep everything else`() {
        val cipher = cipher(APP_URI)

        val result = cipher.withWebsitesOrNull(
            appOnlyLogin = APP_ONLY_LOGIN.copy(websites = listOf(OWN_WEBSITE, OTHER_WEBSITE)),
        )

        assertEquals(
            listOf(
                uri(APP_URI),
                uri("https://example.com"),
                uri("https://go.example.link").copy(match = UriMatchType.HOST),
            ),
            result?.login?.uris,
        )
        assertEquals(cipher, result?.copy(login = cipher.login))
        assertEquals(cipher.login, result?.login?.copy(uris = cipher.login?.uris))
    }

    @Test
    fun `withWebsitesOrNull should leave a login that has changed alone`() {
        val cipher = cipher(APP_URI)
        listOf(
            cipher(APP_URI, "https://example.com"),
            cipher("androidapp://com.other.app"),
            cipher(APP_URI, "androidapp://com.other.app"),
            cipher.copy(deletedDate = cipher.revisionDate),
            cipher.copy(archivedDate = cipher.revisionDate),
            cipher.copy(edit = false),
            cipher.copy(viewPassword = false),
            cipher.copy(reprompt = CipherRepromptType.PASSWORD),
        )
            .forEach { assertNull(it.withWebsitesOrNull(appOnlyLogin = APP_ONLY_LOGIN)) }
    }

    @Test
    fun `withWebsitesOrNull should change a login the master password was entered for`() {
        assertNotNull(
            cipher(APP_URI)
                .copy(reprompt = CipherRepromptType.PASSWORD)
                .withWebsitesOrNull(
                    appOnlyLogin = APP_ONLY_LOGIN.copy(needsMasterPassword = true),
                ),
        )
    }

    private fun listItem(vararg uris: String): CipherListView =
        createMockCipherListView(
            number = 1,
            type = CipherListViewType.Login(
                createMockLoginListView(number = 1, uris = uris.map { uri(it) }),
            ),
        )

    private fun cipher(vararg uris: String): CipherView =
        createMockCipherView(
            number = 1,
            login = createMockLoginView(number = 1, uris = uris.map { uri(it) }),
        )

    private fun uri(uri: String): LoginUriView =
        LoginUriView(uri = uri, match = null, uriChecksum = null)
}

private const val APP_URI = "androidapp://com.example.app"
private val OWN_WEBSITE = AppLoginWebsite(uri = "https://example.com", isExactHostOnly = false)
private val OTHER_WEBSITE =
    AppLoginWebsite(uri = "https://go.example.link", isExactHostOnly = true)
private val APP_ONLY_LOGIN = AppOnlyLogin(
    id = "mockId-1",
    name = "mockName-1",
    username = "mockUsername-1",
    packageNames = setOf("com.example.app"),
    websites = listOf(OWN_WEBSITE),
    needsMasterPassword = false,
)
