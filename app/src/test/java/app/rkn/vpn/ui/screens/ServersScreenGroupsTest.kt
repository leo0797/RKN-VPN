package app.rkn.vpn.ui.screens

import app.rkn.vpn.data.ProxyNode
import app.rkn.vpn.data.SubscriptionInfo
import app.rkn.vpn.data.SubscriptionProfile
import app.rkn.vpn.data.displayNameOrDefault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServersScreenGroupsTest {

    private fun node(
        id: String,
        name: String,
        protocol: String = "vless",
        server: String = "example.com"
    ) = ProxyNode(id = id, name = name, protocol = protocol, server = server, port = 443, raw = "{}")

    private val defaultName: (Int) -> String = { index -> "Profile ${index + 1}" }

    @Test
    fun buildServerGroups_keepsProfileOrderAndMarksActive() {
        val first = SubscriptionProfile(
            id = "p1",
            name = "Main",
            nodes = listOf(node("a", "A"))
        )
        val second = SubscriptionProfile(
            id = "p2",
            subscription = SubscriptionInfo(title = "Second by title"),
            nodes = listOf(node("b", "B"), node("c", "C"))
        )

        val groups = buildServerGroups(
            profiles = listOf(first, second),
            activeProfileId = "p2",
            fallbackNodes = emptyList(),
            defaultName = defaultName
        )

        assertEquals(listOf("Main", "Second by title"), groups.map { it.name })
        assertEquals(listOf(false, true), groups.map { it.isActive })
        assertEquals(listOf(1, 2), groups.map { it.nodes.size })
    }

    @Test
    fun buildServerGroups_usesLocalizedFallbackForBlankNames() {
        val profile = SubscriptionProfile(id = "p1", nodes = listOf(node("a", "A")))

        val groups = buildServerGroups(
            profiles = listOf(profile),
            activeProfileId = null,
            fallbackNodes = emptyList(),
            defaultName = defaultName
        )

        assertEquals("Profile 1", groups.single().name)
        assertEquals("Profile 2", profile.copy(name = "").displayNameOrDefault(1, defaultName))
    }

    @Test
    fun buildServerGroups_fallsBackToActiveNodesWhenNoProfiles() {
        val nodes = listOf(node("a", "A"), node("b", "B"))

        val groups = buildServerGroups(
            profiles = emptyList(),
            activeProfileId = null,
            fallbackNodes = nodes,
            defaultName = defaultName
        )

        assertEquals(1, groups.size)
        assertEquals("Profile 1", groups.single().name)
        assertTrue(groups.single().isActive)
        assertEquals(nodes, groups.single().nodes)
    }

    @Test
    fun filterServerGroups_appliesQueryProtocolCountryPingAndFavorites() {
        val slow = node("a", "🇩🇪 Slow", protocol = "vless", server = "de.example.com")
        val fast = node("b", "🇺🇸 Fast", protocol = "vmess", server = "us.example.com")
        val favorite = node("c", "🇩🇪 Favorite", protocol = "vless", server = "de2.example.com")
        val otherProfile = node("d", "🇺🇸 Other", protocol = "trojan", server = "other.example.com")
        val groups = listOf(
            ServerGroup("p1", "Main", true, listOf(slow, fast, favorite)),
            ServerGroup("p2", "Backup", false, listOf(otherProfile))
        )

        val byCountry = filterServerGroups(
            groups = groups,
            criteria = ServerFilterCriteria(country = "🇺🇸"),
            latencies = emptyMap(),
            favorites = emptySet(),
            sortByPing = false
        )
        assertEquals(listOf("p1", "p2"), byCountry.map { it.profileId })
        assertEquals(listOf("b"), byCountry.first().nodes.map { it.id })
        assertEquals(listOf("d"), byCountry.last().nodes.map { it.id })

        val sorted = filterServerGroups(
            groups = groups,
            criteria = ServerFilterCriteria(),
            latencies = mapOf("a" to 900, "b" to 20),
            favorites = setOf("c"),
            sortByPing = true
        )
        assertEquals(listOf("c", "b", "a"), sorted.first().nodes.map { it.id })
        assertEquals(2, sorted.size)

        val byQueryAndProtocol = filterServerGroups(
            groups = groups,
            criteria = ServerFilterCriteria(query = "de", protocol = "vless"),
            latencies = emptyMap(),
            favorites = emptySet(),
            sortByPing = false
        )
        assertEquals(listOf("a", "c"), byQueryAndProtocol.single().nodes.map { it.id })
        assertFalse(byQueryAndProtocol.any { it.profileId == "p2" })
    }
}
