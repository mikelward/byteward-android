package com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins

import app.cash.turbine.test
import com.bitwarden.core.data.manager.dispatcher.FakeDispatcherManager
import com.bitwarden.core.data.repository.model.DataState
import com.bitwarden.ui.platform.base.BaseViewModelTest
import com.bitwarden.ui.platform.components.snackbar.model.BitwardenSnackbarData
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.util.asText
import com.bitwarden.vault.CipherListView
import com.bitwarden.vault.CipherListViewType
import com.bitwarden.vault.CipherRepromptType
import com.bitwarden.vault.CipherView
import com.bitwarden.vault.DecryptCipherListResult
import com.bitwarden.vault.LoginUriView
import com.x8bit.bitwarden.R
import com.x8bit.bitwarden.data.auth.repository.AuthRepository
import com.x8bit.bitwarden.data.auth.repository.model.ValidatePasswordResult
import com.x8bit.bitwarden.data.platform.manager.ResourceCacheManager
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockAttachmentView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginListView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginView
import com.x8bit.bitwarden.data.vault.manager.model.GetCipherResult
import com.x8bit.bitwarden.data.vault.manager.model.SyncVaultDataResult
import com.x8bit.bitwarden.data.vault.repository.VaultRepository
import com.x8bit.bitwarden.data.vault.repository.model.DeleteCipherResult
import com.x8bit.bitwarden.data.vault.repository.model.UpdateCipherResult
import com.x8bit.bitwarden.ui.platform.manager.resource.ResourceManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@Suppress("LargeClass")
class DuplicateLoginsViewModelTest : BaseViewModelTest() {
    private val vaultStateFlow =
        MutableStateFlow<DataState<DecryptCipherListResult>>(DataState.Loading)
    private val vaultRepository = mockk<VaultRepository> {
        every { decryptCipherListResultStateFlow } returns vaultStateFlow
        coEvery { syncForResult(forced = true) } returns SyncVaultDataResult.Success(
            itemsAvailable = true,
        )
        coEvery { updateCipher(any(), any()) } returns UpdateCipherResult.Success
        coEvery { softDeleteCipher(any(), any()) } returns DeleteCipherResult.Success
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
    private val resourceManager = mockk<ResourceManager> {
        every { getString(resId = R.string.old_authenticator_key) } returns "Old key"
    }
    private val resourceCacheManager = mockk<ResourceCacheManager> {
        every { domainExceptionSuffixes } returns emptyList()
        every { domainNormalSuffixes } returns listOf("com")
        every { domainWildCardSuffixes } returns emptyList()
    }

    @Test
    fun `vault updates should update the list of duplicates`() = runTest {
        val viewModel = createViewModel()
        assertEquals(DuplicateLoginsState.ViewState.Loading, viewModel.stateFlow.value.viewState)

        vaultStateFlow.value = DataState.Error(error = IllegalStateException())
        assertEquals(
            DuplicateLoginsState.ViewState.Error(
                message = BitwardenString.generic_error_message.asText(),
            ),
            viewModel.stateFlow.value.viewState,
        )

        setVault(login(number = 1), login(number = 2))
        assertEquals(
            DuplicateLoginsState.ViewState.Content(groups = listOf(GROUP)),
            viewModel.stateFlow.value.viewState,
        )

        setVault(login(number = 1))
        assertEquals(
            DuplicateLoginsState.ViewState.Content(groups = emptyList()),
            viewModel.stateFlow.value.viewState,
        )
    }

    @Test
    fun `logins without a username should be compared by password`() = runTest {
        setVault(
            login(number = 1, username = null, password = "one"),
            login(number = 2, username = null, password = "one"),
            login(number = 3, username = null, password = "two"),
        )

        val viewModel = createViewModel()

        assertEquals(
            DuplicateLoginsState.ViewState.Content(groups = listOf(GROUP.copy(username = ""))),
            viewModel.stateFlow.value.viewState,
        )
    }

    @Test
    fun `BackClick should close the review and then the screen`() = runTest {
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))

        viewModel.eventFlow.test {
            viewModel.trySendAction(DuplicateLoginsAction.BackClick)
            assertNull(viewModel.stateFlow.value.review)
            expectNoEvents()

            viewModel.trySendAction(DuplicateLoginsAction.BackClick)
            assertEquals(DuplicateLoginsEvent.NavigateBack, awaitItem())
        }
    }

    @Test
    fun `GroupClick should show an error when a login can't be opened`() = runTest {
        setVault(login(number = 1), login(number = 2))
        coEvery {
            vaultRepository.getCipher(cipherId = "mockId-2")
        } returns GetCipherResult.CipherNotFound
        val viewModel = createViewModel()

        viewModel.trySendAction(DuplicateLoginsAction.GroupClick(group = GROUP))

        assertNull(viewModel.stateFlow.value.review)
        assertEquals(
            R.string.could_not_open_these_logins.asText(),
            viewModel.errorMessage(),
        )
    }

    @Test
    fun `GroupClick should ask for the master password when a login needs it`() = runTest {
        coEvery {
            authRepository.validatePassword(password = "wrong")
        } returns ValidatePasswordResult.Success(isValid = false)
        coEvery {
            authRepository.validatePassword(password = "right")
        } returns ValidatePasswordResult.Success(isValid = true)
        val viewModel = createReviewingViewModel(
            login(number = 1),
            login(number = 2).copy(reprompt = CipherRepromptType.PASSWORD),
        )

        assertNull(viewModel.stateFlow.value.review)
        val review = (viewModel.stateFlow.value.dialog
            as DuplicateLoginsState.DialogState.MasterPassword).review

        viewModel.trySendAction(
            DuplicateLoginsAction.MasterPasswordSubmit(review = review, password = "wrong"),
        )
        assertNull(viewModel.stateFlow.value.review)
        assertEquals(BitwardenString.invalid_master_password.asText(), viewModel.errorMessage())

        viewModel.trySendAction(
            DuplicateLoginsAction.MasterPasswordSubmit(review = review, password = "right"),
        )
        assertEquals(review, viewModel.stateFlow.value.review)
        assertNull(viewModel.stateFlow.value.dialog)
    }

    @Test
    fun `MergeClick should do nothing until every choice is made`() = runTest {
        val viewModel = createReviewingViewModel(
            login(number = 1, password = "one", totp = "totp"),
            login(number = 2, password = "two"),
        )
        assertEquals("totp", viewModel.stateFlow.value.review?.totpToKeep)
        assertNull(viewModel.stateFlow.value.review?.passwordToKeep)

        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)
        coVerify(exactly = 0) { vaultRepository.updateCipher(any(), any()) }

        viewModel.trySendAction(DuplicateLoginsAction.PasswordClick(password = "two"))
        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)
        coVerify(exactly = 1) {
            vaultRepository.updateCipher(
                cipherId = "mockId-2",
                cipherView = match {
                    it.login?.password == "two" && it.login?.totp == "totp"
                },
            )
        }
    }

    @Test
    fun `MergeClick should save the merged login before moving the others to the trash`() =
        runTest {
            val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))

            viewModel.eventFlow.test {
                viewModel.trySendAction(DuplicateLoginsAction.MergeClick)
                assertEquals(
                    DuplicateLoginsEvent.ShowSnackbar(
                        data = BitwardenSnackbarData(message = R.string.logins_merged.asText()),
                    ),
                    awaitItem(),
                )
            }
            assertNull(viewModel.stateFlow.value.review)
            assertNull(viewModel.stateFlow.value.dialog)
            coVerifyOrder {
                vaultRepository.updateCipher(cipherId = "mockId-2", cipherView = any())
                vaultRepository.softDeleteCipher(cipherId = "mockId-1", cipherView = any())
            }
        }

    @Test
    fun `MergeClick should leave out logins that are turned off`() = runTest {
        val viewModel = createReviewingViewModel(
            login(number = 1),
            login(number = 2),
            login(number = 3),
        )

        viewModel.trySendAction(DuplicateLoginsAction.LoginToggle(loginId = "mockId-3"))
        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)

        coVerify(exactly = 1) {
            vaultRepository.updateCipher(cipherId = "mockId-2", cipherView = any())
            vaultRepository.softDeleteCipher(cipherId = any(), cipherView = any())
        }
        coVerify(exactly = 0) {
            vaultRepository.softDeleteCipher(cipherId = "mockId-3", cipherView = any())
        }
    }

    @Test
    fun `a single login should not be mergeable`() = runTest {
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))
        assertTrue(viewModel.stateFlow.value.review?.canMerge == true)

        viewModel.trySendAction(DuplicateLoginsAction.LoginToggle(loginId = "mockId-1"))

        assertFalse(viewModel.stateFlow.value.review?.canMerge == true)
    }

    @Test
    fun `MergeClick should trash nothing when saving fails`() = runTest {
        coEvery {
            vaultRepository.updateCipher(any(), any())
        } returns UpdateCipherResult.Error(error = null, errorMessage = "Too long")
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))

        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)

        assertNotNull(viewModel.stateFlow.value.review)
        assertEquals("Too long".asText(), viewModel.errorMessage())
        coVerify(exactly = 0) { vaultRepository.softDeleteCipher(any(), any()) }
    }

    @Test
    fun `MergeClick should say when an extra copy is still in the vault`() = runTest {
        coEvery {
            vaultRepository.softDeleteCipher(any(), any())
        } returns DeleteCipherResult.Error(error = IllegalStateException())
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))

        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)

        assertNull(viewModel.stateFlow.value.review)
        assertEquals(
            R.string.some_extra_copies_are_not_in_the_trash.asText(),
            viewModel.errorMessage(),
        )
    }

    @Test
    fun `MergeClick should change nothing when a login has changed since`() = runTest {
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))
        coEvery {
            vaultRepository.getCipher(cipherId = "mockId-1")
        } returns GetCipherResult.Success(
            cipherView = login(number = 1).copy(revisionDate = Instant.EPOCH),
        )

        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)

        assertNull(viewModel.stateFlow.value.review)
        assertEquals(R.string.these_logins_have_changed.asText(), viewModel.errorMessage())
        coVerify(exactly = 0) {
            vaultRepository.updateCipher(any(), any())
            vaultRepository.softDeleteCipher(any(), any())
        }
    }

    @Test
    fun `MergeClick should change nothing when another device has changed a login`() = runTest {
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))
        coEvery { vaultRepository.syncForResult(forced = true) } coAnswers {
            setVault(login(number = 1).copy(revisionDate = CLOCK.instant()), login(number = 2))
            SyncVaultDataResult.Success(itemsAvailable = true)
        }

        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)

        assertEquals(R.string.these_logins_have_changed.asText(), viewModel.errorMessage())
        coVerify(exactly = 0) {
            vaultRepository.updateCipher(any(), any())
            vaultRepository.softDeleteCipher(any(), any())
        }
    }

    @Test
    fun `MergeClick should change nothing when the vault can't be synced`() = runTest {
        coEvery {
            vaultRepository.syncForResult(forced = true)
        } returns SyncVaultDataResult.Error(throwable = IllegalStateException())
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))

        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)

        assertNotNull(viewModel.stateFlow.value.review)
        assertEquals(BitwardenString.generic_error_message.asText(), viewModel.errorMessage())
        coVerify(exactly = 0) {
            vaultRepository.updateCipher(any(), any())
            vaultRepository.softDeleteCipher(any(), any())
        }
    }

    @Test
    fun `MergeClick should do nothing while already merging`() = runTest {
        val update = CompletableDeferred<UpdateCipherResult>()
        coEvery { vaultRepository.updateCipher(any(), any()) } coAnswers { update.await() }
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))

        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)
        viewModel.trySendAction(DuplicateLoginsAction.MergeClick)
        update.complete(UpdateCipherResult.Success)

        coVerify(exactly = 1) {
            vaultRepository.updateCipher(any(), any())
            vaultRepository.softDeleteCipher(any(), any())
        }
    }

    @Test
    fun `GroupClick should do nothing while another group is opening`() = runTest {
        val login = CompletableDeferred<GetCipherResult>()
        setVault(
            login(number = 1),
            login(number = 2),
            login(number = 3, username = "other@example.com"),
            login(number = 4, username = "other@example.com"),
        )
        coEvery { vaultRepository.getCipher(cipherId = "mockId-1") } coAnswers { login.await() }
        val viewModel = createViewModel()
        val (other, group) = (viewModel.stateFlow.value.viewState
            as DuplicateLoginsState.ViewState.Content).groups

        viewModel.trySendAction(DuplicateLoginsAction.GroupClick(group = group))
        viewModel.trySendAction(DuplicateLoginsAction.GroupClick(group = other))
        login.complete(GetCipherResult.Success(cipherView = login(number = 1)))

        assertEquals(group, viewModel.stateFlow.value.review?.group)
        coVerify(exactly = 0) { vaultRepository.getCipher(cipherId = "mockId-3") }
    }

    @Test
    fun `MasterPasswordSubmit should do nothing while already checking`() = runTest {
        val validation = CompletableDeferred<ValidatePasswordResult>()
        coEvery { authRepository.validatePassword(any()) } coAnswers { validation.await() }
        val viewModel = createReviewingViewModel(
            login(number = 1),
            login(number = 2).copy(reprompt = CipherRepromptType.PASSWORD),
        )
        val review = (viewModel.stateFlow.value.dialog
            as DuplicateLoginsState.DialogState.MasterPassword).review
        val submit = DuplicateLoginsAction.MasterPasswordSubmit(review = review, password = "a")

        viewModel.trySendAction(submit)
        viewModel.trySendAction(submit)
        validation.complete(ValidatePasswordResult.Success(isValid = true))

        assertEquals(review, viewModel.stateFlow.value.review)
        coVerify(exactly = 1) { authRepository.validatePassword(any()) }
    }

    @Test
    fun `GroupClick should not open logins that must now be left alone`() = runTest {
        setVault(login(number = 1), login(number = 2))
        val viewModel = createViewModel()

        leftAlone().forEach { login ->
            coEvery {
                vaultRepository.getCipher(cipherId = "mockId-1")
            } returns GetCipherResult.Success(cipherView = login)

            viewModel.trySendAction(DuplicateLoginsAction.GroupClick(group = GROUP))

            assertNull(viewModel.stateFlow.value.review)
            assertEquals(R.string.these_logins_have_changed.asText(), viewModel.errorMessage())
            viewModel.trySendAction(DuplicateLoginsAction.DismissDialog)
        }
    }

    @Test
    fun `GroupClick should not open two logins with files`() = runTest {
        val attachments = listOf(createMockAttachmentView(number = 1))
        setVault(
            login(number = 1).copy(attachments = attachments),
            login(number = 2).copy(attachments = attachments),
        )
        val viewModel = createViewModel()

        viewModel.trySendAction(DuplicateLoginsAction.GroupClick(group = GROUP))

        assertNull(viewModel.stateFlow.value.review)
        assertEquals(R.string.these_logins_have_changed.asText(), viewModel.errorMessage())
    }

    @Test
    fun `MergeClick should change nothing when a login must now be left alone`() = runTest {
        leftAlone().forEach { login ->
            val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))
            coEvery {
                vaultRepository.getCipher(cipherId = "mockId-1")
            } returns GetCipherResult.Success(cipherView = login)

            viewModel.trySendAction(DuplicateLoginsAction.MergeClick)

            assertEquals(R.string.these_logins_have_changed.asText(), viewModel.errorMessage())
        }
        coVerify(exactly = 0) {
            vaultRepository.updateCipher(any(), any())
            vaultRepository.softDeleteCipher(any(), any())
        }
    }

    @Test
    fun `VisibilityClick should show and hide the values`() = runTest {
        val viewModel = createReviewingViewModel(login(number = 1), login(number = 2))
        assertEquals(false, viewModel.stateFlow.value.review?.isVisible)

        viewModel.trySendAction(DuplicateLoginsAction.VisibilityClick)

        assertEquals(true, viewModel.stateFlow.value.review?.isVisible)
    }

    private fun leftAlone(): List<CipherView> = with(login(number = 1)) {
        listOf(
            copy(organizationId = "organization"),
            copy(deletedDate = revisionDate),
            copy(archivedDate = revisionDate),
            copy(login = createMockLoginView(number = 1)),
        )
    }

    private fun DuplicateLoginsViewModel.errorMessage() =
        (stateFlow.value.dialog as? DuplicateLoginsState.DialogState.Error)?.message

    private fun createReviewingViewModel(vararg logins: CipherView): DuplicateLoginsViewModel {
        setVault(*logins)
        val viewModel = createViewModel()
        val content = viewModel.stateFlow.value.viewState
            as DuplicateLoginsState.ViewState.Content
        viewModel.trySendAction(DuplicateLoginsAction.GroupClick(group = content.groups.single()))
        return viewModel
    }

    private fun createViewModel(): DuplicateLoginsViewModel =
        DuplicateLoginsViewModel(
            dispatcherManager = FakeDispatcherManager(),
            authRepository = authRepository,
            clock = CLOCK,
            resourceCacheManager = resourceCacheManager,
            resourceManager = resourceManager,
            vaultRepository = vaultRepository,
        )

    private fun setVault(vararg logins: CipherView) {
        logins.forEach {
            coEvery {
                vaultRepository.getCipher(cipherId = it.id.orEmpty())
            } returns GetCipherResult.Success(cipherView = it)
        }
        vaultStateFlow.value = DataState.Loaded(
            data = DecryptCipherListResult(
                successes = logins.mapIndexed { index, login -> login.toListView(index + 1) },
                failures = emptyList(),
            ),
        )
    }

    private fun CipherView.toListView(number: Int): CipherListView =
        createMockCipherListView(
            number = number,
            id = id.orEmpty(),
            organizationId = null,
            type = CipherListViewType.Login(
                createMockLoginListView(
                    number = number,
                    username = login?.username.orEmpty(),
                    uris = login?.uris.orEmpty(),
                ),
            ),
            revisionDate = revisionDate,
            attachments = 0U,
        )

    private fun login(
        number: Int,
        username: String? = "user@example.com",
        password: String = "password",
        totp: String? = null,
    ): CipherView =
        createMockCipherView(
            number = number,
            organizationId = null,
            attachments = emptyList(),
            login = createMockLoginView(
                number = number,
                username = username,
                password = password,
                totp = totp,
                fido2Credentials = null,
                uris = listOf(
                    LoginUriView(
                        uri = "https://www.example.com",
                        match = null,
                        uriChecksum = null,
                    ),
                ),
            ),
        )
            .copy(revisionDate = Instant.parse("2026-01-0${number}T12:00:00Z"))
}

private val CLOCK: Clock = Clock.fixed(Instant.parse("2026-02-01T12:00:00Z"), ZoneOffset.UTC)

private val GROUP: DuplicateLoginGroup = DuplicateLoginGroup(
    site = "example.com",
    username = "user@example.com",
    loginIds = listOf("mockId-2", "mockId-1"),
)
