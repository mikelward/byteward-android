package com.x8bit.bitwarden.data.vault.manager

import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherListViewType
import com.x8bit.bitwarden.data.auth.repository.AuthRepository
import com.x8bit.bitwarden.data.platform.repository.SettingsRepository
import com.x8bit.bitwarden.data.vault.repository.VaultRepository

/**
 * Primary implementation of [DefaultLoginUsernameManager].
 */
class DefaultLoginUsernameManagerImpl(
    private val authRepository: AuthRepository,
    private val settingsRepository: SettingsRepository,
    private val vaultRepository: VaultRepository,
) : DefaultLoginUsernameManager {
    override fun getDefaultLoginUsername(organizationId: String?): String =
        settingsRepository.getDefaultLoginUsername(organizationId = organizationId)
            ?: vaultRepository
                .decryptCipherListResultStateFlow
                .value
                .data
                ?.successes
                ?.mostCommonUsernameOrNull(organizationId = organizationId)
            ?: authRepository
                .userStateFlow
                .value
                ?.activeAccount
                ?.email
                ?.takeIf { organizationId == null }
                .orEmpty()
}

/**
 * The most common username of the logins in one vault, ignoring case and anything in the trash or
 * the archive. When several are as common, the one on the login changed last wins.
 */
private fun List<CipherListView>.mostCommonUsernameOrNull(organizationId: String?): String? =
    this
        .filter {
            it.organizationId == organizationId && it.deletedDate == null && it.archivedDate == null
        }
        .sortedByDescending { it.revisionDate }
        .mapNotNull { cipher ->
            (cipher.type as? CipherListViewType.Login)
                ?.v1
                ?.username
                ?.trim()
                ?.ifEmpty { null }
        }
        .groupBy { it.lowercase() }
        .values
        .maxByOrNull { it.size }
        ?.first()
