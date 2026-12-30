@file:OmitFromCoverage

package com.x8bit.bitwarden.ui.platform.feature.settings.vault.apponlylogins

import androidx.navigation3.runtime.EntryProviderScope
import com.bitwarden.annotation.OmitFromCoverage
import com.bitwarden.ui.platform.navigation.NavigationController
import com.bitwarden.ui.platform.navigation.util.pushEntry
import com.x8bit.bitwarden.ui.platform.feature.settings.SettingsGraph

/**
 * Add the app-only logins screen to the navigation entries.
 */
fun EntryProviderScope<SettingsGraph>.appOnlyLoginsDestination(
    onNavigateBack: () -> Unit,
) {
    pushEntry<SettingsGraph.AppOnlyLoginsRoute> {
        AppOnlyLoginsScreen(onNavigateBack = onNavigateBack)
    }
}

/**
 * Navigate to the app-only logins screen.
 */
fun NavigationController<SettingsGraph>.navigateToAppOnlyLogins() {
    this.navigate(route = SettingsGraph.AppOnlyLoginsRoute)
}
