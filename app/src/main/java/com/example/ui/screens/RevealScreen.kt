package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ThemeCatalog
import com.example.game.GameUtils
import com.example.game.SusMissionUiState
import com.example.model.MissionStatus
import com.example.ui.components.ChunkyButton
import com.example.ui.components.EmojiHeaderBar
import com.example.ui.components.SusPanel
import com.example.ui.theme.ArchivoFamily
import com.example.ui.theme.DangerRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalSusTokens
import com.example.ui.theme.TextMutedOnCream
import com.example.ui.theme.TextOnCream

@Composable
fun RevealScreen(
    state: SusMissionUiState,
    onRevealNext: () -> Unit,
    onBackHome: () -> Unit
) {
    val tokens = LocalSusTokens.current
    val theme = ThemeCatalog.themeById(state.themeId)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        EmojiHeaderBar(
            emoji = "🎭",
            eyebrow = "${theme.title} · END OF NIGHT",
            title = if (state.revealFinishedAll) "Final Awards" else "Mission Reveal",
            trailingBadge = if (state.revealFinishedAll) "DONE" else "${(state.revealIndex + 1).coerceAtLeast(1)}/${state.revealedResults.size.coerceAtLeast(1)}"
        )

        if (!state.revealFinishedAll) {
            val current = state.revealedResults.getOrNull(state.revealIndex)
            if (current == null) {
                SusPanel {
                    Text(
                        text = "Collecting encrypted mission logs from devices…",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary
                    )
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(34.dp),
                    color = tokens.creamCard,
                    border = BorderStroke(2.dp, tokens.accent)
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "LAST PLACE FIRST",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMutedOnCream
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = tokens.phoneFrame
                            ) {
                                Text(
                                    text = "${current.points} PTS",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tokens.accent,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        Text(
                            text = current.playerName,
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontFamily = ArchivoFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 28.sp
                            ),
                            color = TextOnCream
                        )

                        if (current.missions.isEmpty()) {
                            Text(
                                text = "Awaiting mission upload from ${current.playerName}…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMutedOnCream
                            )
                        } else {
                            current.missions.forEach { m ->
                                val glyph = when (m.status) {
                                    MissionStatus.COMPLETED -> "✓"
                                    MissionStatus.FAILED -> "✗"
                                    MissionStatus.PENDING, MissionStatus.AWAITING_CONFIRMATION -> "○"
                                }
                                val statusLabel = when (m.status) {
                                    MissionStatus.COMPLETED -> m.elapsedMs?.let { GameUtils.formatDurationMs(it) } ?: "Done"
                                    MissionStatus.FAILED -> "Failed"
                                    MissionStatus.PENDING, MissionStatus.AWAITING_CONFIRMATION -> "never attempted"
                                }
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = tokens.phoneFrame
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = glyph,
                                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                                            color = when (m.status) {
                                                MissionStatus.COMPLETED -> tokens.accent
                                                MissionStatus.FAILED -> DangerRed
                                                else -> tokens.textSecondary
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = m.text,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = tokens.textPrimary
                                            )
                                            Text(
                                                text = statusLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (m.status == MissionStatus.COMPLETED) tokens.accent else tokens.textSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.isHost) {
                val hasMore = state.revealIndex + 1 < state.revealedResults.size
                ChunkyButton(
                    text = if (hasMore) "Reveal Next Player" else "Show Final Awards",
                    leadingEmoji = "👀",
                    onClick = onRevealNext,
                    testTag = "reveal_next_button"
                )
            } else {
                Text(
                    text = "Host is stepping through everyone's secret missions…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }
        } else {
            // Awards Showcase
            state.awards.forEach { award ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = tokens.creamCard,
                    border = BorderStroke(2.dp, tokens.accent)
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(text = award.emoji, fontSize = 30.sp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = award.title.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMutedOnCream
                            )
                            Text(
                                text = award.playerName,
                                style = MaterialTheme.typography.headlineMedium,
                                color = TextOnCream
                            )
                            Text(
                                text = "${award.subtitle} · ${award.statLabel}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMutedOnCream
                            )
                        }
                    }
                }
            }

            LeaderboardPanel(players = state.players)

            Spacer(Modifier.height(4.dp))
            ChunkyButton(
                text = "Back to Home",
                onClick = onBackHome,
                testTag = "reveal_home_button"
            )
        }
    }
}
