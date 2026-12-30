package com.x8bit.bitwarden.data.vault.manager

import com.bitwarden.core.data.repository.model.DataState
import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherListViewType
import com.bitwarden.vault.DecryptCipherListResult
import com.x8bit.bitwarden.data.auth.repository.AuthRepository
import com.x8bit.bitwarden.data.platform.repository.SettingsRepository
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginListView
import com.x8bit.bitwarden.data.vault.repository.VaultRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

class DefaultLoginUsernameManagerTest {
    private val authRepository: AuthRepository = mockk {
        every { userStateFlow.value?.activeAccount?.email } returns "account@example.com"
    }
    private val settingsRepository: SettingsRepository = mockk {
        every { getDefaultLoginUsername(organizationId = any()) } returns null
    }
    private val mutableCiphersFlow =
        MutableStateFlow<DataState<DecryptCipherListResult>>(DataState.Loading)
    private val vaultRepository: VaultRepository = mockk {
        every { decryptCipherListResultStateFlow } returns mutableCiphersFlow
    }

    private val manager: DefaultLoginUsernameManager = DefaultLoginUsernameManagerImpl(
        authRepository = authRepository,
        settingsRepository = settingsRepository,
        vaultRepository = vaultRepository,
    )

    @Test
    fun `each vault should use its own most common username`() {
        setLogins(
            login(username = "me@example.com"),
            login(username = "Me@example.com "),
            login(username = "old@example.com"),
            login(username = "family@example.com", organizationId = FAMILY),
            login(username = "family@example.com", organizationId = FAMILY),
            login(username = "me@example.com", organizationId = FAMILY),
            login(username = "work@example.com", organizationId = "work"),
        )

        assertEquals("me@example.com", manager.getDefaultLoginUsername(organizationId = null))
        assertEquals("family@example.com", manager.getDefaultLoginUsername(FAMILY))
        assertEquals("work@example.com", manager.getDefaultLoginUsername("work"))
    }

    @Test
    fun `the login changed last should decide between usernames that are as common`() {
        setLogins(
            login(username = "old@example.com", revisionDate = "2025-01-01T00:00:00Z"),
            login(username = "new@example.com", revisionDate = "2026-01-01T00:00:00Z"),
            login(username = "older@example.com", revisionDate = "2024-01-01T00:00:00Z"),
        )

        assertEquals("new@example.com", manager.getDefaultLoginUsername(organizationId = null))
    }

    @Test
    fun `the trash, the archive and logins without a username should be ignored`() {
        setLogins(
            login(username = ""),
            login(username = " "),
            login(username = "deleted@example.com").copy(deletedDate = Instant.EPOCH),
            login(username = "deleted@example.com").copy(deletedDate = Instant.EPOCH),
            login(username = "archived@example.com").copy(archivedDate = Instant.EPOCH),
            login(username = "archived@example.com").copy(archivedDate = Instant.EPOCH),
            login(username = "me@example.com"),
        )

        assertEquals("me@example.com", manager.getDefaultLoginUsername(organizationId = null))
    }

    @Test
    fun `the username chosen in the settings should win`() {
        every {
            settingsRepository.getDefaultLoginUsername(organizationId = FAMILY)
        } returns "chosen@example.com"
        setLogins(
            login(username = "me@example.com"),
            login(username = "family@example.com", organizationId = FAMILY),
        )

        assertEquals("chosen@example.com", manager.getDefaultLoginUsername(FAMILY))
        assertEquals("me@example.com", manager.getDefaultLoginUsername(organizationId = null))
    }

    @Test
    fun `only the user's own vault should fall back to the account's email address`() {
        assertEquals("account@example.com", manager.getDefaultLoginUsername(organizationId = null))
        assertEquals("", manager.getDefaultLoginUsername(FAMILY))

        setLogins()

        assertEquals("account@example.com", manager.getDefaultLoginUsername(organizationId = null))
        assertEquals("", manager.getDefaultLoginUsername(FAMILY))
    }

    private fun setLogins(vararg logins: CipherListView) {
        mutableCiphersFlow.value = DataState.Loaded(
            data = DecryptCipherListResult(successes = logins.toList(), failures = emptyList()),
        )
    }

    private fun login(
        username: String,
        organizationId: String? = null,
        revisionDate: String = "2026-01-01T00:00:00Z",
    ): CipherListView = createMockCipherListView(
        number = 1,
        organizationId = organizationId,
        type = CipherListViewType.Login(createMockLoginListView(number = 1, username = username)),
        revisionDate = Instant.parse(revisionDate),
    )
}

private const val FAMILY: String = "family"
