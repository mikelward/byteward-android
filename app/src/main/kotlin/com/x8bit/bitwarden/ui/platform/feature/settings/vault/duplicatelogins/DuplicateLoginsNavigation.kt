@file:OmitFromCoverage

package com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins

import androidx.navigation3.runtime.EntryProviderScope
import com.bitwarden.annotation.OmitFromCoverage
import com.bitwarden.ui.platform.navigation.NavigationController
import com.bitwarden.ui.platform.navigation.util.pushEntry
import com.x8bit.bitwarden.ui.platform.feature.settings.SettingsGraph

/**
 * Add the duplicate logins screen to the navigation entries.
 */
fun EntryProviderScope<SettingsGraph>.duplicateLoginsDestination(
    onNavigateBack: () -> Unit,
) {
    pushEntry<SettingsGraph.DuplicateLoginsRoute> {
        DuplicateLoginsScreen(onNavigateBack = onNavigateBack)
    }
}

/**
 * Navigate to the duplicate logins screen.
 */
fun NavigationController<SettingsGraph>.navigateToDuplicateLogins() {
    this.navigate(route = SettingsGraph.DuplicateLoginsRoute)
}
