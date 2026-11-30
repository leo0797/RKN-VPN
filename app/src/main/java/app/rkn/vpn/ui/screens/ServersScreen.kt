package app.rkn.vpn.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.rkn.vpn.R
import app.rkn.vpn.data.AppState
import app.rkn.vpn.data.ProxyNode
import app.rkn.vpn.data.SubscriptionProfile
import app.rkn.vpn.data.displayNameOrDefault
import app.rkn.vpn.ui.components.EmptyState
import app.rkn.vpn.ui.components.HelpButton
import app.rkn.vpn.ui.components.LetterAvatar
import app.rkn.vpn.ui.components.PingChip
import app.rkn.vpn.ui.components.ProtocolBadge
import app.rkn.vpn.ui.components.ScreenHeader
import app.rkn.vpn.ui.components.SingleLineLabel
import app.rkn.vpn.vpn.VpnController

internal data class ServerGroup(
    val profileId: String?,
    val name: String,
    val isActive: Boolean,
    val nodes: List<ProxyNode>
)

internal data class ServerFilterCriteria(
    val query: String = "",
    val protocol: String? = null,
    val country: String? = null
)

/** Все профили в порядке хранения; active помечается, но не перемещается. */
internal fun buildServerGroups(
    profiles: List<SubscriptionProfile>,
    activeProfileId: String?,
    fallbackNodes: List<ProxyNode>,
    defaultName: (Int) -> String
): List<ServerGroup> {
    if (profiles.isEmpty()) {
        return if (fallbackNodes.isEmpty()) {
            emptyList()
        } else {
            listOf(
                ServerGroup(
                    profileId = null,
                    name = defaultName(0),
                    isActive = true,
                    nodes = fallbackNodes
                )
            )
        }
    }
    return profiles.mapIndexed { index, profile ->
        ServerGroup(
            profileId = profile.id,
            name = profile.displayNameOrDefault(index, defaultName),
            isActive = profile.id == activeProfileId,
            nodes = profile.nodes
        )
    }
}

internal fun filterServerGroups(
    groups: List<ServerGroup>,
    criteria: ServerFilterCriteria,
    latencies: Map<String, Int?>,
    favorites: Set<String>,
    sortByPing: Boolean
): List<ServerGroup> = groups.mapNotNull { group ->
    val matched = group.nodes.filter { node ->
        val matchesQuery = criteria.query.isBlank() ||
            node.name.contains(criteria.query, ignoreCase = true) ||
            node.server.contains(criteria.query, ignoreCase = true) ||
            node.protocol.contains(criteria.query, ignoreCase = true)
        val matchesProtocol = criteria.protocol == null ||
            node.protocol.equals(criteria.protocol, ignoreCase = true)
        val matchesCountry = criteria.country == null ||
            leadingFlagEmoji(node.name) == criteria.country
        matchesQuery && matchesProtocol && matchesCountry
    }
    if (matched.isEmpty()) return@mapNotNull null
    val sorted = if (sortByPing) {
        matched.sortedWith(
            compareBy<ProxyNode> { latencies[it.id] ?: Int.MAX_VALUE }
                .thenBy { it.name.lowercase() }
        )
    } else {
        matched
    }
    group.copy(nodes = sorted.sortedByDescending { it.id in favorites })
}

@Composable
fun ServersScreen(
    state: AppState,
    onSelect: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onPingAll: () -> Unit,
    onBest: () -> Unit,
    onCheckHealth: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var sortByPing by remember { mutableStateOf(false) }
    var protocolFilter by remember { mutableStateOf<String?>(null) }
    var countryFilter by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        VpnController.autoPingServersIfNeeded()
    }

    val profileDefaultNames = (0 until maxOf(state.profiles.size, 1)).map { index ->
        stringResource(R.string.profile_default_name, index + 1)
    }
    val groups = remember(state.profiles, state.activeProfileId, state.nodes, profileDefaultNames) {
        buildServerGroups(state.profiles, state.activeProfileId, state.nodes) { index ->
            profileDefaultNames.getOrElse(index) { "" }
        }
    }
    val allNodes = remember(groups) { groups.flatMap { it.nodes } }
    val protocols = remember(allNodes) {
        allNodes.map { it.protocol }.distinct().sorted()
    }
    val countries = remember(allNodes) {
        allNodes.mapNotNull { leadingFlagEmoji(it.name) }.distinct()
    }

    val filteredGroups = remember(
        groups, query, sortByPing, protocolFilter, countryFilter, state.effectiveLatencies, state.favoriteIds
    ) {
        filterServerGroups(
            groups = groups,
            criteria = ServerFilterCriteria(query, protocolFilter, countryFilter),
            latencies = state.effectiveLatencies,
            favorites = state.favoriteIds,
            sortByPing = sortByPing
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.servers),
            subtitle = if (allNodes.isEmpty()) {
                stringResource(R.string.servers_empty_load)
            } else {
                stringResource(R.string.nodes_count, allNodes.size)
            },
            actions = {
                HelpButton(
                    title = stringResource(R.string.help_check_title),
                    text = stringResource(R.string.help_check_text)
                )
                IconButton(onClick = onRefresh, enabled = !state.refreshing) {
                    if (state.refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh_subscription_cd))
                    }
                }
            }
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            placeholder = { Text(stringResource(R.string.search_servers_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp)
        )

        if (protocols.isNotEmpty() || countries.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (countries.isNotEmpty()) {
                    FilterChip(
                        selected = countryFilter == null,
                        onClick = { countryFilter = null },
                        label = { SingleLineLabel(stringResource(R.string.filter_all)) }
                    )
                    countries.forEach { flag ->
                        FilterChip(
                            selected = countryFilter == flag,
                            onClick = { countryFilter = if (countryFilter == flag) null else flag },
                            label = { Text(flag) }
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (protocols.isNotEmpty()) {
                    FilterChip(
                        selected = protocolFilter == null,
                        onClick = { protocolFilter = null },
                        label = { SingleLineLabel(stringResource(R.string.filter_all)) }
                    )
                    protocols.forEach { proto ->
                        FilterChip(
                            selected = protocolFilter?.equals(proto, ignoreCase = true) == true,
                            onClick = {
                                protocolFilter = if (protocolFilter?.equals(proto, ignoreCase = true) == true) null else proto
                            },
                            label = { SingleLineLabel(proto.uppercase()) }
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = onPingAll, enabled = state.nodes.isNotEmpty()) {
                Text(stringResource(R.string.ping_all))
            }
            OutlinedButton(
                onClick = onCheckHealth,
                enabled = state.healthAvailable && !state.healthChecking && state.nodes.isNotEmpty()
            ) {
                Text(stringResource(if (state.healthChecking) R.string.checking else R.string.through_vpn))
            }
            Button(onClick = onBest, enabled = state.nodes.isNotEmpty()) {
                Text(stringResource(R.string.best))
            }
            Spacer(Modifier.weight(1f))
            FilterChip(
                selected = sortByPing,
                onClick = { sortByPing = !sortByPing },
                label = { SingleLineLabel(text = stringResource(R.string.sort_by_ping)) }
            )
        }

        if (filteredGroups.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize()) {
                EmptyState(
                    icon = painterResource(R.drawable.ic_servers),
                    title = stringResource(if (allNodes.isEmpty()) R.string.no_servers else R.string.nothing_found),
                    text = if (allNodes.isEmpty()) {
                        stringResource(R.string.no_servers_text)
                    } else {
                        stringResource(R.string.change_search)
                    }
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filteredGroups.forEach { group ->
                    val groupKey = group.profileId ?: "fallback"
                    item(key = "header-$groupKey") {
                        ProfileGroupHeader(group = group)
                    }
                    items(group.nodes, key = { "$groupKey-${it.id}" }) { node ->
                        NodeRow(
                            node = node,
                            ping = state.effectiveLatencies[node.id],
                            selected = group.isActive && node.id == state.selectedId,
                            favorite = node.id in state.favoriteIds,
                            modifier = Modifier.padding(start = 8.dp),
                            onClick = { onSelect(group.profileId.orEmpty(), node.id) },
                            onToggleFavorite = { VpnController.toggleFavorite(node.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileGroupHeader(group: ServerGroup) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (group.isActive) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SingleLineLabel(
                    text = group.name,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = stringResource(R.string.nodes_count, group.nodes.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (group.isActive) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.profile_active),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun NodeRow(
    node: ProxyNode,
    ping: Int?,
    selected: Boolean,
    favorite: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LetterAvatar(text = node.name, seed = node.id.hashCode())
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProtocolBadge(node.protocol)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${node.server}:${node.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                if (favorite) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = stringResource(R.string.favorite_remove),
                        tint = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        text = "☆",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            PingChip(ping)
            if (selected) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = stringResource(R.string.selected_cd),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

internal fun leadingFlagEmoji(name: String): String? {
    val trimmed = name.trimStart()
    if (trimmed.length < 4) return null
    val first = Character.codePointAt(trimmed, 0)
    val firstChars = Character.charCount(first)
    if (trimmed.length < firstChars + 2) return null
    val second = Character.codePointAt(trimmed, firstChars)
    val secondChars = Character.charCount(second)
    if (!isRegionalIndicator(first) || !isRegionalIndicator(second)) return null
    return trimmed.substring(0, firstChars + secondChars)
}

private fun isRegionalIndicator(codePoint: Int): Boolean = codePoint in 0x1F1E6..0x1F1FF
