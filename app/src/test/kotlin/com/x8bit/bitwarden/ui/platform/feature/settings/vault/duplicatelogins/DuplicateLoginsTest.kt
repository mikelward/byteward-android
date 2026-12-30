package com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins

import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherListViewType
import com.bitwarden.vault.CipherRepromptType
import com.bitwarden.vault.CipherView
import com.bitwarden.vault.FieldType
import com.bitwarden.vault.FieldView
import com.bitwarden.vault.LoginUriView
import com.bitwarden.vault.UriMatchType
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockAttachmentView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockFieldView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginView
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class DuplicateLoginsTest {

    @Test
    fun `siteKeyOrNull should be the same for addresses on one domain`() {
        assertEquals("example.com", siteKey("https://www.example.com/login"))
        assertEquals("example.com", siteKey("Example.com"))
        assertEquals("example.com", siteKey("http://accounts.example.com:8080"))
    }

    @Test
    fun `siteKeyOrNull should keep the port for IP addresses and local names`() {
        assertEquals("192.168.1.2:8080", siteKey("http://192.168.1.2:8080/admin"))
        assertEquals("localhost:3000", siteKey("http://localhost:3000"))
    }

    @Test
    fun `siteKeyOrNull should be the whole address for apps`() {
        assertEquals("androidapp://com.example.app", siteKey("androidapp://com.example.app"))
    }

    @Test
    fun `siteKeyOrNull should be null for blank addresses and regular expressions`() {
        assertNull(siteKey(" "))
        assertNull(siteKey(null))
        assertNull(siteKey("https://example.com", match = UriMatchType.REGULAR_EXPRESSION))
    }

    @Test
    fun `toDuplicateLoginCandidateOrNull should return a personal login`() {
        val candidate = listLogin().toCandidateOrNull()

        assertEquals("mockUsername-1", candidate?.username)
        assertEquals(setOf("example.com"), candidate?.sites)
    }

    @Test
    fun `toDuplicateLoginCandidateOrNull should leave out logins that must not be merged`() {
        assertNotNull(listLogin().toCandidateOrNull())
        assertNull(listLogin(hasPasskey = true).toCandidateOrNull())
        assertNull(listLogin(organizationId = "organizationId").toCandidateOrNull())
        assertNull(listLogin(isDeleted = true).toCandidateOrNull())
        assertNull(listLogin(isArchived = true).toCandidateOrNull())
        assertNull(listLogin().copy(partial = true).toCandidateOrNull())
        assertNull(listLogin().copy(type = CipherListViewType.SecureNote).toCandidateOrNull())
    }

    @Test
    fun `toDuplicateLoginGroups should group by website and username`() {
        val groups = listOf(
            candidate(id = "1", username = "a@example.com", day = 1),
            candidate(id = "2", username = "A@Example.com", day = 2),
            candidate(id = "3", username = "b@example.com"),
            candidate(id = "4", username = "a@example.com", sites = setOf("example.org")),
        )
            .toDuplicateLoginGroups()

        assertEquals(
            listOf(
                DuplicateLoginGroup(
                    site = "example.com",
                    username = "A@Example.com",
                    loginIds = listOf("2", "1"),
                ),
            ),
            groups,
        )
    }

    @Test
    fun `toDuplicateLoginGroups should group logins linked through another login`() {
        val groups = listOf(
            candidate(id = "1", sites = setOf("example.com"), day = 3),
            candidate(id = "2", sites = setOf("example.org"), day = 2),
            candidate(id = "3", sites = setOf("example.com", "example.org"), day = 1),
        )
            .toDuplicateLoginGroups()

        assertEquals(listOf(listOf("1", "2", "3")), groups.map { it.loginIds })
    }

    @Test
    fun `toDuplicateLoginGroups without usernames should need the same password`() {
        val groups = listOf(
            candidate(id = "1", username = "", password = "one", day = 2),
            candidate(id = "2", username = "", password = "one", day = 1),
            candidate(id = "3", username = "", password = "two"),
            candidate(id = "4", username = "", password = null),
            candidate(id = "5", username = "", password = null),
        )
            .toDuplicateLoginGroups()

        assertEquals(listOf(listOf("1", "2")), groups.map { it.loginIds })
    }

    @Test
    fun `toDuplicateLoginGroups should have at most one login with files`() {
        val groups = listOf(
            candidate(id = "1", hasAttachments = true, day = 1),
            candidate(id = "2", hasAttachments = true, day = 2),
            candidate(id = "3", day = 3),
        )
            .toDuplicateLoginGroups()

        assertEquals(listOf(listOf("3", "2")), groups.map { it.loginIds })
    }

    @Test
    fun `toDuplicateLoginGroups should not group logins linked only through one left out`() {
        val groups = listOf(
            candidate(id = "1", sites = setOf("a.com"), hasAttachments = true, day = 3),
            candidate(
                id = "2",
                sites = setOf("a.com", "b.com"),
                hasAttachments = true,
                day = 2,
            ),
            candidate(id = "3", sites = setOf("b.com"), day = 1),
        )
            .toDuplicateLoginGroups()

        assertEquals(emptyList<DuplicateLoginGroup>(), groups)
    }

    @Test
    fun `toDuplicateLoginGroups should keep every group left when one login is taken out`() {
        val groups = listOf(
            candidate(id = "1", sites = setOf("a.com"), hasAttachments = true, day = 6),
            candidate(id = "2", sites = setOf("a.com"), day = 5),
            candidate(
                id = "3",
                sites = setOf("a.com", "b.com"),
                hasAttachments = true,
                day = 4,
            ),
            candidate(id = "4", sites = setOf("b.com"), day = 3),
            candidate(id = "5", sites = setOf("b.com"), day = 2),
        )
            .toDuplicateLoginGroups()

        assertEquals(
            listOf("a.com" to listOf("1", "2"), "b.com" to listOf("4", "5")),
            groups.map { it.site to it.loginIds },
        )
    }

    @Test
    fun `mergeLogins should not repeat notes that are part of other notes`() {
        val merged = listOf(
            login(number = 1, day = 1).copy(notes = "Two and more"),
            login(number = 2, day = 2).copy(notes = "Two"),
            login(number = 3, day = 3).copy(notes = "Three"),
            login(number = 4, day = 4).copy(notes = "Three\n"),
        )
            .merge(password = PASSWORD, totp = null)

        assertEquals("Three\n\n\nTwo and more", merged.keep.notes)
    }

    @Test
    fun `mergeLogins should combine everything from the logins`() {
        val one = login(number = 1, day = 1).copy(
            favorite = true,
            folderId = "folder",
            notes = "One",
            reprompt = CipherRepromptType.PASSWORD,
        )
        val two = login(number = 2, day = 2).copy(notes = "Two")
        val three = login(number = 3, day = 3).copy(notes = "Two and more")

        val merged = listOf(one, two, three)
            .merge(password = PASSWORD, totp = null)

        assertEquals(listOf("mockId-2", "mockId-1"), merged.extras.map { it.id })
        with(merged.keep) {
            assertEquals("mockId-3", id)
            assertEquals("folder", folderId)
            assertEquals(true, favorite)
            assertEquals(CipherRepromptType.PASSWORD, reprompt)
            assertEquals("Two and more\n\nOne", notes)
            assertEquals(listOf(3, 2, 1).map { createMockFieldView(number = it) }, fields)
            assertEquals(
                listOf("https://3.example.com", "https://2.example.com", "https://1.example.com"),
                login?.uris?.map { it.uri },
            )
        }
    }

    @Test
    fun `mergeLogins should not repeat websites or custom fields`() {
        val login = login(number = 1, day = 1)

        val merged = listOf(login, login.copy(id = "copy"))
            .merge(password = PASSWORD, totp = null)

        assertEquals(login.login?.uris, merged.keep.login?.uris)
        assertEquals(login.fields, merged.keep.fields)
        assertEquals(login.notes, merged.keep.notes)
    }

    @Test
    fun `mergeLogins should keep the login with files`() {
        val withFiles = login(number = 1, day = 1)
            .copy(attachments = listOf(createMockAttachmentView(number = 1)))

        val merged = listOf(login(number = 2, day = 2), withFiles)
            .merge(password = PASSWORD, totp = null)

        assertEquals("mockId-1", merged.keep.id)
        assertEquals(withFiles.attachments, merged.keep.attachments)
    }

    @Test
    fun `mergeLogins should use the chosen values and remember the other password`() {
        val old = login(number = 1, day = 1, password = "old", totp = "oldTotp")
        val new = login(number = 2, day = 2, password = "new", totp = "newTotp")

        val merged = listOf(old, new).merge(password = "old", totp = "newTotp")

        // The newer login goes to the trash still holding the password that wasn't chosen.
        assertEquals("mockId-1", merged.keep.id)
        assertEquals("old", merged.keep.login?.password)
        assertEquals("newTotp", merged.keep.login?.totp)
        assertEquals("new", merged.keep.passwordHistory?.first()?.password)
        assertEquals(listOf(new), merged.extras)
    }

    @Test
    fun `mergeLogins should save the kept login's own authenticator key`() {
        val one = login(number = 1, day = 1, password = "one", totp = "oneTotp")
        val two = login(number = 2, day = 2, password = "two", totp = "twoTotp")
        val oneWithFiles = one.copy(attachments = listOf(createMockAttachmentView(number = 1)))

        listOf(
            listOf(one, two).merge(password = "one", totp = "twoTotp"),
            listOf(oneWithFiles, two).merge(password = "two", totp = "twoTotp"),
        )
            .forEach { merged ->
                assertEquals("mockId-1", merged.keep.id)
                assertEquals("twoTotp", merged.keep.login?.totp)
                assertEquals(
                    FieldView(
                        name = "Old key",
                        value = "oneTotp",
                        type = FieldType.HIDDEN,
                        linkedId = null,
                    ),
                    merged.keep.fields?.last(),
                )
            }
    }

    @Test
    fun `mergeLogins should add no field when the kept login has the chosen key`() {
        val one = login(number = 1, day = 1, totp = "totp")
        val two = login(number = 2, day = 2)

        val merged = listOf(one, two).merge(password = PASSWORD, totp = "totp")

        assertEquals(
            listOf(1, 2).map { createMockFieldView(number = it) },
            merged.keep.fields,
        )
    }

    private fun List<CipherView>.merge(password: String?, totp: String?): MergedLogins =
        mergeLogins(password = password, totp = totp, oldTotpName = "Old key", now = NOW)

    private fun siteKey(uri: String?, match: UriMatchType? = null): String? =
        LoginUriView(uri = uri, match = match, uriChecksum = null)
            .siteKeyOrNull(domainOf = ::domainOf, hostOf = ::hostOf)

    private fun CipherListView.toCandidateOrNull(): DuplicateLoginCandidate? =
        toDuplicateLoginCandidateOrNull(domainOf = ::domainOf, hostOf = ::hostOf)

    private fun hostOf(address: String): String? =
        address.substringAfter("://").substringBefore("/").ifEmpty { null }

    private fun domainOf(address: String): String? =
        hostOf(address)
            ?.substringBefore(":")
            ?.takeIf { it.contains('.') }
            ?.let { host ->
                if (host.last().isDigit()) host else host.split('.').takeLast(2).joinToString(".")
            }

    private fun listLogin(
        hasPasskey: Boolean = false,
        organizationId: String? = null,
        isDeleted: Boolean = false,
        isArchived: Boolean = false,
    ): CipherListView =
        createMockCipherListView(
            number = 1,
            organizationId = organizationId,
            type = CipherListViewType.Login(
                createMockLoginListView(
                    number = 1,
                    hasFido2 = hasPasskey,
                    uris = listOf(
                        LoginUriView(uri = "example.com", match = null, uriChecksum = null),
                    ),
                ),
            ),
            isDeleted = isDeleted,
            isArchived = isArchived,
        )

    @Suppress("LongParameterList")
    private fun candidate(
        id: String,
        username: String = "a@example.com",
        sites: Set<String> = setOf("example.com"),
        hasAttachments: Boolean = false,
        day: Int = 1,
        password: String? = null,
    ): DuplicateLoginCandidate =
        DuplicateLoginCandidate(
            id = id,
            username = username,
            sites = sites,
            hasAttachments = hasAttachments,
            revisionDate = dayInstant(day),
            password = password,
        )

    private fun login(
        number: Int,
        day: Int,
        password: String = PASSWORD,
        totp: String? = null,
    ): CipherView =
        createMockCipherView(
            number = number,
            organizationId = null,
            folderId = null,
            attachments = emptyList(),
            passwordHistory = emptyList(),
            login = createMockLoginView(
                number = number,
                password = password,
                totp = totp,
                fido2Credentials = null,
                uris = listOf(
                    LoginUriView(
                        uri = "https://$number.example.com",
                        match = null,
                        uriChecksum = null,
                    ),
                ),
            ),
        )
            .copy(revisionDate = dayInstant(day))

    private fun dayInstant(day: Int): Instant = Instant.parse("2026-01-0${day}T12:00:00Z")
}

private const val PASSWORD: String = "password"
private val NOW: Instant = Instant.parse("2026-02-01T12:00:00Z")
