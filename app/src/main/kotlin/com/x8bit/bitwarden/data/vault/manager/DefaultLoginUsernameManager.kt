package com.x8bit.bitwarden.data.vault.manager

/**
 * Finds the username a new login starts with.
 */
interface DefaultLoginUsernameManager {
    /**
     * The username for a new login in the vault of the given [organizationId], or in the current
     * user's own vault when it is `null`.
     *
     * This is the one the user chose in the settings, or else the most common one in that vault.
     * With neither, it is the account's email address for the user's own vault and an empty string
     * for an organization's, so that a personal address is never put in a shared vault.
     */
    fun getDefaultLoginUsername(organizationId: String?): String
}
