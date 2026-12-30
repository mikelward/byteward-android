package com.x8bit.bitwarden.ui.platform.feature.settings.autofill

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import com.bitwarden.ui.util.asText
import com.x8bit.bitwarden.ui.platform.base.BitwardenComposeTest
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultLoginUsernameTest : BitwardenComposeTest() {
    private val changes = mutableListOf<Pair<String?, String>>()

    @Test
    fun `each vault should have its own field`() {
        setContent {
            DefaultLoginUsernames(
                usernames = persistentListOf(PERSONAL, FAMILY),
                onUsernameChange = { organizationId, username ->
                    changes.add(organizationId to username)
                },
            )
        }
        composeTestRule.onNodeWithText("DEFAULT USERNAME FOR NEW LOGINS").assertIsDisplayed()

        composeTestRule.onNodeWithText("Family").performTextInput("a")
        composeTestRule.onNodeWithText("Mine").performTextInput("b")

        assertEquals(listOf("family" to "a", null to "b"), changes)
    }

    @Test
    fun `an only vault should not be named`() {
        setContent {
            DefaultLoginUsernames(
                usernames = persistentListOf(PERSONAL),
                onUsernameChange = { _, _ -> },
            )
        }

        composeTestRule.onNodeWithText("Default username for new logins").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mine").assertDoesNotExist()
        composeTestRule.onAllNodesWithTag("DefaultLoginUsernameEntry").assertCountEquals(1)
    }
}

private val PERSONAL = DefaultLoginUsername(
    organizationId = null,
    vaultName = "Mine".asText(),
    username = "",
)
private val FAMILY = DefaultLoginUsername(
    organizationId = "family",
    vaultName = "Family".asText(),
    username = "",
)
