package com.x8bit.bitwarden.ui.platform.feature.settings.vault.apponlylogins

import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherListViewType
import com.bitwarden.vault.CipherRepromptType
import com.bitwarden.vault.CipherView
import com.bitwarden.vault.LoginUriView
import com.bitwarden.vault.UriMatchType
import com.x8bit.bitwarden.data.platform.manager.applink.AppLoginWebsite
import com.x8bit.bitwarden.data.platform.util.toAndroidAppPackageNameOrNull

/**
 * A login that is only for an app, and the app's websites that can be added to it.
 *
 * @property id The ID of the login.
 * @property name The name of the login.
 * @property username The username, or an empty string when there is none.
 * @property packageNames The package names of the apps. Never empty.
 * @property websites The websites to add. Never empty.
 * @property needsMasterPassword Whether the login asks for the master password before it's changed.
 */
data class AppOnlyLogin(
    val id: String,
    val name: String,
    val username: String,
    val packageNames: Set<String>,
    val websites: List<AppLoginWebsite>,
    val needsMasterPassword: Boolean,
)

/**
 * The [AppOnlyLogin] for this item, or null when there is nothing to add: it isn't a login, has a
 * website already, can't be changed, or its app has no websites.
 *
 * @param websitesOf Finds the websites of the app with a package name.
 */
fun CipherListView.toAppOnlyLoginOrNull(
    websitesOf: (packageName: String) -> List<AppLoginWebsite>,
): AppOnlyLogin? {
    val login = (type as? CipherListViewType.Login)?.v1 ?: return null
    val cipherId = id ?: return null
    val isLeftAlone = deletedDate != null || archivedDate != null || partial || !edit ||
        !viewPassword
    if (isLeftAlone) return null
    val packageNames = login.uris.orEmpty().packageNamesIfAppOnly()
    val websites = packageNames
        .flatMap(websitesOf)
        .distinct()
        .ifEmpty { return null }
    return AppOnlyLogin(
        id = cipherId,
        name = name,
        username = login.username.orEmpty(),
        packageNames = packageNames,
        websites = websites,
        needsMasterPassword = reprompt == CipherRepromptType.PASSWORD,
    )
}

/**
 * This login with the websites of [appOnlyLogin] added, or null when it has changed so that they
 * must not be: it has a website or other apps now, can't be changed, or has started to need the
 * master password.
 */
fun CipherView.withWebsitesOrNull(appOnlyLogin: AppOnlyLogin): CipherView? {
    val currentLogin = login ?: return null
    val uris = currentLogin.uris.orEmpty()
    val isLeftAlone = deletedDate != null || archivedDate != null || !edit || !viewPassword ||
        uris.packageNamesIfAppOnly() != appOnlyLogin.packageNames ||
        (reprompt == CipherRepromptType.PASSWORD && !appOnlyLogin.needsMasterPassword)
    if (isLeftAlone) return null
    val websites = appOnlyLogin.websites.map { website ->
        LoginUriView(
            uri = website.uri,
            match = UriMatchType.HOST.takeIf { website.isExactHostOnly },
            uriChecksum = null,
        )
    }
    return copy(login = currentLogin.copy(uris = uris + websites))
}

/**
 * The package names of the apps, or an empty set when any of the addresses is a website.
 */
private fun List<LoginUriView>.packageNamesIfAppOnly(): Set<String> {
    val addresses = this.mapNotNull { it.uri?.trim()?.ifEmpty { null } }
    val hasWebsite = addresses.any {
        !it.contains("://") ||
            it.startsWith(prefix = "http://", ignoreCase = true) ||
            it.startsWith(prefix = "https://", ignoreCase = true)
    }
    return if (hasWebsite) {
        emptySet()
    } else {
        addresses.mapNotNull { it.toAndroidAppPackageNameOrNull() }.toSet()
    }
}
