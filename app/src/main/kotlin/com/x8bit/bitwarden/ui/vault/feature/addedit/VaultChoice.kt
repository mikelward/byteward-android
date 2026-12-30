package com.x8bit.bitwarden.ui.vault.feature.addedit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bitwarden.ui.platform.base.util.cardStyle
import com.bitwarden.ui.platform.base.util.toListItemCardStyle
import com.bitwarden.ui.platform.components.header.BitwardenListHeaderText
import com.bitwarden.ui.platform.components.radio.BitwardenRadioButton
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.platform.theme.BitwardenTheme
import kotlinx.collections.immutable.ImmutableList

/**
 * The most vaults shown as radio buttons. With more, they would push the rest of the item off the
 * screen, so there is a picker instead.
 */
private const val MAX_VAULT_CHOICES: Int = 4

/**
 * Whether to show a [VaultChoice] rather than the picker.
 */
val VaultAddEditState.ViewState.Content.Common.shouldShowVaultChoice: Boolean
    get() = hasOrganizations && availableOwners.size in 2..MAX_VAULT_CHOICES

/**
 * Radio buttons to choose which vault a new item goes in.
 */
@Composable
fun VaultChoice(
    owners: ImmutableList<VaultAddEditState.Owner>,
    selectedOwner: VaultAddEditState.Owner?,
    onOwnerSelected: (ownerId: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        BitwardenListHeaderText(
            label = stringResource(id = BitwardenString.vault),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        Spacer(modifier = Modifier.height(height = 8.dp))
        Column(modifier = Modifier.selectableGroup()) {
            owners.forEachIndexed { index, owner ->
                val isSelected = owner.id == selectedOwner?.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 60.dp)
                        .cardStyle(
                            cardStyle = owners.toListItemCardStyle(index = index),
                            paddingHorizontal = 16.dp,
                            onClick = { onOwnerSelected(owner.id) },
                        )
                        .semantics(mergeDescendants = true) {
                            this.selected = isSelected
                            this.role = Role.RadioButton
                        },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = owner.name(),
                        color = BitwardenTheme.colorScheme.text.primary,
                        style = BitwardenTheme.typography.bodyLarge,
                        modifier = Modifier.weight(weight = 1f),
                    )
                    Spacer(modifier = Modifier.width(width = 16.dp))
                    BitwardenRadioButton(isSelected = isSelected, onClick = null)
                }
            }
        }
    }
}
