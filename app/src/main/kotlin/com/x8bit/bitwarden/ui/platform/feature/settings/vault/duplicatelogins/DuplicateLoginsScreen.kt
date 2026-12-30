package com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitwarden.ui.platform.base.util.EventsEffect
import com.bitwarden.ui.platform.base.util.cardStyle
import com.bitwarden.ui.platform.base.util.standardHorizontalMargin
import com.bitwarden.ui.platform.base.util.toAnnotatedString
import com.bitwarden.ui.platform.base.util.toListItemCardStyle
import com.bitwarden.ui.platform.components.appbar.BitwardenTopAppBar
import com.bitwarden.ui.platform.components.button.BitwardenFilledButton
import com.bitwarden.ui.platform.components.button.BitwardenStandardIconButton
import com.bitwarden.ui.platform.components.content.BitwardenEmptyContent
import com.bitwarden.ui.platform.components.content.BitwardenErrorContent
import com.bitwarden.ui.platform.components.content.BitwardenLoadingContent
import com.bitwarden.ui.platform.components.dialog.BitwardenBasicDialog
import com.bitwarden.ui.platform.components.dialog.BitwardenLoadingDialog
import com.bitwarden.ui.platform.components.dialog.row.BitwardenSelectionRow
import com.bitwarden.ui.platform.components.header.BitwardenListHeaderText
import com.bitwarden.ui.platform.components.model.SupportingLabelData
import com.bitwarden.ui.platform.components.row.BitwardenTextRow
import com.bitwarden.ui.platform.components.scaffold.BitwardenScaffold
import com.bitwarden.ui.platform.components.snackbar.BitwardenSnackbarHost
import com.bitwarden.ui.platform.components.snackbar.model.rememberBitwardenSnackbarHostState
import com.bitwarden.ui.platform.components.toggle.BitwardenSwitch
import com.bitwarden.ui.platform.components.util.rememberVectorPainter
import com.bitwarden.ui.platform.resource.BitwardenDrawable
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.platform.theme.BitwardenTheme
import com.bitwarden.ui.util.asText
import com.x8bit.bitwarden.R
import com.x8bit.bitwarden.ui.platform.components.dialog.BitwardenMasterPasswordDialog

private const val MASKED_VALUE: String = "••••••••"

/**
 * Lists the logins that look like duplicates, and merges the ones the user confirms.
 */
@Composable
fun DuplicateLoginsScreen(
    onNavigateBack: () -> Unit,
    viewModel: DuplicateLoginsViewModel = hiltViewModel(),
) {
    val state by viewModel.stateFlow.collectAsStateWithLifecycle()
    val snackbarHostState = rememberBitwardenSnackbarHostState()
    EventsEffect(viewModel = viewModel) { event ->
        when (event) {
            DuplicateLoginsEvent.NavigateBack -> onNavigateBack()
            is DuplicateLoginsEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.data)
        }
    }

    BackHandler(enabled = state.review != null) {
        viewModel.trySendAction(DuplicateLoginsAction.BackClick)
    }

    DuplicateLoginsDialogs(
        dialog = state.dialog,
        onAction = { viewModel.trySendAction(it) },
    )

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    BitwardenScaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            BitwardenTopAppBar(
                title = stringResource(id = R.string.duplicate_logins),
                scrollBehavior = scrollBehavior,
                navigationIcon = rememberVectorPainter(id = BitwardenDrawable.ic_back),
                navigationIconContentDescription = stringResource(id = BitwardenString.back),
                onNavigationIconClick = {
                    viewModel.trySendAction(DuplicateLoginsAction.BackClick)
                },
            )
        },
        snackbarHost = { BitwardenSnackbarHost(bitwardenHostState = snackbarHostState) },
    ) {
        state
            .review
            ?.let { review ->
                ReviewContent(
                    review = review,
                    onAction = { viewModel.trySendAction(it) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            ?: DuplicateLoginsContent(
                viewState = state.viewState,
                onGroupClick = {
                    viewModel.trySendAction(DuplicateLoginsAction.GroupClick(group = it))
                },
                modifier = Modifier.fillMaxSize(),
            )
    }
}

@Composable
private fun DuplicateLoginsDialogs(
    dialog: DuplicateLoginsState.DialogState?,
    onAction: (DuplicateLoginsAction) -> Unit,
) {
    when (dialog) {
        DuplicateLoginsState.DialogState.Loading -> {
            BitwardenLoadingDialog(text = stringResource(id = BitwardenString.loading))
        }

        is DuplicateLoginsState.DialogState.MasterPassword -> {
            BitwardenMasterPasswordDialog(
                onConfirmClick = {
                    onAction(
                        DuplicateLoginsAction.MasterPasswordSubmit(
                            review = dialog.review,
                            password = it,
                        ),
                    )
                },
                onDismissRequest = { onAction(DuplicateLoginsAction.DismissDialog) },
            )
        }

        is DuplicateLoginsState.DialogState.Error -> {
            BitwardenBasicDialog(
                title = dialog.title(),
                message = dialog.message(),
                onDismissRequest = { onAction(DuplicateLoginsAction.DismissDialog) },
            )
        }

        null -> Unit
    }
}

@Composable
private fun DuplicateLoginsContent(
    viewState: DuplicateLoginsState.ViewState,
    onGroupClick: (DuplicateLoginGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (viewState) {
        DuplicateLoginsState.ViewState.Loading -> BitwardenLoadingContent(modifier = modifier)
        is DuplicateLoginsState.ViewState.Error -> {
            BitwardenErrorContent(message = viewState.message(), modifier = modifier)
        }

        is DuplicateLoginsState.ViewState.Content -> {
            if (viewState.groups.isEmpty()) {
                BitwardenEmptyContent(
                    text = stringResource(id = R.string.no_duplicate_logins),
                    modifier = modifier,
                )
            } else {
                GroupList(
                    groups = viewState.groups,
                    onGroupClick = onGroupClick,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
private fun GroupList(
    groups: List<DuplicateLoginGroup>,
    onGroupClick: (DuplicateLoginGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier) {
        item { Spacer(modifier = Modifier.height(height = 12.dp)) }
        itemsIndexed(items = groups) { index, group ->
            BitwardenTextRow(
                text = group.site,
                description = group
                    .username
                    .ifEmpty { null }
                    ?.toAnnotatedString(),
                onClick = { onGroupClick(group) },
                cardStyle = groups.toListItemCardStyle(index = index),
                modifier = Modifier
                    .fillMaxWidth()
                    .standardHorizontalMargin()
                    .testTag(tag = "DuplicateLoginsCell"),
            ) {
                Text(
                    text = pluralStringResource(
                        id = R.plurals.number_of_logins,
                        count = group.loginIds.size,
                        group.loginIds.size,
                    ),
                    style = BitwardenTheme.typography.labelSmall,
                    color = BitwardenTheme.colorScheme.text.primary,
                )
            }
        }
        item {
            Spacer(modifier = Modifier.height(height = 16.dp))
            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }
}

@Suppress("LongMethod")
@Composable
private fun ReviewContent(
    review: DuplicateLoginsState.Review,
    onAction: (DuplicateLoginsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.verticalScroll(state = rememberScrollState())) {
        Spacer(modifier = Modifier.height(height = 12.dp))
        Text(
            text = stringResource(id = R.string.the_ones_you_choose_become_one_login),
            style = BitwardenTheme.typography.bodyMedium,
            color = BitwardenTheme.colorScheme.text.secondary,
            modifier = Modifier
                .fillMaxWidth()
                .standardHorizontalMargin()
                .padding(horizontal = 16.dp),
        )
        Spacer(modifier = Modifier.height(height = 16.dp))
        BitwardenListHeaderText(
            label = stringResource(id = R.string.logins_to_merge),
            modifier = Modifier
                .fillMaxWidth()
                .standardHorizontalMargin()
                .padding(horizontal = 16.dp),
        )
        Spacer(modifier = Modifier.height(height = 8.dp))
        review.logins.forEachIndexed { index, login ->
            BitwardenSwitch(
                label = login.name,
                subtext = "${login.lastEditedLabel()}\n${login.websites}",
                isChecked = login.isSelected,
                onCheckedChange = {
                    onAction(DuplicateLoginsAction.LoginToggle(loginId = login.id))
                },
                cardStyle = review.logins.toListItemCardStyle(index = index),
                modifier = Modifier
                    .fillMaxWidth()
                    .standardHorizontalMargin(),
            )
        }
        ValueChoices(
            label = stringResource(id = R.string.password_to_keep),
            choices = review.passwords,
            chosen = review.passwordToKeep,
            isVisible = review.isVisible,
            onVisibilityClick = { onAction(DuplicateLoginsAction.VisibilityClick) },
            onChoose = { onAction(DuplicateLoginsAction.PasswordClick(password = it)) },
        )
        ValueChoices(
            label = stringResource(id = R.string.authenticator_key_to_keep),
            choices = review.totps,
            chosen = review.totpToKeep,
            isVisible = review.isVisible,
            onVisibilityClick = { onAction(DuplicateLoginsAction.VisibilityClick) },
            onChoose = { onAction(DuplicateLoginsAction.TotpClick(totp = it)) },
        )
        Spacer(modifier = Modifier.height(height = 24.dp))
        BitwardenFilledButton(
            label = stringResource(id = R.string.merge),
            onClick = { onAction(DuplicateLoginsAction.MergeClick) },
            isEnabled = review.canMerge,
            modifier = Modifier
                .fillMaxWidth()
                .standardHorizontalMargin()
                .testTag(tag = "MergeButton"),
        )
        Spacer(modifier = Modifier.height(height = 16.dp))
        Spacer(modifier = Modifier.navigationBarsPadding())
    }
}

/**
 * Asks which value to keep. Shows nothing when there is only one.
 */
@Suppress("LongMethod")
@Composable
private fun ValueChoices(
    label: String,
    choices: List<Pair<String, DuplicateLoginsState.ReviewLogin>>,
    chosen: String?,
    isVisible: Boolean,
    onVisibilityClick: () -> Unit,
    onChoose: (String) -> Unit,
) {
    if (choices.size < 2) return
    Spacer(modifier = Modifier.height(height = 8.dp))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .standardHorizontalMargin()
            .padding(start = 16.dp),
    ) {
        BitwardenListHeaderText(
            label = label,
            modifier = Modifier.weight(weight = 1f),
        )
        BitwardenStandardIconButton(
            vectorIconRes = if (isVisible) {
                BitwardenDrawable.ic_eye_slash
            } else {
                BitwardenDrawable.ic_eye
            },
            contentDescription = stringResource(
                id = if (isVisible) BitwardenString.hide else BitwardenString.show,
            ),
            onClick = onVisibilityClick,
        )
    }
    choices.forEachIndexed { index, (value, login) ->
        BitwardenSelectionRow(
            text = (if (isVisible) value else MASKED_VALUE).asText(),
            supportingLabel = SupportingLabelData(
                text = "${login.name}\n${login.lastEditedLabel()}",
                color = BitwardenTheme.colorScheme.text.secondary,
            ),
            isSelected = value == chosen,
            onClick = { onChoose(value) },
            modifier = Modifier
                .standardHorizontalMargin()
                .cardStyle(cardStyle = choices.toListItemCardStyle(index = index)),
        )
    }
}

@Composable
private fun DuplicateLoginsState.ReviewLogin.lastEditedLabel(): String =
    stringResource(id = BitwardenString.last_edited, lastEdited)
