package com.x8bit.bitwarden.data.platform.manager.ciphermatching

import com.bitwarden.vault.CipherListView

/**
 * A manager for matching ciphers based on special criteria.
 */
interface CipherMatchingManager {
    /**
     * Filter [cipherListViews] for entries that match the [matchUri] in some fashion.
     */
    suspend fun filterCiphersForMatches(
        cipherListViews: List<CipherListView>,
        matchUri: String,
    ): List<CipherListView>

    /**
     * Returns the IDs of the [cipherListViews] that match the app [matchUri] only because its
     * package name looks like it belongs to their website. Any app can choose its package name, so
     * the user should check the app before filling one of these.
     */
    suspend fun getUnverifiedMatchIds(
        cipherListViews: List<CipherListView>,
        matchUri: String,
    ): Set<String>
}
