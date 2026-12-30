package com.x8bit.bitwarden.data.platform.manager.liveupdates

/**
 * Keeps the app up to date with the server while the app is open.
 *
 * Bitwarden's push notifications only reach Bitwarden's own app, so Byteward stays connected to the
 * server instead, as the web and desktop apps do.
 */
interface LiveUpdatesManager
