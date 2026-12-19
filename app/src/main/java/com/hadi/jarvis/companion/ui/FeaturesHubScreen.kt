package com.hadi.jarvis.companion.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hadi.jarvis.companion.ui.theme.GlassBadge
import com.hadi.jarvis.companion.ui.theme.GlassCard
import com.hadi.jarvis.companion.ui.theme.GlassEmptyState
import com.hadi.jarvis.companion.ui.theme.GlassIconBadge
import com.hadi.jarvis.companion.ui.theme.GlassStatusChip
import com.hadi.jarvis.companion.ui.theme.JarvisColors
import com.hadi.jarvis.companion.ui.theme.JarvisRadius
import com.hadi.jarvis.companion.ui.theme.JarvisSpacing

@Composable
fun FeaturesHubScreen(
    statuses: Map<FeatureId, String>,
    enabledFlags: Map<FeatureId, Boolean>,
    onOpenFeature: (FeatureId) -> Unit,
    onToggleFeature: (FeatureId, Boolean) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<FeatureCategory?>(null) }

    val filtered = remember(query, selectedCategory) {
        FeatureHubCatalog.filter(query, selectedCategory)
    }
    val activeCount = remember(enabledFlags) {
        enabledFlags.values.count { it }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = JarvisSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 860.dp)
                .weight(1f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = JarvisSpacing.xs, bottom = JarvisSpacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Features",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "All 12 capabilities, live status & instant toggles",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                GlassBadge(
                    text = "$activeCount active",
                    color = JarvisColors.AccentGold,
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        text = "Search features (prayer, focus, ledger…)",
                        color = JarvisColors.TextMuted,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(JarvisRadius.xl),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JarvisColors.AccentGold.copy(alpha = 0.6f),
                    unfocusedBorderColor = JarvisColors.GlassBorder,
                    focusedContainerColor = JarvisColors.GlassBase.copy(alpha = 0.7f),
                    unfocusedContainerColor = JarvisColors.GlassBase.copy(alpha = 0.55f),
                    focusedTextColor = JarvisColors.TextPrimary,
                    unfocusedTextColor = JarvisColors.TextPrimary,
                    cursorColor = JarvisColors.AccentGold,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = JarvisSpacing.xs)
                    .testTag("features_search_input"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = JarvisSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            ) {
                GlassStatusChip(
                    label = "All",
                    accent = selectedCategory == null,
                    onClick = { selectedCategory = null },
                )
                FeatureCategory.entries.forEach { cat ->
                    GlassStatusChip(
                        label = cat.label,
                        accent = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val columns = if (maxWidth >= 620.dp) 3 else 2
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
                    contentPadding = PaddingValues(bottom = 110.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .testTag("features_grid"),
                ) {
                    if (filtered.isEmpty()) {
                        item(span = { GridItemSpan(columns) }) {
                            GlassEmptyState(
                                icon = JarvisIcons.Features,
                                title = "No matching features",
                                description = "Clear the search filter to browse all 12 Jarvis capabilities.",
                                actionLabel = "Show all",
                                onAction = {
                                    query = ""
                                    selectedCategory = null
                                },
                            )
                        }
                    } else {
                        items(filtered, key = { it.id.name }) { meta ->
                            val isOn = enabledFlags[meta.id] ?: false
                            val status = statuses[meta.id] ?: "Ready"
                            FeatureGridCard(
                                meta = meta,
                                icon = featureIconFor(meta.id),
                                status = status,
                                enabled = isOn,
                                onClick = { onOpenFeature(meta.id) },
                                onToggle = { checked -> onToggleFeature(meta.id, checked) },
                            )
                        }
                    }
                    item(span = { GridItemSpan(columns) }) {
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureGridCard(
    meta: FeatureTileMeta,
    icon: ImageVector,
    status: String,
    enabled: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    GlassCard(
        accentBorder = enabled,
        onClick = onClick,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.testTag("feature_tile_${meta.id.name.lowercase()}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconBadge(
                icon = icon,
                tint = if (enabled) JarvisColors.AccentGold else JarvisColors.TextSecondary,
                size = 38.dp,
            )
            if (meta.supportsToggle) {
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.OnAccent,
                        checkedTrackColor = JarvisColors.AccentGold,
                        uncheckedTrackColor = JarvisColors.SurfaceElevated,
                    ),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = meta.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = meta.shortDescription,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = status,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) JarvisColors.AccentGoldSoft else JarvisColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

fun featureIconFor(id: FeatureId): ImageVector = when (id) {
    FeatureId.PRAYER -> JarvisIcons.Prayer
    FeatureId.FOCUS -> JarvisIcons.Focus
    FeatureId.ORGANIZER -> JarvisIcons.Organizer
    FeatureId.NOTIFICATIONS -> JarvisIcons.Bell
    FeatureId.SCREEN_CONTROL -> JarvisIcons.ScreenControl
    FeatureId.LEDGER -> JarvisIcons.Ledger
    FeatureId.COMPANION -> JarvisIcons.Companion
    FeatureId.EMERGENCY -> JarvisIcons.Emergency
    FeatureId.DOCTOR -> JarvisIcons.Doctor
    FeatureId.PAPER -> JarvisIcons.Paper
    FeatureId.VOICE -> JarvisIcons.Voice
    FeatureId.BRAINS -> JarvisIcons.Brain
}
