package com.x8bit.bitwarden.ui.platform.feature.settings.vault.apponlylogins

import android.os.Build
import androidx.lifecycle.viewModelScope
import com.bitwarden.core.data.manager.dispatcher.DispatcherManager
import com.bitwarden.core.data.repository.model.DataState
import com.bitwarden.core.util.isBuildVersionAtLeast
import com.bitwarden.ui.platform.base.BaseViewModel
import com.bitwarden.ui.platform.components.snackbar.model.BitwardenSnackbarData
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.util.Text
import com.bitwarden.ui.util.asText
import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.DecryptCipherListResult
import com.x8bit.bitwarden.R
import com.x8bit.bitwarden.data.auth.repository.AuthRepository
import com.x8bit.bitwarden.data.auth.repository.model.ValidatePasswordResult
import com.x8bit.bitwarden.data.platform.manager.applink.AppLoginWebsite
import com.x8bit.bitwarden.data.platform.manager.applink.AppWebsiteManager
import com.x8bit.bitwarden.data.vault.manager.model.GetCipherResult
import com.x8bit.bitwarden.data.vault.repository.VaultRepository
import com.x8bit.bitwarden.data.vault.repository.model.UpdateCipherResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Handles [AppOnlyLoginsAction], and launches [AppOnlyLoginsEvent] for the [AppOnlyLoginsScreen].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
@HiltViewModel
class AppOnlyLoginsViewModel @Inject constructor(
    dispatcherManager: DispatcherManager,
    private val appWebsiteManager: AppWebsiteManager,
    private val authRepository: AuthRepository,
    private val vaultRepository: VaultRepository,
) : BaseViewModel<AppOnlyLoginsState, AppOnlyLoginsEvent, AppOnlyLoginsAction>(
    initialState = AppOnlyLoginsState(
        viewState = AppOnlyLoginsState.ViewState.Loading,
        leftOutIds = emptySet(),
        dialog = null,
    ),
) {
    init {
        vaultRepository
            .decryptCipherListResultStateFlow
            .mapLatest { it.toViewState() }
            .flowOn(dispatcherManager.default)
            .onEach { sendAction(AppOnlyLoginsAction.Internal.ViewStateReceive(it)) }
            .launchIn(viewModelScope)
    }

    override fun handleAction(action: AppOnlyLoginsAction) {
        when (action) {
            AppOnlyLoginsAction.BackClick -> sendEvent(AppOnlyLoginsEvent.NavigateBack)
            AppOnlyLoginsAction.DismissDialog -> handleDismissDialog()
            is AppOnlyLoginsAction.LoginToggle -> handleLoginToggle(action)
            AppOnlyLoginsAction.AddWebsitesClick -> handleAddWebsitesClick()
            is AppOnlyLoginsAction.MasterPasswordSubmit -> handleMasterPasswordSubmit(action)
            is AppOnlyLoginsAction.Internal.ViewStateReceive -> handleViewStateReceive(action)
            is AppOnlyLoginsAction.Internal.ValidatePasswordResultReceive -> {
                handleValidatePasswordResultReceive(action)
            }

            is AppOnlyLoginsAction.Internal.AddResultReceive -> handleAddResultReceive(action)
        }
    }

    private fun handleDismissDialog() {
        mutableStateFlow.update { it.copy(dialog = null) }
    }

    private fun handleLoginToggle(action: AppOnlyLoginsAction.LoginToggle) {
        mutableStateFlow.update {
            it.copy(
                leftOutIds = if (action.loginId in it.leftOutIds) {
                    it.leftOutIds - action.loginId
                } else {
                    it.leftOutIds + action.loginId
                },
            )
        }
    }

    private fun handleAddWebsitesClick() {
        if (state.isBusy) return
        val logins = state.selectedLogins.ifEmpty { return }
        val hasMasterPassword = authRepository
            .userStateFlow
            .value
            ?.activeAccount
            ?.hasMasterPassword == true
        if (hasMasterPassword && logins.any { it.needsMasterPassword }) {
            mutableStateFlow.update {
                it.copy(dialog = AppOnlyLoginsState.DialogState.MasterPassword(logins = logins))
            }
        } else {
            addWebsites(logins = logins)
        }
    }

    private fun handleMasterPasswordSubmit(action: AppOnlyLoginsAction.MasterPasswordSubmit) {
        if (state.isBusy) return
        showLoading()
        viewModelScope.launch {
            sendAction(
                AppOnlyLoginsAction.Internal.ValidatePasswordResultReceive(
                    logins = action.logins,
                    result = authRepository.validatePassword(password = action.password),
                ),
            )
        }
    }

    private fun handleViewStateReceive(action: AppOnlyLoginsAction.Internal.ViewStateReceive) {
        mutableStateFlow.update { it.copy(viewState = action.viewState) }
    }

    private fun handleValidatePasswordResultReceive(
        action: AppOnlyLoginsAction.Internal.ValidatePasswordResultReceive,
    ) {
        when (val result = action.result) {
            is ValidatePasswordResult.Error -> {
                Timber.e(result.error, "Couldn't check the master password")
                showError(message = BitwardenString.generic_error_message.asText())
            }

            is ValidatePasswordResult.Success -> {
                if (result.isValid) {
                    addWebsites(logins = action.logins)
                } else {
                    showError(message = BitwardenString.invalid_master_password.asText())
                }
            }
        }
    }

    private fun handleAddResultReceive(action: AppOnlyLoginsAction.Internal.AddResultReceive) {
        if (action.isEveryLoginChanged) {
            mutableStateFlow.update { it.copy(dialog = null) }
            sendEvent(
                AppOnlyLoginsEvent.ShowSnackbar(
                    data = BitwardenSnackbarData(message = R.string.websites_added.asText()),
                ),
            )
        } else {
            showError(
                title = R.string.could_not_add_every_website.asText(),
                message = R.string.the_logins_still_listed_were_not_changed.asText(),
            )
        }
    }

    private fun addWebsites(logins: List<AppOnlyLogin>) {
        showLoading()
        viewModelScope.launch {
            // Try every login, even after one fails.
            val failures = logins.count { !addWebsites(login = it) }
            sendAction(
                AppOnlyLoginsAction.Internal.AddResultReceive(isEveryLoginChanged = failures == 0),
            )
        }
    }

    /**
     * Returns whether the websites are saved. The server refuses the change if another device has
     * changed the login since this one last synced.
     */
    private suspend fun addWebsites(login: AppOnlyLogin): Boolean {
        val current = when (val result = vaultRepository.getCipher(cipherId = login.id)) {
            is GetCipherResult.Success -> result.cipherView
            GetCipherResult.CipherNotFound -> {
                Timber.w("An app-only login is no longer in the vault")
                return false
            }

            is GetCipherResult.Failure -> {
                Timber.e(result.error, "Couldn't decrypt an app-only login")
                return false
            }
        }
        val updated = current.withWebsitesOrNull(appOnlyLogin = login)
        if (updated == null) {
            Timber.w("An app-only login has changed, so its website wasn't added")
            return false
        }
        val result = vaultRepository.updateCipher(cipherId = login.id, cipherView = updated)
        if (result is UpdateCipherResult.Error) {
            Timber.e(result.error, "Couldn't add a website to an app-only login")
        }
        return result is UpdateCipherResult.Success
    }

    private fun DataState<DecryptCipherListResult>.toViewState(): AppOnlyLoginsState.ViewState {
        val items = data?.successes
        return when {
            !isBuildVersionAtLeast(Build.VERSION_CODES.S) -> {
                AppOnlyLoginsState.ViewState.Error(
                    message = R.string.this_needs_android_12_or_newer.asText(),
                )
            }

            items != null -> {
                AppOnlyLoginsState.ViewState.Content(logins = items.findAppOnlyLogins())
            }

            this is DataState.Error || this is DataState.NoNetwork -> {
                AppOnlyLoginsState.ViewState.Error(
                    message = BitwardenString.generic_error_message.asText(),
                )
            }

            else -> AppOnlyLoginsState.ViewState.Loading
        }
    }

    private fun List<CipherListView>.findAppOnlyLogins(): List<AppOnlyLogin> {
        val websites = mutableMapOf<String, List<AppLoginWebsite>>()
        return this
            .mapNotNull { item ->
                item.toAppOnlyLoginOrNull { packageName ->
                    websites.getOrPut(packageName) {
                        appWebsiteManager.getLoginWebsites(packageName = packageName)
                    }
                }
            }
            .sortedBy { it.name.lowercase() }
    }

    private fun showLoading() {
        mutableStateFlow.update { it.copy(dialog = AppOnlyLoginsState.DialogState.Loading) }
    }

    private fun showError(
        message: Text,
        title: Text = BitwardenString.an_error_has_occurred.asText(),
    ) {
        mutableStateFlow.update {
            it.copy(
                dialog = AppOnlyLoginsState.DialogState.Error(title = title, message = message),
            )
        }
    }
}

/**
 * Models the state of the [AppOnlyLoginsScreen].
 *
 * @property viewState The list of logins.
 * @property leftOutIds The IDs of the logins the user turned off.
 * @property dialog The dialog to show, if any.
 */
data class AppOnlyLoginsState(
    val viewState: ViewState,
    val leftOutIds: Set<String>,
    val dialog: DialogState?,
) {
    /**
     * Whether something is in progress, so another action must not start.
     */
    val isBusy: Boolean get() = dialog is DialogState.Loading

    /**
     * The logins to add websites to.
     */
    val selectedLogins: List<AppOnlyLogin>
        get() = (viewState as? ViewState.Content)
            ?.logins
            .orEmpty()
            .filter { it.id !in leftOutIds }

    /**
     * Models the list of logins.
     */
    sealed class ViewState {
        /**
         * The vault is loading.
         */
        data object Loading : ViewState()

        /**
         * The logins can't be shown.
         */
        data class Error(val message: Text) : ViewState()

        /**
         * The logins that were found.
         */
        data class Content(val logins: List<AppOnlyLogin>) : ViewState()
    }

    /**
     * Models the dialogs.
     */
    sealed class DialogState {
        /**
         * Something is in progress.
         */
        data object Loading : DialogState()

        /**
         * Asks for the master password, because one of the [logins] needs it.
         */
        data class MasterPassword(val logins: List<AppOnlyLogin>) : DialogState()

        /**
         * Something went wrong.
         */
        data class Error(val title: Text, val message: Text) : DialogState()
    }
}

/**
 * Models events for the [AppOnlyLoginsScreen].
 */
sealed class AppOnlyLoginsEvent {
    /**
     * Navigate back.
     */
    data object NavigateBack : AppOnlyLoginsEvent()

    /**
     * Show a snackbar with the given [data].
     */
    data class ShowSnackbar(val data: BitwardenSnackbarData) : AppOnlyLoginsEvent()
}

/**
 * Models actions for the [AppOnlyLoginsScreen].
 */
sealed class AppOnlyLoginsAction {
    /**
     * The user went back.
     */
    data object BackClick : AppOnlyLoginsAction()

    /**
     * The user closed a dialog.
     */
    data object DismissDialog : AppOnlyLoginsAction()

    /**
     * The user turned a login on or off.
     */
    data class LoginToggle(val loginId: String) : AppOnlyLoginsAction()

    /**
     * The user chose to add the websites.
     */
    data object AddWebsitesClick : AppOnlyLoginsAction()

    /**
     * The user entered the master password to change the [logins].
     */
    data class MasterPasswordSubmit(
        val logins: List<AppOnlyLogin>,
        val password: String,
    ) : AppOnlyLoginsAction()

    /**
     * Models actions the view model sends itself.
     */
    sealed class Internal : AppOnlyLoginsAction() {
        /**
         * The logins were worked out again.
         */
        data class ViewStateReceive(
            val viewState: AppOnlyLoginsState.ViewState,
        ) : Internal()

        /**
         * The master password was checked.
         */
        data class ValidatePasswordResultReceive(
            val logins: List<AppOnlyLogin>,
            val result: ValidatePasswordResult,
        ) : Internal()

        /**
         * Every login was tried.
         */
        data class AddResultReceive(val isEveryLoginChanged: Boolean) : Internal()
    }
}
