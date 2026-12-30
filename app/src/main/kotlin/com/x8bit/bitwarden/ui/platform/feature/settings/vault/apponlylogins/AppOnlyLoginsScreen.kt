package com.x8bit.bitwarden.ui.platform.feature.settings.vault.apponlylogins

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitwarden.ui.platform.base.util.EventsEffect
import com.bitwarden.ui.platform.base.util.standardHorizontalMargin
import com.bitwarden.ui.platform.base.util.toListItemCardStyle
import com.bitwarden.ui.platform.components.appbar.BitwardenTopAppBar
import com.bitwarden.ui.platform.components.button.BitwardenFilledButton
import com.bitwarden.ui.platform.components.content.BitwardenEmptyContent
import com.bitwarden.ui.platform.components.content.BitwardenErrorContent
import com.bitwarden.ui.platform.components.content.BitwardenLoadingContent
import com.bitwarden.ui.platform.components.dialog.BitwardenBasicDialog
import com.bitwarden.ui.platform.components.dialog.BitwardenLoadingDialog
import com.bitwarden.ui.platform.components.scaffold.BitwardenScaffold
import com.bitwarden.ui.platform.components.snackbar.BitwardenSnackbarHost
import com.bitwarden.ui.platform.components.snackbar.model.rememberBitwardenSnackbarHostState
import com.bitwarden.ui.platform.components.toggle.BitwardenSwitch
import com.bitwarden.ui.platform.components.util.rememberVectorPainter
import com.bitwarden.ui.platform.resource.BitwardenDrawable
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.platform.theme.BitwardenTheme
import com.x8bit.bitwarden.R
import com.x8bit.bitwarden.ui.platform.components.dialog.BitwardenMasterPasswordDialog

/**
 * Lists the logins that are only for an app, and adds the app's website to the ones the user
 * confirms.
 */
@Composable
fun AppOnlyLoginsScreen(
    onNavigateBack: () -> Unit,
    viewModel: AppOnlyLoginsViewModel = hiltViewModel(),
) {
    val state by viewModel.stateFlow.collectAsStateWithLifecycle()
    val snackbarHostState = rememberBitwardenSnackbarHostState()
    EventsEffect(viewModel = viewModel) { event ->
        when (event) {
            AppOnlyLoginsEvent.NavigateBack -> onNavigateBack()
            is AppOnlyLoginsEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.data)
        }
    }

    AppOnlyLoginsDialogs(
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
                title = stringResource(id = R.string.app_only_logins),
                scrollBehavior = scrollBehavior,
                navigationIcon = rememberVectorPainter(id = BitwardenDrawable.ic_back),
                navigationIconContentDescription = stringResource(id = BitwardenString.back),
                onNavigationIconClick = { viewModel.trySendAction(AppOnlyLoginsAction.BackClick) },
            )
        },
        snackbarHost = { BitwardenSnackbarHost(bitwardenHostState = snackbarHostState) },
    ) {
        AppOnlyLoginsContent(
            state = state,
            onAction = { viewModel.trySendAction(it) },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun AppOnlyLoginsDialogs(
    dialog: AppOnlyLoginsState.DialogState?,
    onAction: (AppOnlyLoginsAction) -> Unit,
) {
    when (dialog) {
        AppOnlyLoginsState.DialogState.Loading -> {
            BitwardenLoadingDialog(text = stringResource(id = BitwardenString.loading))
        }

        is AppOnlyLoginsState.DialogState.MasterPassword -> {
            BitwardenMasterPasswordDialog(
                onConfirmClick = {
                    onAction(
                        AppOnlyLoginsAction.MasterPasswordSubmit(
                            logins = dialog.logins,
                            password = it,
                        ),
                    )
                },
                onDismissRequest = { onAction(AppOnlyLoginsAction.DismissDialog) },
            )
        }

        is AppOnlyLoginsState.DialogState.Error -> {
            BitwardenBasicDialog(
                title = dialog.title(),
                message = dialog.message(),
                onDismissRequest = { onAction(AppOnlyLoginsAction.DismissDialog) },
            )
        }

        null -> Unit
    }
}

@Composable
private fun AppOnlyLoginsContent(
    state: AppOnlyLoginsState,
    onAction: (AppOnlyLoginsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (val viewState = state.viewState) {
        AppOnlyLoginsState.ViewState.Loading -> BitwardenLoadingContent(modifier = modifier)
        is AppOnlyLoginsState.ViewState.Error -> {
            BitwardenErrorContent(message = viewState.message(), modifier = modifier)
        }

        is AppOnlyLoginsState.ViewState.Content -> {
            if (viewState.logins.isEmpty()) {
                BitwardenEmptyContent(
                    text = stringResource(id = R.string.no_app_only_logins),
                    modifier = modifier,
                )
            } else {
                LoginList(
                    logins = viewState.logins,
                    selectedLogins = state.selectedLogins,
                    onAction = onAction,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
private fun LoginList(
    logins: List<AppOnlyLogin>,
    selectedLogins: List<AppOnlyLogin>,
    onAction: (AppOnlyLoginsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier) {
        item {
            Spacer(modifier = Modifier.height(height = 12.dp))
            Text(
                text = stringResource(id = R.string.add_the_website_of_the_app),
                style = BitwardenTheme.typography.bodyMedium,
                color = BitwardenTheme.colorScheme.text.secondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .standardHorizontalMargin()
                    .padding(horizontal = 16.dp),
            )
            Spacer(modifier = Modifier.height(height = 16.dp))
        }
        itemsIndexed(items = logins, key = { _, login -> login.id }) { index, login ->
            BitwardenSwitch(
                label = login.name,
                subtext = login.details,
                isChecked = login in selectedLogins,
                onCheckedChange = {
                    onAction(AppOnlyLoginsAction.LoginToggle(loginId = login.id))
                },
                cardStyle = logins.toListItemCardStyle(index = index),
                modifier = Modifier
                    .fillMaxWidth()
                    .standardHorizontalMargin(),
            )
        }
        item {
            Spacer(modifier = Modifier.height(height = 24.dp))
            BitwardenFilledButton(
                label = stringResource(id = R.string.add_websites),
                onClick = { onAction(AppOnlyLoginsAction.AddWebsitesClick) },
                isEnabled = selectedLogins.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .standardHorizontalMargin()
                    .testTag(tag = "AddWebsitesButton"),
            )
            Spacer(modifier = Modifier.height(height = 16.dp))
            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }
}

/**
 * The username, if there is one, and the websites that would be added.
 */
private val AppOnlyLogin.details: String
    get() = listOf(
        username,
        websites.joinToString { it.uri.removePrefix("https://") },
    )
        .filter { it.isNotEmpty() }
        .joinToString(separator = "\n")
