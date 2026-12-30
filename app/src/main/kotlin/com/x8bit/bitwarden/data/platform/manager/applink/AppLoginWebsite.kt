package com.x8bit.bitwarden.data.platform.manager.applink

/**
 * A website to save with a login for the app it belongs to.
 *
 * @property uri The website's address.
 * @property isExactHostOnly Whether the login should only fill on exactly this host, because other
 * hosts on the same domain might belong to someone else.
 */
data class AppLoginWebsite(
    val uri: String,
    val isExactHostOnly: Boolean,
)
