package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ThemeCatalog
import com.example.game.SusMissionUiState
import com.example.model.ConfirmationMode
import com.example.model.GameThemeId
import com.example.model.PlayerStatus
import com.example.model.TimerOption
import com.example.ui.components.ChunkyButton
import com.example.ui.components.EmojiHeaderBar
import com.example.ui.components.OptionChip
import com.example.ui.components.SusPanel
import com.example.ui.components.hasAllPermissions
import com.example.ui.components.requiredBlePermissions
import com.example.ui.theme.ArchivoFamily
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedDark
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalSusTokens
import com.example.ui.theme.TextMutedOnCream
import com.example.ui.theme.TextOnCream

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostSetupScreen(
    state: SusMissionUiState,
    defaultDemoMode: Boolean,
    onBack: () -> Unit,
    onUpdateConfig: (GameThemeId, TimerOption, ConfirmationMode) -> Unit,
    onLaunchHost: (hostName: String, demoMode: Boolean) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalSusTokens.current
    var hostName by remember { mutableStateOf(state.localPlayerName.ifBlank { "Host" }) }
    var permissionError by remember { mutableStateOf<String?>(null) }

    val blePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            permissionError = null
            onLaunchHost(hostName, false)
        } else {
            permissionError = "Bluetooth permissions are required to advertise a BLE room. You can still use Demo Mode!"
        }
    }

    val selectedTheme = ThemeCatalog.themeById(state.themeId)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = tokens.textPrimary
                )
            }
            Spacer(Modifier.width(6.dp))
            EmojiHeaderBar(
                emoji = selectedTheme.emoji,
                eyebrow = if (defaultDemoMode) "DEMO ROOM SETUP" else "BLE ROOM SETUP",
                title = "Create Room"
            )
        }

        SusPanel {
            Text(
                text = "YOUR PLAYER NAME (HOST ALSO PLAYS)",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = hostName,
                onValueChange = { hostName = it },
                singleLine = true,
                placeholder = { Text("e.g. Jordan") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.accent,
                    unfocusedBorderColor = tokens.panelBorder,
                    focusedTextColor = tokens.textPrimary,
                    unfocusedTextColor = tokens.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("host_name_input")
            )
        }

        // Theme Picker (6 themes)
        SusPanel {
            Text(
                text = "CHOOSE A THEME",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeCatalog.themes().forEach { theme ->
                    OptionChip(
                        label = theme.title,
                        leadingEmoji = theme.emoji,
                        selected = state.themeId == theme.id,
                        accentOverride = Color(theme.accentColorValue),
                        onClick = {
                            onUpdateConfig(theme.id, state.timerOption, state.confirmationMode)
                        },
                        testTag = "theme_chip_${theme.id.rawId}"
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = selectedTheme.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary
            )
            if (selectedTheme.disclaimer != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.5.dp, tokens.accent)
                ) {
                    Text(
                        text = selectedTheme.disclaimer,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = tokens.accent,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // Mission Timer
        SusPanel {
            Text(
                text = "MISSION TIMER (CUMULATIVE 1x / 2x / 3x)",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimerOption.entries.forEach { timer ->
                    OptionChip(
                        label = timer.label,
                        selected = state.timerOption == timer,
                        onClick = {
                            onUpdateConfig(state.themeId, timer, state.confirmationMode)
                        },
                        testTag = "timer_chip_${timer.name.lowercase()}"
                    )
                }
            }
        }

        // Confirmation Mode
        SusPanel {
            Text(
                text = "COMPLETION VERIFICATION",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ConfirmationMode.entries.forEach { mode ->
                    val selected = state.confirmationMode == mode
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_chip_${mode.name.lowercase()}")
                            .clickable { onUpdateConfig(state.themeId, state.timerOption, mode) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) tokens.accent.copy(alpha = 0.18f) else tokens.panelElevated,
                        border = BorderStroke(2.dp, if (selected) tokens.accent else tokens.panelBorder)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) tokens.accent else tokens.textPrimary
                            )
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textSecondary
                            )
                        }
                    }
                }
            }
        }

        if (permissionError != null || state.errorNote != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DangerRed.copy(alpha = 0.15f),
                border = BorderStroke(1.5.dp, DangerRed)
            ) {
                Text(
                    text = permissionError ?: state.errorNote.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DangerRed,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (defaultDemoMode) {
            ChunkyButton(
                text = "Launch Demo Room",
                leadingEmoji = "🤖",
                onClick = { onLaunchHost(hostName, true) },
                testTag = "create_demo_room_button"
            )
        } else {
            ChunkyButton(
                text = "Create BLE Room",
                leadingEmoji = "📡",
                onClick = {
                    val perms = requiredBlePermissions()
                    if (hasAllPermissions(context, perms)) {
                        onLaunchHost(hostName, false)
                    } else {
                        blePermLauncher.launch(perms)
                    }
                },
                testTag = "create_ble_room_button"
            )
            ChunkyButton(
                text = "Or Launch Demo Mode",
                onClick = { onLaunchHost(hostName, true) },
                faceColor = tokens.panelElevated,
                edgeColor = tokens.panelBorder,
                textColor = tokens.textPrimary,
                testTag = "fallback_demo_room_button"
            )
        }
    }
}

@Composable
fun HostLobbyScreen(
    state: SusMissionUiState,
    onApprove: (String) -> Unit,
    onDecline: (String) -> Unit,
    onToggleShowList: () -> Unit,
    onStartGame: () -> Unit,
    onLeave: () -> Unit
) {
    val tokens = LocalSusTokens.current
    val theme = ThemeCatalog.themeById(state.themeId)
    val approvedCount = state.players.count { it.status == PlayerStatus.APPROVED }
    val hasGuest = state.players.any { !it.isHost && it.status == PlayerStatus.APPROVED }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        EmojiHeaderBar(
            emoji = theme.emoji,
            eyebrow = if (state.isDemoMode) "DEMO LOBBY · LOOPBACK" else "BLE LOBBY · ADVERTISING",
            title = "Room ${state.roomCode}",
            trailingBadge = "$approvedCount/8",
            onBack = onLeave
        )

        // QR & Room Code Cream Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(30.dp),
            color = tokens.creamCard,
            border = BorderStroke(2.dp, tokens.accent)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "SCAN TO JOIN",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMutedOnCream
                )
                state.qrBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Room QR Code ${state.roomCode}",
                        modifier = Modifier
                            .size(170.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.phoneFrame
                ) {
                    Text(
                        text = state.roomCode,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontFamily = JetBrainsMonoFamily,
                            letterSpacing = 6.sp
                        ),
                        color = tokens.accent,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
                Text(
                    text = "${theme.title} · ${state.timerOption.label} · ${state.confirmationMode.label}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMutedOnCream
                )
            }
        }

        // Pending Join Requests
        if (state.pendingJoinRequests.isNotEmpty()) {
            SusPanel(borderColor = tokens.accent) {
                Text(
                    text = "JOIN REQUESTS (${state.pendingJoinRequests.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accent
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.pendingJoinRequests.forEach { req ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = req.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    modifier = Modifier
                                        .clickable { onDecline(req.id) }
                                        .testTag("decline_${req.id}"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = DangerRedDark
                                ) {
                                    Text(
                                        text = "Decline",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                                Surface(
                                    modifier = Modifier
                                        .clickable { onApprove(req.id) }
                                        .testTag("approve_${req.id}"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = tokens.accent
                                ) {
                                    Text(
                                        text = "Approve",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = tokens.onAccent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Roster
        SusPanel {
            Text(
                text = "PLAYERS IN ROOM ($approvedCount)",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            state.players.forEach { player ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(tokens.accent)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = player.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.textPrimary
                        )
                    }
                    Text(
                        text = if (player.isHost) "HOST" else "READY",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (player.isHost) tokens.accent else tokens.textSecondary
                    )
                }
            }
        }

        // Mission List Preview Toggle
        SusPanel(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Mission List Preview",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = if (state.showList) "Shown to everyone on their dashboard" else "Hidden (current card only)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                }
                Switch(
                    checked = state.showList,
                    onCheckedChange = { onToggleShowList() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = tokens.onAccent,
                        checkedTrackColor = tokens.accent
                    ),
                    modifier = Modifier.testTag("lobby_preview_toggle")
                )
            }
        }

        if (state.errorNote != null) {
            Text(
                text = state.errorNote,
                style = MaterialTheme.typography.bodyMedium,
                color = DangerRed
            )
        }

        ChunkyButton(
            text = if (hasGuest) "Start Game ($approvedCount Players)" else "Waiting for ≥ 1 Guest…",
            enabled = hasGuest,
            onClick = onStartGame,
            testTag = "start_game_button"
        )
    }
}
