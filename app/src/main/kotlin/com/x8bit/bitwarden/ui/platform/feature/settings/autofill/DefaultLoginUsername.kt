package com.x8bit.bitwarden.ui.platform.feature.settings.autofill

import android.os.Parcelable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bitwarden.ui.platform.base.util.toListItemCardStyle
import com.bitwarden.ui.platform.components.field.BitwardenTextField
import com.bitwarden.ui.platform.components.header.BitwardenListHeaderText
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.util.Text
import com.bitwarden.ui.util.asText
import com.x8bit.bitwarden.data.auth.repository.model.Organization
import com.x8bit.bitwarden.data.platform.repository.SettingsRepository
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.parcelize.Parcelize

/**
 * The username the user chose for new logins in one vault.
 *
 * @property organizationId The ID of the organization the vault belongs to, or `null` for the
 * user's own vault.
 * @property vaultName The name of the vault.
 * @property username The username, or an empty string to use the most common one in the vault.
 */
@Parcelize
data class DefaultLoginUsername(
    val organizationId: String?,
    val vaultName: Text,
    val username: String,
) : Parcelable

/**
 * The chosen usernames for the user's own vault, then for each of these organizations' vaults.
 */
fun List<Organization>.toDefaultLoginUsernames(
    settingsRepository: SettingsRepository,
): ImmutableList<DefaultLoginUsername> =
    listOf(null to BitwardenString.my_vault.asText())
        .plus(this.map { it.id to it.name.asText() })
        .map { (organizationId, vaultName) ->
            DefaultLoginUsername(
                organizationId = organizationId,
                vaultName = vaultName,
                username = settingsRepository
                    .getDefaultLoginUsername(organizationId = organizationId)
                    .orEmpty(),
            )
        }
        .toImmutableList()

/**
 * A field for each vault's default username. The vaults are only named when there are several.
 */
@Composable
fun DefaultLoginUsernames(
    usernames: ImmutableList<DefaultLoginUsername>,
    onUsernameChange: (organizationId: String?, username: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(id = BitwardenString.default_username_for_new_logins)
    val hasSeveralVaults = usernames.size > 1
    Column(modifier = modifier) {
        if (hasSeveralVaults) {
            Spacer(modifier = Modifier.height(height = 8.dp))
            BitwardenListHeaderText(
                label = title,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            Spacer(modifier = Modifier.height(height = 8.dp))
        }
        usernames.forEachIndexed { index, item ->
            BitwardenTextField(
                label = if (hasSeveralVaults) item.vaultName() else title,
                value = item.username,
                onValueChange = { onUsernameChange(item.organizationId, it) },
                supportingText = stringResource(
                    id = BitwardenString.leave_blank_to_use_the_most_common_one_in_the_vault,
                )
                    .takeIf { index == usernames.lastIndex },
                keyboardType = KeyboardType.Email,
                cardStyle = usernames.toListItemCardStyle(index = index),
                textFieldTestTag = "DefaultLoginUsernameEntry",
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
