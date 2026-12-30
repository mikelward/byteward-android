@file:Suppress("TooManyFunctions")

package com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins

import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherListViewType
import com.bitwarden.vault.CipherRepromptType
import com.bitwarden.vault.CipherView
import com.bitwarden.vault.FieldType
import com.bitwarden.vault.FieldView
import com.bitwarden.vault.LoginUriView
import com.bitwarden.vault.PasswordHistoryView
import com.bitwarden.vault.UriMatchType
import java.time.Instant

/**
 * The number of old passwords kept on a login, the same as when a login is edited.
 */
private const val MAX_PASSWORD_HISTORY: Int = 5

/**
 * What is needed to tell whether a login is a duplicate.
 *
 * @property id The ID of the login.
 * @property username The username, or an empty string when there is none.
 * @property sites The websites and apps the login is for, from [siteKeyOrNull].
 * @property hasAttachments Whether files are attached to the login.
 * @property revisionDate When the login was last changed.
 * @property password The password, only needed for logins without a [username].
 */
data class DuplicateLoginCandidate(
    val id: String,
    val username: String,
    val sites: Set<String>,
    val hasAttachments: Boolean,
    val revisionDate: Instant,
    val password: String? = null,
)

/**
 * Logins with the same website and username.
 *
 * @property site The website most of the logins are for.
 * @property username The username, or an empty string when there is none.
 * @property loginIds The IDs of the logins, last changed first.
 */
data class DuplicateLoginGroup(
    val site: String,
    val username: String,
    val loginIds: List<String>,
)

/**
 * The result of merging logins.
 *
 * @property keep The login to save.
 * @property extras The logins to move to the trash.
 */
data class MergedLogins(
    val keep: CipherView,
    val extras: List<CipherView>,
)

/**
 * The candidate for this item, or null when it must be left alone: anything that isn't a login,
 * is shared, has a passkey, or is in the trash or the archive.
 *
 * @param domainOf Finds the registrable domain of a web address.
 * @param hostOf Finds the host and port of a web address.
 */
fun CipherListView.toDuplicateLoginCandidateOrNull(
    domainOf: (String) -> String?,
    hostOf: (String) -> String?,
): DuplicateLoginCandidate? {
    val login = (type as? CipherListViewType.Login)?.v1 ?: return null
    val cipherId = id ?: return null
    val isLeftAlone = organizationId != null ||
        deletedDate != null ||
        archivedDate != null ||
        partial ||
        login.hasFido2
    if (isLeftAlone) return null
    return DuplicateLoginCandidate(
        id = cipherId,
        username = login.username.orEmpty().trim(),
        sites = login
            .uris
            .orEmpty()
            .mapNotNull { it.siteKeyOrNull(domainOf = domainOf, hostOf = hostOf) }
            .toSet(),
        hasAttachments = attachments > 0U,
        revisionDate = revisionDate,
    )
}

/**
 * The website or app this address is for, or null when there isn't one to compare. Addresses on
 * the same registrable domain are the same website. IP addresses and local names are the same
 * only with the same port, since each port is often a different server.
 */
fun LoginUriView.siteKeyOrNull(
    domainOf: (String) -> String?,
    hostOf: (String) -> String?,
): String? {
    if (match == UriMatchType.REGULAR_EXPRESSION) return null
    val address = uri?.trim()?.lowercase()?.ifEmpty { null } ?: return null
    val isWeb = !address.contains("://") ||
        address.startsWith("http://") ||
        address.startsWith("https://")
    if (!isWeb) return address
    val host = hostOf(address) ?: return address
    return domainOf(address)?.takeIf { it.isDomainName() } ?: host
}

/**
 * Groups the logins with the same username that share a website, directly or through another
 * login. Logins without a username are grouped only when their passwords are the same.
 */
fun List<DuplicateLoginCandidate>.toDuplicateLoginGroups(): List<DuplicateLoginGroup> =
    this
        .filter { it.sites.isNotEmpty() }
        .groupBy { it.accountKeyOrNull() }
        .filterKeys { it != null }
        .values
        .flatMap { it.linkedBySite() }
        .flatMap { it.withOneAttachmentHolder() }
        .filter { it.size > 1 }
        .map { logins ->
            DuplicateLoginGroup(
                site = logins.mostCommonSite(),
                username = logins.first().username,
                loginIds = logins.map { it.id },
            )
        }
        .sortedWith(compareBy({ it.site }, { it.username.lowercase() }))

/**
 * Whether these logins can still be merged, by the same rules as when they were grouped. They may
 * have been shared, given a passkey or files, archived or moved to the trash since.
 */
fun List<CipherView>.canStillBeMerged(): Boolean =
    all {
        it.organizationId == null &&
            it.deletedDate == null &&
            it.archivedDate == null &&
            it.login?.fido2Credentials.isNullOrEmpty()
    } && count { !it.attachments.isNullOrEmpty() } <= 1

/**
 * Merges these logins into one. Files can't be moved between logins, so a login with files is the
 * one to keep. Otherwise it's the one the chosen password and authenticator key came from, so
 * that a copy in the trash still has whatever wasn't chosen. When that can't be so, its own
 * authenticator key is saved in a hidden field. Its password goes into its history.
 *
 * @param password The password to keep.
 * @param totp The authenticator key to keep.
 * @param oldTotpName The name of the hidden field.
 * @param now The time to record for the passwords that aren't kept.
 */
fun List<CipherView>.mergeLogins(
    password: String?,
    totp: String?,
    oldTotpName: String,
    now: Instant,
): MergedLogins {
    val logins = this.sortedWith(
        compareByDescending<CipherView> { !it.attachments.isNullOrEmpty() }
            .thenByDescending { it.login?.password.orEmpty() == password.orEmpty() }
            .thenByDescending { it.login?.totp.orEmpty() == totp.orEmpty() }
            .thenByDescending { it.revisionDate },
    )
    val keep = logins.first()
    val oldTotp = keep
        .login
        ?.totp
        ?.takeIf { it.isNotEmpty() && it != totp }
        ?.let {
            FieldView(name = oldTotpName, value = it, type = FieldType.HIDDEN, linkedId = null)
        }
    val passwordSource = logins.firstOrNull { it.login?.password.orEmpty() == password.orEmpty() }
    return MergedLogins(
        keep = keep.copy(
            folderId = logins.firstNotNullOfOrNull { it.folderId },
            favorite = logins.any { it.favorite },
            reprompt = CipherRepromptType.PASSWORD
                .takeIf { type -> logins.any { it.reprompt == type } }
                ?: keep.reprompt,
            notes = logins.mergeNotes(),
            fields = logins
                .flatMap { it.fields.orEmpty() }
                .distinct()
                .plus(listOfNotNull(oldTotp))
                .ifEmpty { null },
            passwordHistory = logins.mergePasswordHistory(password = password, now = now),
            login = keep.login?.copy(
                password = password,
                passwordRevisionDate = passwordSource?.login?.passwordRevisionDate,
                totp = totp,
                uris = logins
                    .flatMap { it.login?.uris.orEmpty() }
                    .distinctBy { it.uri to it.match }
                    .ifEmpty { null },
            ),
        ),
        extras = logins.drop(n = 1),
    )
}

/**
 * Whether this is a name such as `example.com`, and not an IP address or a local name.
 */
private fun String.isDomainName(): Boolean =
    contains('.') && !substringAfterLast(delimiter = '.').all { it.isDigit() }

private fun DuplicateLoginCandidate.accountKeyOrNull(): Pair<String, String>? =
    if (username.isNotEmpty()) {
        username.lowercase() to ""
    } else {
        password?.ifEmpty { null }?.let { "" to it }
    }

private fun List<DuplicateLoginCandidate>.linkedBySite(): List<List<DuplicateLoginCandidate>> =
    this
        .sortedByDescending { it.revisionDate }
        .fold(emptyList()) { groups, login ->
            val (linked, others) = groups.partition { group ->
                group.any { member -> member.sites.any { it in login.sites } }
            }
            others.plusElement(linked.flatten() + login)
        }

/**
 * Two logins that both have files can't become one, so only the one changed last stays. The logins
 * left may have been linked only through one that was taken out, so there can be several groups.
 */
private fun List<DuplicateLoginCandidate>.withOneAttachmentHolder():
    List<List<DuplicateLoginCandidate>> {
    val newestFirst = sortedByDescending { it.revisionDate }
    val holder = newestFirst.firstOrNull { it.hasAttachments }
    val remaining = newestFirst.filter { !it.hasAttachments || it == holder }
    return remaining
        .linkedBySite()
        .map { group -> group.sortedByDescending { it.revisionDate } }
}

private fun List<DuplicateLoginCandidate>.mostCommonSite(): String =
    this
        .flatMap { it.sites }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedWith(
            compareByDescending<Map.Entry<String, Int>> { it.value }
                // A web address reads better than an app's ID.
                .thenBy { it.key.contains("://") }
                .thenBy { it.key },
        )
        .first()
        .key

private fun List<CipherView>.mergeNotes(): String? =
    this
        .mapNotNull { login -> login.notes?.takeIf { it.isNotBlank() } }
        .distinctBy { it.trim() }
        .let { all ->
            all.filter { notes -> all.none { it != notes && it.contains(notes.trim()) } }
        }
        .joinToString(separator = "\n\n")
        .ifEmpty { null }

private fun List<CipherView>.mergePasswordHistory(
    password: String?,
    now: Instant,
): List<PasswordHistoryView>? {
    val replaced = this
        .mapNotNull { it.login?.password?.ifEmpty { null } }
        .filter { it != password }
        .map { PasswordHistoryView(password = it, lastUsedDate = now) }
    return (replaced + flatMap { it.passwordHistory.orEmpty() })
        .sortedByDescending { it.lastUsedDate }
        .distinctBy { it.password }
        .take(MAX_PASSWORD_HISTORY)
        .ifEmpty { null }
}
