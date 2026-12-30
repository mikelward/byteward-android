package com.x8bit.bitwarden.ui.platform.playlisting

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.bitwarden.core.data.repository.util.bufferedMutableSharedFlow
import com.bitwarden.data.repository.model.Environment
import com.bitwarden.data.repository.util.baseIconUrl
import com.bitwarden.ui.platform.components.account.model.AccountSummary
import com.bitwarden.ui.platform.components.icon.model.IconData
import com.bitwarden.ui.platform.components.navigation.model.NavigationItem
import com.bitwarden.ui.platform.components.scaffold.BitwardenScaffold
import com.bitwarden.ui.platform.components.scaffold.model.ScaffoldNavigationData
import com.bitwarden.ui.platform.feature.settings.appearance.model.AppTheme
import com.bitwarden.ui.platform.resource.BitwardenDrawable
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.util.asText
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockCipherView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockLoginView
import com.x8bit.bitwarden.data.vault.datasource.sdk.model.createMockUriView
import com.x8bit.bitwarden.ui.platform.base.BitwardenComposeTest
import com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins.DuplicateLoginGroup
import com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins.DuplicateLoginsScreen
import com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins.DuplicateLoginsState
import com.x8bit.bitwarden.ui.platform.feature.settings.vault.duplicatelogins.DuplicateLoginsViewModel
import com.x8bit.bitwarden.ui.platform.feature.vaultunlockednavbar.model.VaultUnlockedNavBarTab
import com.x8bit.bitwarden.ui.tools.feature.generator.GeneratorScreen
import com.x8bit.bitwarden.ui.tools.feature.generator.GeneratorState
import com.x8bit.bitwarden.ui.tools.feature.generator.GeneratorViewModel
import com.x8bit.bitwarden.ui.vault.feature.item.VaultItemScreen
import com.x8bit.bitwarden.ui.vault.feature.item.VaultItemState
import com.x8bit.bitwarden.ui.vault.feature.item.VaultItemViewModel
import com.x8bit.bitwarden.ui.vault.feature.vault.VaultScreen
import com.x8bit.bitwarden.ui.vault.feature.vault.VaultState
import com.x8bit.bitwarden.ui.vault.feature.vault.VaultViewModel
import com.x8bit.bitwarden.ui.vault.model.VaultItemCipherType
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowBuild
import java.io.File

private const val WIDTH = 1080
private const val HEIGHT = 2160
private const val RENDER_MODE = "robolectric.pixelCopyRenderMode"

/**
 * Draws the screenshots for Byteward's Google Play listing into `build/play-screenshots`, from
 * made-up vault data. See `docs/byteward-releases.md` for how they get into the listing.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w360dp-h720dp-xxhdpi")
class PlayScreenshotsTest : BitwardenComposeTest() {

    @Test
    fun `1-vault`() {
        val viewModel = mockk<VaultViewModel>(relaxed = true) {
            every { eventFlow } returns bufferedMutableSharedFlow()
            every { stateFlow } returns MutableStateFlow(VAULT_STATE)
        }
        draw(name = "1-vault") {
            WithNavigationBar(selectedTab = VAULT_TAB) {
                VaultScreen(
                    viewModel = viewModel,
                    onNavigateToVaultAddItemScreen = {},
                    onNavigateToVaultItemScreen = {},
                    onNavigateToVaultEditItemScreen = {},
                    onNavigateToVaultItemListingScreen = {},
                    onDimBottomNavBarRequest = {},
                    onNavigateToVerificationCodeScreen = {},
                    onNavigateToSearchVault = {},
                    onNavigateToImportLogins = {},
                    onNavigateToSetupAutofill = {},
                    onNavigateToSetupBrowserAutofill = {},
                    onNavigateToAddFolderScreen = {},
                    onNavigateToAboutScreen = {},
                    onNavigateToAutofillScreen = {},
                    onNavigateToPlan = {},
                    onNavigateToPremiumTrial = {},
                )
            }
        }
    }

    @Test
    fun `2-login`() {
        val viewModel = mockk<VaultItemViewModel>(relaxed = true) {
            every { eventFlow } returns bufferedMutableSharedFlow()
            every { stateFlow } returns MutableStateFlow(LOGIN_STATE)
        }
        draw(name = "2-login") {
            VaultItemScreen(
                viewModel = viewModel,
                onNavigateBack = {},
                onNavigateToVaultAddEditItem = {},
                onNavigateToMoveToOrganization = { _, _ -> },
                onNavigateToAttachments = {},
                onNavigateToPasswordHistory = {},
                onNavigateToPreviewAttachment = {},
                onNavigateToPlan = {},
            )
        }
    }

    @Test
    fun `3-generator`() {
        val viewModel = mockk<GeneratorViewModel>(relaxed = true) {
            every { eventFlow } returns bufferedMutableSharedFlow()
            every { stateFlow } returns MutableStateFlow(GENERATOR_STATE)
        }
        draw(name = "3-generator") {
            WithNavigationBar(selectedTab = VaultUnlockedNavBarTab.Generator) {
                GeneratorScreen(
                    viewModel = viewModel,
                    navigateToVaultAddItem = {},
                    onNavigateToPasswordHistory = {},
                    onNavigateBack = {},
                    onDimNavBarRequest = {},
                )
            }
        }
    }

    @Test
    fun `4-duplicate-logins`() {
        val viewModel = mockk<DuplicateLoginsViewModel>(relaxed = true) {
            every { eventFlow } returns bufferedMutableSharedFlow()
            every { stateFlow } returns MutableStateFlow(DUPLICATE_LOGINS_STATE)
        }
        draw(name = "4-duplicate-logins") {
            DuplicateLoginsScreen(onNavigateBack = {}, viewModel = viewModel)
        }
    }

    private fun draw(name: String, content: @Composable () -> Unit) {
        val fingerprint = Build.FINGERPRINT
        val renderMode = System.getProperty(RENDER_MODE)
        try {
            // The app draws its cards with square corners when it sees Robolectric's fingerprint,
            // to work around a bug with clicks in tests. See `cardBackground`.
            ShadowBuild.setFingerprint("play-screenshots")
            // Android's hardware renderer, because the software one leaves out shadows.
            System.setProperty(RENDER_MODE, "hardware")
            setContent(
                theme = AppTheme.LIGHT,
                appResumeStateManager = mockk(relaxed = true),
                appReviewManager = mockk(relaxed = true),
                intentManager = mockk(relaxed = true),
                test = content,
            )
            composeTestRule.waitForIdle()
            // Without this fingerprint, `captureToImage` waits for a real device to draw.
            ShadowBuild.setFingerprint(fingerprint)
            val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
            assertEquals(WIDTH to HEIGHT, bitmap.width to bitmap.height)
            val file = File("build/play-screenshots/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            ShadowBuild.setFingerprint(fingerprint)
            renderMode
                ?.let { System.setProperty(RENDER_MODE, it) }
                ?: System.clearProperty(RENDER_MODE)
        }
    }
}

private val VAULT_TAB = VaultUnlockedNavBarTab.Vault(labelRes = BitwardenString.my_vault)

@Composable
private fun WithNavigationBar(
    selectedTab: NavigationItem,
    content: @Composable () -> Unit,
) {
    BitwardenScaffold(
        contentWindowInsets = WindowInsets(0.dp),
        navigationData = ScaffoldNavigationData(
            navigationItems = persistentListOf(
                VAULT_TAB,
                VaultUnlockedNavBarTab.Send,
                VaultUnlockedNavBarTab.Generator,
                VaultUnlockedNavBarTab.Settings(),
            ),
            selectedNavigationItem = selectedTab,
            onNavigationClick = {},
            shouldDimNavigation = false,
        ),
    ) {
        content()
    }
}

private fun login(id: String, name: String, username: String) =
    VaultState.ViewState.VaultItem.Login(
        id = id,
        name = name.asText(),
        username = username.asText(),
        overflowOptions = persistentListOf(),
        shouldShowMasterPasswordReprompt = false,
        hasDecryptionError = false,
    )

private val VAULT_STATE: VaultState = VaultState(
    appBarTitle = BitwardenString.my_vault.asText(),
    avatarColorString = "#175ddc",
    initials = "SR",
    accountSummaries = persistentListOf(
        AccountSummary(
            userId = "1",
            name = "Sam Rivera",
            email = "sam@example.com",
            avatarColorHex = "#175ddc",
            environmentLabel = "vault.example.com",
            isActive = true,
            isLoggedIn = true,
            isVaultUnlocked = true,
        ),
    ),
    viewState = VaultState.ViewState.Content(
        loginItemsCount = 48,
        cardItemsCount = 3,
        identityItemsCount = 2,
        secureNoteItemsCount = 6,
        favoriteItems = listOf(
            login(id = "1", name = "Acorn Bank", username = "sam.rivera"),
            login(id = "2", name = "Maple Mail", username = "sam@example.com"),
            login(id = "3", name = "Riverside Library", username = "sam@example.com"),
        ),
        folderItems = listOf(
            VaultState.ViewState.FolderItem(id = "1", name = "Home".asText(), itemCount = 14),
            VaultState.ViewState.FolderItem(id = "2", name = "Work".asText(), itemCount = 21),
        ),
        noFolderItems = emptyList(),
        collectionItems = emptyList(),
        trashItemsCount = 0,
        totpItemsCount = 0,
        itemTypesCount = 5,
        sshKeyItemsCount = 1,
        bankAccountItemsCount = 0,
        licenseItemsCount = 0,
        passportItemsCount = 0,
        archivedItemsCount = 0,
        archiveSubText = null,
        archiveEndIcon = null,
        showCardGroup = true,
        showBankAccountGroup = false,
        showLicenseGroup = false,
        showPassportGroup = false,
        isPremiumTrialActive = false,
    ),
    isPremium = true,
    isPremiumTrialActive = false,
    premiumTrialRow = null,
    isPullToRefreshSettingEnabled = false,
    baseIconUrl = Environment.Prod.Us.baseIconUrl,
    isIconLoadingDisabled = true,
    hasMasterPassword = true,
    isRefreshing = false,
    showImportActionCard = false,
    flightRecorderSnackBar = null,
    cipherDecryptionFailureIds = persistentListOf(),
    hasShownDecryptionFailureAlert = false,
    restrictItemTypesPolicyOrgIds = emptyList(),
    isIntroducingArchiveActionCardDismissed = true,
    validTotpIds = persistentSetOf(),
    policyBanner = null,
)

private val LOGIN_STATE: VaultItemState = VaultItemState(
    vaultItemId = "2",
    cipherType = VaultItemCipherType.LOGIN,
    viewState = VaultItemState.ViewState.Content(
        common = VaultItemState.ViewState.Content.Common(
            name = "Maple Mail",
            created = BitwardenString.created.asText("Mar 4, 2025, 9:12 AM"),
            lastUpdated = BitwardenString.last_edited.asText("Nov 18, 2026, 6:40 PM"),
            notes = "Recovery codes are in the safe.",
            customFields = persistentListOf(),
            requiresCloneConfirmation = false,
            attachments = persistentListOf(),
            canDelete = true,
            canRestore = false,
            canAssignToCollections = false,
            canEdit = true,
            favorite = true,
            archived = false,
            passwordHistoryCount = null,
            iconData = IconData.Local(iconRes = BitwardenDrawable.ic_globe),
            relatedLocations = persistentListOf(),
            hasOrganizations = false,
            isInAppUpgradeAvailable = false,
        ),
        type = VaultItemState.ViewState.Content.ItemType.Login(
            username = "sam@example.com",
            passwordData = VaultItemState.ViewState.Content.ItemType.Login.PasswordData(
                password = "made-up-password",
                isVisible = false,
                canViewPassword = true,
            ),
            uris = persistentListOf(
                VaultItemState.ViewState.Content.ItemType.Login.UriData.Website(
                    uri = "mail.example.com",
                    isCopyable = true,
                    isLaunchable = true,
                ),
            ),
            passwordRevisionDate = null,
            isPremiumUser = true,
            totpCodeItemData = null,
            fido2CredentialCreationDateText = BitwardenString.created_x.asText(
                "Nov 18, 2026, 6:40 PM",
            ),
            canViewTotpCode = false,
            isTotpProvidedByOrganization = false,
        ),
    ),
    dialog = null,
    baseIconUrl = "https://example.com/",
    isIconLoadingDisabled = true,
    hasPremium = true,
    isPremiumTrialActive = false,
)

private val GENERATOR_STATE = GeneratorState(
    generatedText = "vR7&mQ2xTn9#hLc4Wz",
    selectedType = GeneratorState.MainType.Password(length = 18, useSpecialChars = true),
    currentEmailAddress = "sam@example.com",
    shouldShowCoachMarkTour = false,
)

private fun duplicate(number: Int, name: String, website: String, lastEdited: String) =
    DuplicateLoginsState.ReviewLogin(
        cipher = createMockCipherView(
            number = number,
            login = createMockLoginView(
                number = number,
                username = "sam@example.com",
                password = "made-up-password-$number",
                totp = null,
                uris = listOf(createMockUriView(number = number, uri = website)),
            ),
        )
            .copy(name = name),
        lastEdited = lastEdited,
        isSelected = true,
    )

private val DUPLICATE_LOGINS_STATE = DuplicateLoginsState(
    viewState = DuplicateLoginsState.ViewState.Loading,
    review = DuplicateLoginsState.Review(
        group = DuplicateLoginGroup(
            site = "example.com",
            username = "sam@example.com",
            loginIds = listOf("mockId-1", "mockId-2"),
        ),
        logins = listOf(
            duplicate(1, "Maple Mail", "https://mail.example.com", "Nov 18, 2026"),
            duplicate(2, "Maple Mail (old)", "https://example.com/login", "Mar 4, 2025"),
        ),
        chosenPassword = "made-up-password-1",
        chosenTotp = null,
        isVisible = false,
    ),
    dialog = null,
)
