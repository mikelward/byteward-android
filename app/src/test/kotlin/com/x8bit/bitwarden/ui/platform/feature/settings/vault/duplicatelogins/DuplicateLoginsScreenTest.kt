package com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.bitwarden.core.data.repository.util.bufferedMutableSharedFlow
import com.bitwarden.ui.util.asText
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginView
import com.x8bit.bitwarden.ui.platform.base.BitwardenComposeTest
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DuplicateLoginsScreenTest : BitwardenComposeTest() {
    private var onNavigateBackCalled = false
    private val mutableEventFlow = bufferedMutableSharedFlow<DuplicateLoginsEvent>()
    private val mutableStateFlow = MutableStateFlow(DEFAULT_STATE)
    private val viewModel = mockk<DuplicateLoginsViewModel>(relaxed = true) {
        every { eventFlow } returns mutableEventFlow
        every { stateFlow } returns mutableStateFlow
    }

    @Before
    fun setup() {
        setContent {
            DuplicateLoginsScreen(
                onNavigateBack = { onNavigateBackCalled = true },
                viewModel = viewModel,
            )
        }
    }

    @Test
    fun `NavigateBack should call onNavigateBack`() {
        mutableEventFlow.tryEmit(DuplicateLoginsEvent.NavigateBack)
        assertTrue(onNavigateBackCalled)
    }

    @Test
    fun `back button should send BackClick`() {
        composeTestRule.onNodeWithContentDescription("Back").performClick()
        verify { viewModel.trySendAction(DuplicateLoginsAction.BackClick) }
    }

    @Test
    fun `should say when there are no duplicates`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(
            viewState = DuplicateLoginsState.ViewState.Content(groups = emptyList()),
        )
        composeTestRule.onNodeWithText("No duplicate logins").assertIsDisplayed()
    }

    @Test
    fun `should show the error`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(
            viewState = DuplicateLoginsState.ViewState.Error(message = "Failed".asText()),
        )
        composeTestRule.onNodeWithText("Failed").assertIsDisplayed()
    }

    @Test
    fun `clicking a group should send GroupClick`() {
        composeTestRule.onNodeWithText("user@example.com").assertIsDisplayed()
        composeTestRule.onNodeWithText("2 logins").assertIsDisplayed()
        composeTestRule.onNodeWithText("example.com").performClick()
        verify { viewModel.trySendAction(DuplicateLoginsAction.GroupClick(group = GROUP)) }
    }

    @Test
    fun `clicking a login in the review should send LoginToggle`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(review = createReview())
        composeTestRule
            .onAllNodesWithText("mockName-1", substring = true)[0]
            .performScrollTo()
            .performClick()
        verify { viewModel.trySendAction(DuplicateLoginsAction.LoginToggle("mockId-1")) }
    }

    @Test
    fun `the password to keep should be asked for and hidden only when they differ`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(review = createReview())
        composeTestRule.onNodeWithText("PASSWORD TO KEEP").assertDoesNotExist()
        composeTestRule.onNodeWithText("Merge").performScrollTo().assertIsEnabled()

        val review = createReview(secondPassword = "two")
        mutableStateFlow.value = DEFAULT_STATE.copy(review = review)
        composeTestRule.onNodeWithText("PASSWORD TO KEEP").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("two", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Merge").performScrollTo().assertIsNotEnabled()

        composeTestRule.onNodeWithContentDescription("Show").performScrollTo().performClick()
        verify { viewModel.trySendAction(DuplicateLoginsAction.VisibilityClick) }

        mutableStateFlow.value = DEFAULT_STATE.copy(review = review.copy(isVisible = true))
        composeTestRule.onNodeWithText("two").performScrollTo().performClick()
        verify { viewModel.trySendAction(DuplicateLoginsAction.PasswordClick("two")) }

        mutableStateFlow.value = DEFAULT_STATE.copy(
            review = review.copy(isVisible = true, chosenPassword = "two"),
        )
        composeTestRule.onNodeWithText("two").assertIsSelected()
        composeTestRule.onNodeWithText("Merge").performScrollTo().performClick()
        verify { viewModel.trySendAction(DuplicateLoginsAction.MergeClick) }
    }

    @Test
    fun `the authenticator key to keep should be asked for when they differ`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(
            review = createReview(secondTotp = "key").copy(isVisible = true),
        )
        composeTestRule.onNodeWithText("key").performScrollTo().performClick()
        verify { viewModel.trySendAction(DuplicateLoginsAction.TotpClick("key")) }
    }

    @Test
    fun `the master password dialog should send MasterPasswordSubmit`() {
        val review = createReview()
        mutableStateFlow.value = DEFAULT_STATE.copy(
            dialog = DuplicateLoginsState.DialogState.MasterPassword(review = review),
        )
        composeTestRule.onNodeWithText("Master password").performTextInput("secret")
        composeTestRule
            .onAllNodesWithText("Submit")
            .filterToOne(hasAnyAncestor(isDialog()))
            .performClick()
        verify {
            viewModel.trySendAction(
                DuplicateLoginsAction.MasterPasswordSubmit(review = review, password = "secret"),
            )
        }
    }

    @Test
    fun `the error dialog should send DismissDialog`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(
            dialog = DuplicateLoginsState.DialogState.Error(
                title = "Title".asText(),
                message = "Message".asText(),
            ),
        )
        composeTestRule.onNodeWithText("Message").assertIsDisplayed()
        composeTestRule.onNodeWithText("Okay").performClick()
        verify { viewModel.trySendAction(DuplicateLoginsAction.DismissDialog) }
    }

    private fun createReview(
        secondPassword: String = "one",
        secondTotp: String = "totp",
    ): DuplicateLoginsState.Review =
        DuplicateLoginsState.Review(
            group = GROUP,
            logins = listOf(
                createLogin(number = 1, password = "one", totp = "totp"),
                createLogin(number = 2, password = secondPassword, totp = secondTotp),
            ),
            chosenPassword = null,
            chosenTotp = null,
            isVisible = false,
        )

    private fun createLogin(
        number: Int,
        password: String,
        totp: String,
    ): DuplicateLoginsState.ReviewLogin =
        DuplicateLoginsState.ReviewLogin(
            cipher = createMockCipherView(
                number = number,
                login = createMockLoginView(number = number, password = password, totp = totp),
            ),
            lastEdited = "Jan $number, 2026",
            isSelected = true,
        )
}

private val GROUP: DuplicateLoginGroup = DuplicateLoginGroup(
    site = "example.com",
    username = "user@example.com",
    loginIds = listOf("mockId-1", "mockId-2"),
)

private val DEFAULT_STATE: DuplicateLoginsState = DuplicateLoginsState(
    viewState = DuplicateLoginsState.ViewState.Content(groups = listOf(GROUP)),
    review = null,
    dialog = null,
)
