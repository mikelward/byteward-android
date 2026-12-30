package com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins

import androidx.lifecycle.viewModelScope
import com.bitwarden.core.data.manager.dispatcher.DispatcherManager
import com.bitwarden.core.data.repository.model.DataState
import com.bitwarden.core.data.util.toFormattedDateStyle
import com.bitwarden.ui.platform.base.BaseViewModel
import com.bitwarden.ui.platform.components.snackbar.model.BitwardenSnackbarData
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.util.Text
import com.bitwarden.ui.util.asText
import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherRepromptType
import com.bitwarden.vault.CipherView
import com.bitwarden.vault.DecryptCipherListResult
import com.x8bit.bitwarden.R
import com.x8bit.bitwarden.data.auth.repository.AuthRepository
import com.x8bit.bitwarden.data.auth.repository.model.ValidatePasswordResult
import com.x8bit.bitwarden.data.platform.manager.ResourceCacheManager
import com.x8bit.bitwarden.data.platform.util.getDomainOrNull
import com.x8bit.bitwarden.data.platform.util.getHostWithPortOrNull
import com.x8bit.bitwarden.data.vault.manager.model.GetCipherResult
import com.x8bit.bitwarden.data.vault.manager.model.SyncVaultDataResult
import com.x8bit.bitwarden.data.vault.repository.VaultRepository
import com.x8bit.bitwarden.data.vault.repository.model.DeleteCipherResult
import com.x8bit.bitwarden.data.vault.repository.model.UpdateCipherResult
import com.x8bit.bitwarden.ui.platform.manager.resource.ResourceManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Clock
import java.time.format.FormatStyle
import javax.inject.Inject

/**
 * Handles [DuplicateLoginsAction], and launches [DuplicateLoginsEvent] for the
 * [DuplicateLoginsScreen].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
@HiltViewModel
class DuplicateLoginsViewModel @Inject constructor(
    dispatcherManager: DispatcherManager,
    private val authRepository: AuthRepository,
    private val clock: Clock,
    private val resourceCacheManager: ResourceCacheManager,
    private val resourceManager: ResourceManager,
    private val vaultRepository: VaultRepository,
) : BaseViewModel<DuplicateLoginsState, DuplicateLoginsEvent, DuplicateLoginsAction>(
    initialState = DuplicateLoginsState(
        viewState = DuplicateLoginsState.ViewState.Loading,
        review = null,
        dialog = null,
    ),
) {
    init {
        vaultRepository
            .decryptCipherListResultStateFlow
            .mapLatest { it.toViewState() }
            .flowOn(dispatcherManager.default)
            .onEach { sendAction(DuplicateLoginsAction.Internal.ViewStateReceive(it)) }
            .launchIn(viewModelScope)
    }

    override fun handleAction(action: DuplicateLoginsAction) {
        when (action) {
            DuplicateLoginsAction.BackClick -> handleBackClick()
            DuplicateLoginsAction.DismissDialog -> handleDismissDialog()
            is DuplicateLoginsAction.GroupClick -> handleGroupClick(action)
            is DuplicateLoginsAction.MasterPasswordSubmit -> handleMasterPasswordSubmit(action)
            is DuplicateLoginsAction.LoginToggle -> handleLoginToggle(action)
            is DuplicateLoginsAction.PasswordClick -> handlePasswordClick(action)
            is DuplicateLoginsAction.TotpClick -> handleTotpClick(action)
            DuplicateLoginsAction.VisibilityClick -> handleVisibilityClick()
            DuplicateLoginsAction.MergeClick -> handleMergeClick()
            is DuplicateLoginsAction.Internal -> handleInternalAction(action)
        }
    }

    private fun handleInternalAction(action: DuplicateLoginsAction.Internal) {
        when (action) {
            is DuplicateLoginsAction.Internal.ViewStateReceive -> {
                mutableStateFlow.update { it.copy(viewState = action.viewState) }
            }

            is DuplicateLoginsAction.Internal.LoginsReceive -> handleLoginsReceive(action)
            is DuplicateLoginsAction.Internal.ValidatePasswordResultReceive -> {
                handleValidatePasswordResultReceive(action)
            }

            is DuplicateLoginsAction.Internal.MergeResultReceive -> {
                handleMergeResultReceive(action)
            }
        }
    }

    private fun handleBackClick() {
        if (state.review == null) {
            sendEvent(DuplicateLoginsEvent.NavigateBack)
        } else {
            mutableStateFlow.update { it.copy(review = null) }
        }
    }

    private fun handleDismissDialog() {
        mutableStateFlow.update { it.copy(dialog = null) }
    }

    private fun handleGroupClick(action: DuplicateLoginsAction.GroupClick) {
        if (state.isBusy) return
        loadLogins(group = action.group)
    }

    private fun handleMasterPasswordSubmit(action: DuplicateLoginsAction.MasterPasswordSubmit) {
        if (state.isBusy) return
        showLoading()
        viewModelScope.launch {
            sendAction(
                DuplicateLoginsAction.Internal.ValidatePasswordResultReceive(
                    review = action.review,
                    result = authRepository.validatePassword(password = action.password),
                ),
            )
        }
    }

    private fun handleLoginToggle(action: DuplicateLoginsAction.LoginToggle) {
        updateReview { review ->
            review.copy(
                logins = review.logins.map {
                    if (it.id == action.loginId) it.copy(isSelected = !it.isSelected) else it
                },
            )
        }
    }

    private fun handlePasswordClick(action: DuplicateLoginsAction.PasswordClick) {
        updateReview { it.copy(chosenPassword = action.password) }
    }

    private fun handleTotpClick(action: DuplicateLoginsAction.TotpClick) {
        updateReview { it.copy(chosenTotp = action.totp) }
    }

    private fun handleVisibilityClick() {
        updateReview { it.copy(isVisible = !it.isVisible) }
    }

    private fun handleMergeClick() {
        if (state.isBusy) return
        val review = state.review?.takeIf { it.canMerge } ?: return
        showLoading()
        viewModelScope.launch {
            sendAction(
                DuplicateLoginsAction.Internal.MergeResultReceive(result = merge(review = review)),
            )
        }
    }

    private fun handleLoginsReceive(action: DuplicateLoginsAction.Internal.LoginsReceive) {
        val logins = action.logins
        if (logins == null) {
            showError(message = R.string.could_not_open_these_logins.asText())
            return
        }
        if (!logins.canStillBeMerged()) {
            showError(message = R.string.these_logins_have_changed.asText())
            return
        }
        val review = DuplicateLoginsState.Review(
            group = action.group,
            logins = logins.map { it.toReviewLogin() },
            chosenPassword = null,
            chosenTotp = null,
            isVisible = false,
        )
        val hasMasterPassword = authRepository
            .userStateFlow
            .value
            ?.activeAccount
            ?.hasMasterPassword == true
        if (hasMasterPassword && logins.any { it.reprompt == CipherRepromptType.PASSWORD }) {
            mutableStateFlow.update {
                it.copy(dialog = DuplicateLoginsState.DialogState.MasterPassword(review = review))
            }
        } else {
            mutableStateFlow.update { it.copy(review = review, dialog = null) }
        }
    }

    private fun handleValidatePasswordResultReceive(
        action: DuplicateLoginsAction.Internal.ValidatePasswordResultReceive,
    ) {
        when (val result = action.result) {
            is ValidatePasswordResult.Error -> {
                showError(message = BitwardenString.generic_error_message.asText())
            }

            is ValidatePasswordResult.Success -> {
                if (result.isValid) {
                    mutableStateFlow.update { it.copy(review = action.review, dialog = null) }
                } else {
                    showError(message = BitwardenString.invalid_master_password.asText())
                }
            }
        }
    }

    private fun handleMergeResultReceive(
        action: DuplicateLoginsAction.Internal.MergeResultReceive,
    ) {
        when (val result = action.result) {
            MergeResult.Success -> {
                mutableStateFlow.update { it.copy(review = null, dialog = null) }
                sendEvent(
                    DuplicateLoginsEvent.ShowSnackbar(
                        data = BitwardenSnackbarData(message = R.string.logins_merged.asText()),
                    ),
                )
            }

            MergeResult.LoginsChanged -> {
                mutableStateFlow.update { it.copy(review = null) }
                showError(message = R.string.these_logins_have_changed.asText())
            }

            MergeResult.NotTrashed -> {
                mutableStateFlow.update { it.copy(review = null) }
                showError(message = R.string.some_extra_copies_are_not_in_the_trash.asText())
            }

            is MergeResult.NotMerged -> {
                showError(
                    message = result.message?.asText()
                        ?: BitwardenString.generic_error_message.asText(),
                    title = R.string.could_not_merge_the_logins.asText(),
                )
            }
        }
    }

    private fun loadLogins(group: DuplicateLoginGroup) {
        showLoading()
        viewModelScope.launch {
            sendAction(
                DuplicateLoginsAction.Internal.LoginsReceive(
                    group = group,
                    logins = group
                        .loginIds
                        .mapNotNull { getLoginOrNull(id = it) }
                        .takeIf { it.size == group.loginIds.size },
                ),
            )
        }
    }

    private suspend fun merge(review: DuplicateLoginsState.Review): MergeResult {
        val reviewed = review.selectedLogins.map { it.cipher }
        // Another device may have changed or trashed one of these since they were opened, so get
        // the server's copies. The trash request alone wouldn't notice a change.
        val syncResult = vaultRepository.syncForResult(forced = true)
        if (syncResult is SyncVaultDataResult.Error) {
            Timber.e(syncResult.throwable, "Couldn't sync before merging logins")
            return MergeResult.NotMerged(message = null)
        }
        val current = reviewed.mapNotNull { getLoginOrNull(id = it.id.orEmpty()) }
        val isUnchanged = current.map { it.revisionDate } == reviewed.map { it.revisionDate }
        if (!isUnchanged || !current.canStillBeMerged()) return MergeResult.LoginsChanged

        val merged = reviewed.mergeLogins(
            password = review.passwordToKeep,
            totp = review.totpToKeep,
            oldTotpName = resourceManager.getString(resId = R.string.old_authenticator_key),
            now = clock.instant(),
        )
        val result = vaultRepository.updateCipher(
            cipherId = merged.keep.id.orEmpty(),
            cipherView = merged.keep,
        )
        if (result is UpdateCipherResult.Error) {
            Timber.e(result.error, "Couldn't save the merged login")
            return MergeResult.NotMerged(message = result.errorMessage)
        }
        // The extra copies go only once everything in them is saved.
        val failures = merged.extras.count { extra ->
            val deleteResult = vaultRepository.softDeleteCipher(
                cipherId = extra.id.orEmpty(),
                cipherView = extra,
            )
            if (deleteResult is DeleteCipherResult.Error) {
                Timber.e(deleteResult.error, "Couldn't move an extra login to the trash")
            }
            deleteResult is DeleteCipherResult.Error
        }
        return if (failures == 0) MergeResult.Success else MergeResult.NotTrashed
    }

    private suspend fun getLoginOrNull(id: String): CipherView? =
        when (val result = vaultRepository.getCipher(cipherId = id)) {
            is GetCipherResult.Success -> result.cipherView
            GetCipherResult.CipherNotFound -> {
                Timber.w("A duplicate login is no longer in the vault")
                null
            }

            is GetCipherResult.Failure -> {
                Timber.e(result.error, "Couldn't decrypt a duplicate login")
                null
            }
        }

    private suspend fun DataState<DecryptCipherListResult>.toViewState():
        DuplicateLoginsState.ViewState {
        val items = data?.successes
        return when {
            items != null -> {
                DuplicateLoginsState.ViewState.Content(groups = items.findDuplicateLogins())
            }

            this is DataState.Error || this is DataState.NoNetwork -> {
                DuplicateLoginsState.ViewState.Error(
                    message = BitwardenString.generic_error_message.asText(),
                )
            }

            else -> DuplicateLoginsState.ViewState.Loading
        }
    }

    private suspend fun List<CipherListView>.findDuplicateLogins(): List<DuplicateLoginGroup> {
        val (named, unnamed) = this
            .mapNotNull { item ->
                item.toDuplicateLoginCandidateOrNull(
                    domainOf = { it.getDomainOrNull(resourceCacheManager = resourceCacheManager) },
                    hostOf = { it.getHostWithPortOrNull() },
                )
            }
            .partition { it.username.isNotEmpty() }
        // Without a username only the password can tell accounts apart, and the list doesn't have
        // it, so decrypt just the logins that share a website.
        val sharedSites = unnamed
            .flatMap { it.sites }
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
        val unnamedWithPasswords = unnamed
            .filter { login -> login.sites.any { it in sharedSites } }
            .map { it.copy(password = getLoginOrNull(id = it.id)?.login?.password) }
        return (named + unnamedWithPasswords).toDuplicateLoginGroups()
    }

    private fun CipherView.toReviewLogin(): DuplicateLoginsState.ReviewLogin =
        DuplicateLoginsState.ReviewLogin(
            cipher = this,
            lastEdited = revisionDate.toFormattedDateStyle(
                dateStyle = FormatStyle.MEDIUM,
                clock = clock,
            ),
            isSelected = true,
        )

    private fun updateReview(
        block: (DuplicateLoginsState.Review) -> DuplicateLoginsState.Review,
    ) {
        mutableStateFlow.update { it.copy(review = it.review?.let(block)) }
    }

    private fun showLoading() {
        mutableStateFlow.update { it.copy(dialog = DuplicateLoginsState.DialogState.Loading) }
    }

    private fun showError(
        message: Text,
        title: Text = BitwardenString.an_error_has_occurred.asText(),
    ) {
        mutableStateFlow.update {
            it.copy(
                dialog = DuplicateLoginsState.DialogState.Error(title = title, message = message),
            )
        }
    }
}

/**
 * Models the state of the [DuplicateLoginsScreen].
 *
 * @property viewState The list of duplicates.
 * @property review The group being looked at, or null when the list is shown.
 * @property dialog The dialog to show, if any.
 */
data class DuplicateLoginsState(
    val viewState: ViewState,
    val review: Review?,
    val dialog: DialogState?,
) {
    /**
     * Whether something is in progress, so another action must not start.
     */
    val isBusy: Boolean get() = dialog is DialogState.Loading

    /**
     * Models the list of duplicates.
     */
    sealed class ViewState {
        /**
         * The vault is loading.
         */
        data object Loading : ViewState()

        /**
         * The vault couldn't be read.
         */
        data class Error(val message: Text) : ViewState()

        /**
         * The duplicates that were found.
         */
        data class Content(val groups: List<DuplicateLoginGroup>) : ViewState()
    }

    /**
     * A group being looked at before it's merged.
     *
     * @property group The group.
     * @property logins The logins in the group.
     * @property chosenPassword The password the user chose, if any.
     * @property chosenTotp The authenticator key the user chose, if any.
     * @property isVisible Whether passwords and authenticator keys are shown.
     */
    data class Review(
        val group: DuplicateLoginGroup,
        val logins: List<ReviewLogin>,
        val chosenPassword: String?,
        val chosenTotp: String?,
        val isVisible: Boolean,
    ) {
        /**
         * The logins that will be merged.
         */
        val selectedLogins: List<ReviewLogin> get() = logins.filter { it.isSelected }

        /**
         * The different passwords, each with a login that has it.
         */
        val passwords: List<Pair<String, ReviewLogin>>
            get() = selectedLogins.distinctValues { it.password }

        /**
         * The different authenticator keys, each with a login that has it.
         */
        val totps: List<Pair<String, ReviewLogin>>
            get() = selectedLogins.distinctValues { it.totp }

        /**
         * The password for the merged login: the only one there is, or the one the user chose.
         */
        val passwordToKeep: String? get() = passwords.valueToKeep(chosen = chosenPassword)

        /**
         * The authenticator key for the merged login: the only one there is, or the one the user
         * chose.
         */
        val totpToKeep: String? get() = totps.valueToKeep(chosen = chosenTotp)

        /**
         * Whether there's something to merge and nothing left to choose.
         */
        val canMerge: Boolean
            get() = selectedLogins.size > 1 &&
                (passwords.isEmpty() || passwordToKeep != null) &&
                (totps.isEmpty() || totpToKeep != null)

        private fun List<ReviewLogin>.distinctValues(
            value: (ReviewLogin) -> String?,
        ): List<Pair<String, ReviewLogin>> =
            this
                .mapNotNull { login -> value(login)?.ifEmpty { null }?.let { it to login } }
                .distinctBy { (value, _) -> value }

        private fun List<Pair<String, ReviewLogin>>.valueToKeep(chosen: String?): String? =
            this.singleOrNull()?.first
                ?: this.firstOrNull { (value, _) -> value == chosen }?.first
    }

    /**
     * A login in a [Review].
     *
     * @property cipher The login.
     * @property lastEdited The date the login was last changed.
     * @property isSelected Whether to merge this login.
     */
    data class ReviewLogin(
        val cipher: CipherView,
        val lastEdited: String,
        val isSelected: Boolean,
    ) {
        val id: String get() = cipher.id.orEmpty()
        val name: String get() = cipher.name
        val password: String? get() = cipher.login?.password
        val totp: String? get() = cipher.login?.totp
        val websites: String
            get() = cipher
                .login
                ?.uris
                .orEmpty()
                .mapNotNull { it.uri?.removePrefix("https://")?.removeSuffix("/") }
                .joinToString()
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
         * Asks for the master password, because one of the logins needs it.
         */
        data class MasterPassword(val review: Review) : DialogState()

        /**
         * Something went wrong.
         */
        data class Error(val title: Text, val message: Text) : DialogState()
    }
}

/**
 * Models events for the [DuplicateLoginsScreen].
 */
sealed class DuplicateLoginsEvent {
    /**
     * Navigate back.
     */
    data object NavigateBack : DuplicateLoginsEvent()

    /**
     * Show a snackbar with the given [data].
     */
    data class ShowSnackbar(val data: BitwardenSnackbarData) : DuplicateLoginsEvent()
}

/**
 * Models actions for the [DuplicateLoginsScreen].
 */
sealed class DuplicateLoginsAction {
    /**
     * The user went back.
     */
    data object BackClick : DuplicateLoginsAction()

    /**
     * The user closed a dialog.
     */
    data object DismissDialog : DuplicateLoginsAction()

    /**
     * The user opened a group of duplicates.
     */
    data class GroupClick(val group: DuplicateLoginGroup) : DuplicateLoginsAction()

    /**
     * The user entered the master password to open the [review].
     */
    data class MasterPasswordSubmit(
        val review: DuplicateLoginsState.Review,
        val password: String,
    ) : DuplicateLoginsAction()

    /**
     * The user added a login to the merge, or took it out.
     */
    data class LoginToggle(val loginId: String) : DuplicateLoginsAction()

    /**
     * The user chose the password to keep.
     */
    data class PasswordClick(val password: String) : DuplicateLoginsAction()

    /**
     * The user chose the authenticator key to keep.
     */
    data class TotpClick(val totp: String) : DuplicateLoginsAction()

    /**
     * The user showed or hid the passwords and authenticator keys.
     */
    data object VisibilityClick : DuplicateLoginsAction()

    /**
     * The user confirmed the merge.
     */
    data object MergeClick : DuplicateLoginsAction()

    /**
     * Models actions the view model sends itself.
     */
    sealed class Internal : DuplicateLoginsAction() {
        /**
         * The duplicates were worked out again.
         */
        data class ViewStateReceive(
            val viewState: DuplicateLoginsState.ViewState,
        ) : Internal()

        /**
         * The logins in a group were decrypted, or null when one of them couldn't be.
         */
        data class LoginsReceive(
            val group: DuplicateLoginGroup,
            val logins: List<CipherView>?,
        ) : Internal()

        /**
         * The master password was checked.
         */
        data class ValidatePasswordResultReceive(
            val review: DuplicateLoginsState.Review,
            val result: ValidatePasswordResult,
        ) : Internal()

        /**
         * The merge finished.
         */
        data class MergeResultReceive(val result: MergeResult) : Internal()
    }
}

/**
 * Models the result of merging a group.
 */
sealed class MergeResult {
    /**
     * The logins are now one login.
     */
    data object Success : MergeResult()

    /**
     * A login changed after the user looked at it. Nothing was merged.
     */
    data object LoginsChanged : MergeResult()

    /**
     * The merged login is saved, but an extra copy is still in the vault.
     */
    data object NotTrashed : MergeResult()

    /**
     * The merged login couldn't be saved. The extra copies weren't touched.
     */
    data class NotMerged(val message: String?) : MergeResult()
}
