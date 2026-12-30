package com.x8bit.bitwarden.data.platform.manager.applink

/**
 * Finds the websites that belong to an installed app.
 */
interface AppWebsiteManager {
    /**
     * Returns the hosts that Android has verified belong to the app with the given [packageName].
     *
     * Android checks this using the website's Digital Asset Links file, which names the app and its
     * signing certificate, so an app can't claim a website that doesn't name it. Links that the
     * user chose to open in the app are not included, because the website didn't confirm those.
     *
     * The result is empty if the app isn't installed, has no verified websites, or the device runs
     * Android 11 or older, which can't tell us.
     */
    fun getVerifiedHosts(packageName: String): Set<String>

    /**
     * Returns the verified websites to save with a new login for the app with the given
     * [packageName].
     *
     * If the app's package name is also the reverse of a verified domain, that is the app's own
     * website and it's the only one returned. The others may be on a domain that many apps share,
     * such as a link shortener, so they are only for that exact host.
     */
    fun getLoginWebsites(packageName: String): List<AppLoginWebsite>
}
