package app.rkn.vpn

import android.content.Context
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rkn.vpn.data.Prefs
import app.rkn.vpn.data.ProxyNode
import app.rkn.vpn.data.SubscriptionInfo
import app.rkn.vpn.vpn.VpnController
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UiFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("rkn_vpn_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun s(id: Int): String = context.getString(id)

    private fun completeOnboardingIfShown() {
        val next = s(R.string.onboarding_next)
        val start = s(R.string.onboarding_start)
        val skip = s(R.string.onboarding_skip)
        // Onboarding shows 3 pages: Next, Next, Start (and Skip always available).
        if (composeRule.onAllNodesWithText(skip).fetchSemanticsNodes().isNotEmpty()) {
            // Prefer deterministic path through pages.
            repeat(3) {
                when {
                    composeRule.onAllNodesWithText(start).fetchSemanticsNodes().isNotEmpty() -> {
                        composeRule.onNodeWithText(start).performClick()
                        return
                    }
                    composeRule.onAllNodesWithText(next).fetchSemanticsNodes().isNotEmpty() -> {
                        composeRule.onNodeWithText(next).performClick()
                        composeRule.waitForIdle()
                    }
                    composeRule.onAllNodesWithText(skip).fetchSemanticsNodes().isNotEmpty() -> {
                        composeRule.onNodeWithText(skip).performClick()
                        return
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun subscriptionBlock_showsFourActionsAndValidatesPaste_noCrash() {
        composeRule.waitForIdle()
        completeOnboardingIfShown()

        composeRule.onNodeWithText(s(R.string.more)).performClick()
        composeRule.waitForIdle()

        listOf(
            R.string.paste,
            R.string.add_from_qr,
            R.string.profile_refresh_all,
            R.string.delete
        ).forEach { id ->
            composeRule.onNodeWithText(s(id)).performScrollTo().assertIsDisplayed().assertHasClickAction()
        }

        // Невалидная ссылка должна показать ошибку, но не создавать профиль.
        composeRule.onNodeWithText(s(R.string.paste)).performScrollTo().performClick()
        composeRule.onNodeWithText(s(R.string.subscription_paste_label)).performTextInput("not a link")
        composeRule.onNodeWithText(s(R.string.subscription_paste_action)).performClick()
        composeRule.onNodeWithText(s(R.string.error_not_subscription_link)).assertIsDisplayed()

        composeRule.onNodeWithText(s(R.string.settings_title)).assertExists()
    }

    @Test
    fun subscriptionBlock_showsSingleProfileName() {
        val prefs = Prefs(context)
        prefs.onboardingShown = true
        prefs.createProfile(name = "Main profile", url = "")
        prefs.subscriptionUrl = ""
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(s(R.string.more)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Main profile").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(s(R.string.paste)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun serversTab_showsNodesStartingWithFlagEmoji() {
        val prefs = Prefs(context)
        prefs.onboardingShown = true
        prefs.nodes = listOf(
            ProxyNode(
                id = "n1",
                name = "🇩🇪 Germany",
                protocol = "vless",
                server = "de.example.com",
                port = 443,
                raw = """{"type":"vless","name":"🇩🇪 Germany","server":"de.example.com","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"}"""
            ),
            ProxyNode(
                id = "n2",
                name = "🇺🇸 United States",
                protocol = "vmess",
                server = "us.example.com",
                port = 443,
                raw = """{"type":"vmess","name":"🇺🇸 United States","server":"us.example.com","server_port":443,"uuid":"22222222-2222-2222-2222-222222222222"}"""
            )
        )
        prefs.selectedId = "n1"
        prefs.subscription = SubscriptionInfo(title = "Test")
        // VpnController читает Prefs только при инициализации приложения.
        // setSubscriptionUrl вызывает syncActiveState и подтягивает уже записанные узлы.
        VpnController.setSubscriptionUrl(prefs.subscriptionUrl)
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(s(R.string.servers)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("🇩🇪 Germany", substring = true).assertExists()
        composeRule.onNodeWithText("🇺🇸 United States", substring = true).assertExists()
    }
}
