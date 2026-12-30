package com.x8bit.bitwarden.ui.platform.feature.settings.vault.apponlylogins

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.bitwarden.core.data.repository.util.bufferedMutableSharedFlow
import com.bitwarden.ui.util.asText
import com.x8bit.bitwarden.data.platform.manager.applink.AppLoginWebsite
import com.x8bit.bitwarden.ui.platform.base.BitwardenComposeTest
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppOnlyLoginsScreenTest : BitwardenComposeTest() {
    private var onNavigateBackCalled = false
    private val mutableEventFlow = bufferedMutableSharedFlow<AppOnlyLoginsEvent>()
    private val mutableStateFlow = MutableStateFlow(DEFAULT_STATE)
    private val viewModel = mockk<AppOnlyLoginsViewModel>(relaxed = true) {
        every { eventFlow } returns mutableEventFlow
        every { stateFlow } returns mutableStateFlow
    }

    @Before
    fun setup() {
        setContent {
            AppOnlyLoginsScreen(
                onNavigateBack = { onNavigateBackCalled = true },
                viewModel = viewModel,
            )
        }
    }

    @Test
    fun `NavigateBack should call onNavigateBack`() {
        mutableEventFlow.tryEmit(AppOnlyLoginsEvent.NavigateBack)
        assertTrue(onNavigateBackCalled)
    }

    @Test
    fun `back button should send BackClick`() {
        composeTestRule.onNodeWithContentDescription("Back").performClick()
        verify { viewModel.trySendAction(AppOnlyLoginsAction.BackClick) }
    }

    @Test
    fun `should say when there are no logins`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(
            viewState = AppOnlyLoginsState.ViewState.Content(logins = emptyList()),
        )
        composeTestRule
            .onNodeWithText("No logins need a website.", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun `should show the error`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(
            viewState = AppOnlyLoginsState.ViewState.Error(message = "Failed".asText()),
        )
        composeTestRule.onNodeWithText("Failed").assertIsDisplayed()
    }

    @Test
    fun `a login should show its websites and send LoginToggle`() {
        composeTestRule
            .onNodeWithText("example.com, go.example.link", substring = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Example", substring = true).performClick()
        verify { viewModel.trySendAction(AppOnlyLoginsAction.LoginToggle(loginId = "id")) }
    }

    @Test
    fun `Add websites should be on only when a login is`() {
        composeTestRule.onNodeWithText("Add websites").assertIsEnabled().performClick()
        verify { viewModel.trySendAction(AppOnlyLoginsAction.AddWebsitesClick) }

        mutableStateFlow.value = DEFAULT_STATE.copy(leftOutIds = setOf("id"))
        composeTestRule.onNodeWithText("Add websites").assertIsNotEnabled()
    }

    @Test
    fun `the master password dialog should send MasterPasswordSubmit`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(
            dialog = AppOnlyLoginsState.DialogState.MasterPassword(logins = listOf(LOGIN)),
        )
        composeTestRule.onNodeWithText("Master password").performTextInput("secret")
        composeTestRule
            .onAllNodesWithText("Submit")
            .filterToOne(hasAnyAncestor(isDialog()))
            .performClick()
        verify {
            viewModel.trySendAction(
                AppOnlyLoginsAction.MasterPasswordSubmit(
                    logins = listOf(LOGIN),
                    password = "secret",
                ),
            )
        }
    }

    @Test
    fun `the error dialog should send DismissDialog`() {
        mutableStateFlow.value = DEFAULT_STATE.copy(
            dialog = AppOnlyLoginsState.DialogState.Error(
                title = "Title".asText(),
                message = "Message".asText(),
            ),
        )
        composeTestRule.onNodeWithText("Message").assertIsDisplayed()
        composeTestRule.onNodeWithText("Okay").performClick()
        verify { viewModel.trySendAction(AppOnlyLoginsAction.DismissDialog) }
    }
}

private val LOGIN = AppOnlyLogin(
    id = "id",
    name = "Example",
    username = "user",
    packageNames = setOf("com.example.app"),
    websites = listOf(
        AppLoginWebsite(uri = "https://example.com", isExactHostOnly = false),
        AppLoginWebsite(uri = "https://go.example.link", isExactHostOnly = true),
    ),
    needsMasterPassword = false,
)

private val DEFAULT_STATE = AppOnlyLoginsState(
    viewState = AppOnlyLoginsState.ViewState.Content(logins = listOf(LOGIN)),
    leftOutIds = emptySet(),
    dialog = null,
)
