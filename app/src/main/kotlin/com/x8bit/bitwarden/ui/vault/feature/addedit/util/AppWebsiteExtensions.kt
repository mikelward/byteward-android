package com.x8bit.bitwarden.ui.vault.feature.addedit.util

import com.bitwarden.vault.UriMatchType
import com.x8bit.bitwarden.data.platform.manager.applink.AppWebsiteManager
import com.x8bit.bitwarden.data.platform.util.toAndroidAppPackageNameOrNull
import com.x8bit.bitwarden.ui.vault.feature.addedit.VaultAddEditState
import com.x8bit.bitwarden.ui.vault.feature.addedit.model.UriItem
import kotlinx.collections.immutable.toImmutableList
import java.util.UUID

/**
 * Adds the verified websites of the app that a new login is for, so that the login fills in on
 * those websites too. Returns the content unchanged if it isn't a login for an app.
 */
fun VaultAddEditState.ViewState.Content.addAppWebsites(
    appWebsiteManager: AppWebsiteManager,
): VaultAddEditState.ViewState.Content {
    val login = this.type as? VaultAddEditState.ViewState.Content.ItemType.Login ?: return this
    val websites = login
        .uriList
        .mapNotNull { it.uri?.toAndroidAppPackageNameOrNull() }
        .flatMap { appWebsiteManager.getLoginWebsites(packageName = it) }
        .map { website ->
            UriItem(
                id = UUID.randomUUID().toString(),
                uri = website.uri,
                desktopAppDisplay = null,
                match = UriMatchType.HOST.takeIf { website.isExactHostOnly },
                checksum = null,
            )
        }
    return if (websites.isEmpty()) {
        this
    } else {
        this.copy(type = login.copy(uriList = (login.uriList + websites).toImmutableList()))
    }
}
