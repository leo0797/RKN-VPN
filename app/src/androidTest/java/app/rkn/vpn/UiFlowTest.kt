package app.rkn.vpn

import android.content.Context
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

    @Test
    fun settingsScreenShowsSubscriptionActions() {
        val prefs = Prefs(context)
        prefs.onboardingShown = true
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(s(R.string.more)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(s(R.string.settings_title)).assertExists()
        listOf(
            R.string.paste,
            R.string.add_from_qr,
            R.string.profile_refresh_all,
            R.string.delete
        ).forEach { id ->
            composeRule.onNodeWithText(s(id)).assertExists()
        }
    }

    @Test
    fun settingsScreenShowsSingleProfileName() {
        val prefs = Prefs(context)
        prefs.onboardingShown = true
        val profile = prefs.activeProfile() ?: error("default profile is missing")
        prefs.updateProfile(profile.copy(name = "Main profile"))
        VpnController.setSubscriptionUrl(prefs.subscriptionUrl)
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(s(R.string.more)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Main profile").assertExists()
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
