package com.x8bit.bitwarden.ui.platform.feature.settings.vault.apponlylogins

import android.os.Build
import app.cash.turbine.test
import com.bitwarden.core.data.manager.dispatcher.FakeDispatcherManager
import com.bitwarden.core.data.repository.model.DataState
import com.bitwarden.core.util.isBuildVersionAtLeast
import com.bitwarden.ui.platform.base.BaseViewModelTest
import com.bitwarden.ui.platform.components.snackbar.model.BitwardenSnackbarData
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.util.asText
import com.bitwarden.vault.CipherListViewType
import com.bitwarden.vault.CipherRepromptType
import com.bitwarden.vault.DecryptCipherListResult
import com.bitwarden.vault.LoginUriView
import com.x8bit.bitwarden.R
import com.x8bit.bitwarden.data.auth.repository.AuthRepository
import com.x8bit.bitwarden.data.auth.repository.model.ValidatePasswordResult
import com.x8bit.bitwarden.data.platform.manager.applink.AppLoginWebsite
import com.x8bit.bitwarden.data.platform.manager.applink.AppWebsiteManager
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginView
import com.x8bit.bitwarden.data.vault.manager.model.GetCipherResult
import com.x8bit.bitwarden.data.vault.repository.VaultRepository
import com.x8bit.bitwarden.data.vault.repository.model.UpdateCipherResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class AppOnlyLoginsViewModelTest : BaseViewModelTest() {
    private val vaultStateFlow =
        MutableStateFlow<DataState<DecryptCipherListResult>>(DataState.Loading)
    private val vaultRepository = mockk<VaultRepository> {
        every { decryptCipherListResultStateFlow } returns vaultStateFlow
        coEvery { updateCipher(any(), any()) } returns UpdateCipherResult.Success
    }
    private val authRepository = mockk<AuthRepository> {
        every { userStateFlow } returns MutableStateFlow(
            mockk {
                every { activeAccount } returns mockk {
                    every { hasMasterPassword } returns true
                }
            },
        )
    }
    private val appWebsiteManager = mockk<AppWebsiteManager> {
        every { getLoginWebsites(packageName = "com.example.app") } returns listOf(WEBSITE)
    }

    @BeforeEach
    fun setup() {
        mockkStatic(::isBuildVersionAtLeast)
        every { isBuildVersionAtLeast(Build.VERSION_CODES.S) } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(::isBuildVersionAtLeast)
    }

    @Test
    fun `vault updates should update the list of logins`() = runTest {
        val viewModel = createViewModel()
        assertEquals(AppOnlyLoginsState.ViewState.Loading, viewModel.stateFlow.value.viewState)

        vaultStateFlow.value = DataState.Error(error = IllegalStateException())
        assertEquals(
            AppOnlyLoginsState.ViewState.Error(
                message = BitwardenString.generic_error_message.asText(),
            ),
            viewModel.stateFlow.value.viewState,
        )

        setVault(2, 1)
        assertEquals(
            AppOnlyLoginsState.ViewState.Content(logins = listOf(login(1), login(2))),
            viewModel.stateFlow.value.viewState,
        )
    }

    @Test
    fun `Android 11 and older should say what is needed`() = runTest {
        every { isBuildVersionAtLeast(Build.VERSION_CODES.S) } returns false
        setVault(1)

        assertEquals(
            AppOnlyLoginsState.ViewState.Error(
                message = R.string.this_needs_android_12_or_newer.asText(),
            ),
            createViewModel().stateFlow.value.viewState,
        )
    }

    @Test
    fun `BackClick should emit NavigateBack`() = runTest {
        val viewModel = createViewModel()
        viewModel.eventFlow.test {
            viewModel.trySendAction(AppOnlyLoginsAction.BackClick)
            assertEquals(AppOnlyLoginsEvent.NavigateBack, awaitItem())
        }
    }

    @Test
    fun `AddWebsitesClick should save only the logins that are on`() = runTest {
        setVault(1, 2, 3)
        val viewModel = createViewModel()
        viewModel.trySendAction(AppOnlyLoginsAction.LoginToggle(loginId = "mockId-2"))
        viewModel.trySendAction(AppOnlyLoginsAction.LoginToggle(loginId = "mockId-3"))
        viewModel.trySendAction(AppOnlyLoginsAction.LoginToggle(loginId = "mockId-3"))

        viewModel.eventFlow.test {
            viewModel.trySendAction(AppOnlyLoginsAction.AddWebsitesClick)
            assertEquals(
                AppOnlyLoginsEvent.ShowSnackbar(
                    data = BitwardenSnackbarData(message = R.string.websites_added.asText()),
                ),
                awaitItem(),
            )
        }

        assertNull(viewModel.stateFlow.value.dialog)
        listOf("mockId-1", "mockId-3").forEach { id ->
            coVerify(exactly = 1) {
                vaultRepository.updateCipher(
                    cipherId = id,
                    cipherView = match { cipher ->
                        cipher.login?.uris?.map { it.uri } == listOf(APP_URI, WEBSITE.uri)
                    },
                )
            }
        }
        coVerify(exactly = 0) { vaultRepository.updateCipher("mockId-2", any()) }
    }

    @Test
    fun `AddWebsitesClick should do nothing when every login is off`() = runTest {
        setVault(1)
        val viewModel = createViewModel()
        viewModel.trySendAction(AppOnlyLoginsAction.LoginToggle(loginId = "mockId-1"))

        viewModel.trySendAction(AppOnlyLoginsAction.AddWebsitesClick)

        assertNull(viewModel.stateFlow.value.dialog)
        coVerify(exactly = 0) { vaultRepository.updateCipher(any(), any()) }
    }

    @Test
    fun `AddWebsitesClick should try the other logins when one fails`() = runTest {
        setVault(1, 2, 3, 4)
        coEvery {
            vaultRepository.getCipher(cipherId = "mockId-1")
        } returns GetCipherResult.CipherNotFound
        coEvery {
            vaultRepository.getCipher(cipherId = "mockId-2")
        } returns GetCipherResult.Failure(error = IllegalStateException())
        coEvery {
            vaultRepository.updateCipher(cipherId = "mockId-3", cipherView = any())
        } returns UpdateCipherResult.Error(error = null, errorMessage = "Out of date")
        val viewModel = createViewModel()

        viewModel.trySendAction(AppOnlyLoginsAction.AddWebsitesClick)

        assertEquals(COULD_NOT_ADD, viewModel.stateFlow.value.dialog)
        coVerify(exactly = 1) { vaultRepository.updateCipher("mockId-4", any()) }

        viewModel.trySendAction(AppOnlyLoginsAction.DismissDialog)
        assertNull(viewModel.stateFlow.value.dialog)
    }

    @Test
    fun `AddWebsitesClick should not change a login that has a website now`() = runTest {
        setVault(1)
        coEvery {
            vaultRepository.getCipher(cipherId = "mockId-1")
        } returns GetCipherResult.Success(cipherView = createMockCipherView(number = 1))
        val viewModel = createViewModel()

        viewModel.trySendAction(AppOnlyLoginsAction.AddWebsitesClick)

        assertEquals(COULD_NOT_ADD, viewModel.stateFlow.value.dialog)
        coVerify(exactly = 0) { vaultRepository.updateCipher(any(), any()) }
    }

    @Test
    fun `AddWebsitesClick should do nothing while already adding`() = runTest {
        setVault(1)
        val update = CompletableDeferred<UpdateCipherResult>()
        coEvery { vaultRepository.updateCipher(any(), any()) } coAnswers { update.await() }
        val viewModel = createViewModel()

        viewModel.trySendAction(AppOnlyLoginsAction.AddWebsitesClick)
        viewModel.trySendAction(AppOnlyLoginsAction.AddWebsitesClick)
        update.complete(UpdateCipherResult.Success)

        coVerify(exactly = 1) { vaultRepository.updateCipher(any(), any()) }
    }

    @Test
    fun `AddWebsitesClick should ask for the master password when a login needs it`() = runTest {
        coEvery {
            authRepository.validatePassword(password = "broken")
        } returns ValidatePasswordResult.Error(error = IllegalStateException())
        coEvery {
            authRepository.validatePassword(password = "wrong")
        } returns ValidatePasswordResult.Success(isValid = false)
        coEvery {
            authRepository.validatePassword(password = "right")
        } returns ValidatePasswordResult.Success(isValid = true)
        setVault(1, reprompt = CipherRepromptType.PASSWORD)
        val viewModel = createViewModel()
        val logins = listOf(login(1).copy(needsMasterPassword = true))

        viewModel.trySendAction(AppOnlyLoginsAction.AddWebsitesClick)
        assertEquals(
            AppOnlyLoginsState.DialogState.MasterPassword(logins = logins),
            viewModel.stateFlow.value.dialog,
        )

        viewModel.trySendAction(AppOnlyLoginsAction.MasterPasswordSubmit(logins, "broken"))
        assertEquals(
            BitwardenString.generic_error_message.asText(),
            viewModel.errorMessage(),
        )
        viewModel.trySendAction(AppOnlyLoginsAction.MasterPasswordSubmit(logins, "wrong"))
        assertEquals(BitwardenString.invalid_master_password.asText(), viewModel.errorMessage())
        coVerify(exactly = 0) { vaultRepository.updateCipher(any(), any()) }

        viewModel.trySendAction(AppOnlyLoginsAction.MasterPasswordSubmit(logins, "right"))
        assertNull(viewModel.stateFlow.value.dialog)
        coVerify(exactly = 1) { vaultRepository.updateCipher("mockId-1", any()) }
    }

    private fun AppOnlyLoginsViewModel.errorMessage() =
        (stateFlow.value.dialog as? AppOnlyLoginsState.DialogState.Error)?.message

    private fun createViewModel(): AppOnlyLoginsViewModel =
        AppOnlyLoginsViewModel(
            dispatcherManager = FakeDispatcherManager(),
            appWebsiteManager = appWebsiteManager,
            authRepository = authRepository,
            vaultRepository = vaultRepository,
        )

    private fun setVault(
        vararg numbers: Int,
        reprompt: CipherRepromptType = CipherRepromptType.NONE,
    ) {
        val uris = listOf(LoginUriView(uri = APP_URI, match = null, uriChecksum = null))
        numbers.forEach { number ->
            coEvery {
                vaultRepository.getCipher(cipherId = "mockId-$number")
            } returns GetCipherResult.Success(
                cipherView = createMockCipherView(
                    number = number,
                    repromptType = reprompt,
                    login = createMockLoginView(number = number, uris = uris),
                ),
            )
        }
        vaultStateFlow.value = DataState.Loaded(
            data = DecryptCipherListResult(
                successes = numbers.map { number ->
                    createMockCipherListView(
                        number = number,
                        reprompt = reprompt,
                        type = CipherListViewType.Login(
                            createMockLoginListView(number = number, uris = uris),
                        ),
                    )
                },
                failures = emptyList(),
            ),
        )
    }

    private fun login(number: Int): AppOnlyLogin =
        AppOnlyLogin(
            id = "mockId-$number",
            name = "mockName-$number",
            username = "mockUsername-$number",
            packageNames = setOf("com.example.app"),
            websites = listOf(WEBSITE),
            needsMasterPassword = false,
        )
}

private const val APP_URI = "androidapp://com.example.app"
private val WEBSITE = AppLoginWebsite(uri = "https://example.com", isExactHostOnly = false)
private val COULD_NOT_ADD = AppOnlyLoginsState.DialogState.Error(
    title = R.string.could_not_add_every_website.asText(),
    message = R.string.the_logins_still_listed_were_not_changed.asText(),
)
