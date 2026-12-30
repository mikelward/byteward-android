package com.x8bit.bitwarden.data.platform.util

/**
 * The package name if this [String] represents an android app URI, otherwise null.
 */
fun String.toAndroidAppPackageNameOrNull(): String? =
    this
        .takeIf { it.isAndroidApp() }
        ?.removePrefix(ANDROID_APP_PROTOCOL)
        ?.takeUnless { it.isBlank() }
