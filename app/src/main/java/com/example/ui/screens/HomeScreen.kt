package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.SusMissionUiState
import com.example.model.AppearanceMode
import com.example.ui.components.ChunkyButton
import com.example.ui.components.EmojiHeaderBar
import com.example.ui.components.OptionChip
import com.example.ui.components.SusPanel
import com.example.ui.theme.ArchivoFamily
import com.example.ui.theme.LocalSusTokens
import com.example.ui.theme.TextMutedOnCream
import com.example.ui.theme.TextOnCream

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    state: SusMissionUiState,
    onHostClick: () -> Unit,
    onJoinClick: () -> Unit,
    onDemoHostClick: () -> Unit,
    onDemoGuestClick: () -> Unit,
    onCycleAppearance: () -> Unit,
    onSelectAppearance: (AppearanceMode) -> Unit
) {
    val tokens = LocalSusTokens.current
    var showRules by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        EmojiHeaderBar(
            emoji = "🕵️",
            eyebrow = "OFFLINE BLE · ZERO BACKEND",
            title = "Sus Mission",
            onCycleAppearance = onCycleAppearance,
            appearanceMode = state.appearanceMode,
            trailingBadge = "MIT · 8P MAX"
        )

        // Cream Hero Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(34.dp),
            color = tokens.creamCard,
            border = BorderStroke(2.dp, tokens.accent)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = tokens.phoneFrame
                ) {
                    Text(
                        text = "SECRET MISSIONS IN ONE ROOM",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.accent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Text(
                    text = "Every high five is suspicious.",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontFamily = ArchivoFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 30.sp,
                        lineHeight = 33.sp
                    ),
                    color = TextOnCream
                )
                Text(
                    text = "Connect over Bluetooth Low Energy with no internet and no accounts. Missions stay E2E encrypted on your own phone until the end-of-night reveal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMutedOnCream
                )
            }
        }

        ChunkyButton(
            text = "Host a Room",
            leadingEmoji = "📡",
            onClick = onHostClick,
            testTag = "home_host_button"
        )

        ChunkyButton(
            text = "Join a Room",
            leadingEmoji = "📷",
            onClick = onJoinClick,
            faceColor = tokens.panelElevated,
            edgeColor = tokens.panelBorder,
            textColor = tokens.textPrimary,
            testTag = "home_join_button"
        )

        // Interactive Demo Mode Panel (LoopbackTransport)
        SusPanel(borderColor = tokens.accent.copy(alpha = 0.5f)) {
            Text(
                text = "INTERACTIVE DEMO MODE (LOOPBACK)",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.accent
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Test the full multiplayer flow on a single phone or emulator with simulated players.",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ChunkyButton(
                    text = "Demo Host",
                    onClick = onDemoHostClick,
                    modifier = Modifier.weight(1f),
                    testTag = "demo_host_button"
                )
                ChunkyButton(
                    text = "Demo Guest",
                    onClick = onDemoGuestClick,
                    modifier = Modifier.weight(1f),
                    faceColor = tokens.panelElevated,
                    edgeColor = tokens.panelBorder,
                    textColor = tokens.textPrimary,
                    testTag = "demo_guest_button"
                )
            }
        }

        // Appearance selector
        SusPanel(contentPadding = PaddingValues(14.dp)) {
            Text(
                text = "APPEARANCE",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppearanceMode.entries.forEach { mode ->
                    OptionChip(
                        label = mode.label,
                        selected = state.appearanceMode == mode,
                        onClick = { onSelectAppearance(mode) },
                        testTag = "appearance_chip_${mode.name.lowercase()}"
                    )
                }
            }
        }

        // Expandable Privacy & BLE Notes
        SusPanel(
            modifier = Modifier.clickable { showRules = !showRules },
            contentPadding = PaddingValues(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HOW PRIVACY & BLE WORK",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accent
                )
                Text(
                    text = if (showRules) "Hide" else "Show",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary
                )
            }
            if (showRules) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "• Hub-and-Spoke BLE: Host runs a GATT server (up to ~7 guests in one room).\n" +
                        "• Zero-Knowledge Hub: Missions generate locally on each phone. Target confirmations use X25519 + AES-GCM sealed boxes.\n" +
                        "• Host Anti-Cheat: Viewing the game room requires unanimous approval from all players.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }
        }
    }
}
