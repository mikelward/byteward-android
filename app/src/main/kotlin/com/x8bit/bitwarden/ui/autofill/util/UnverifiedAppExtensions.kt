package com.x8bit.bitwarden.ui.autofill.util

import android.content.Context
import com.x8bit.bitwarden.R

/**
 * Puts a warning before [text] that nothing confirms the app being filled belongs to the login's
 * website. Returns just the warning if there is no [text].
 */
fun Context.getUnverifiedAppText(text: String?): String =
    text
        ?.takeUnless { it.isBlank() }
        ?.let { getString(R.string.byteward_unverified_app_x, it) }
        ?: getString(R.string.byteward_unverified_app)
