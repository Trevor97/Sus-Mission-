package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.ThemeCatalog
import com.example.game.SusMissionUiState
import com.example.transport.DiscoveredRoom
import com.example.ui.components.ChunkyButton
import com.example.ui.components.EmojiHeaderBar
import com.example.ui.components.QrScannerBox
import com.example.ui.components.SusPanel
import com.example.ui.components.hasAllPermissions
import com.example.ui.components.requiredBlePermissions
import com.example.ui.theme.DangerRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalSusTokens

@Composable
fun JoinScanScreen(
    state: SusMissionUiState,
    onBack: () -> Unit,
    onScanBle: (codeFilter: String) -> Unit,
    onQrDetected: (rawQr: String, playerName: String) -> Unit,
    onJoinRoom: (room: DiscoveredRoom, playerName: String) -> Unit,
    onStartDemoGuest: (playerName: String) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalSusTokens.current
    var playerName by remember { mutableStateOf(state.localPlayerName.ifBlank { "Player" }) }
    var codeFilter by remember { mutableStateOf("") }
    var permError by remember { mutableStateOf<String?>(null) }

    val blePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            permError = null
            onScanBle(codeFilter)
        } else {
            permError = "Bluetooth permissions are required to scan nearby BLE rooms."
        }
    }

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
                emoji = "📷",
                eyebrow = "PROXIMITY JOIN",
                title = "Join a Room"
            )
        }

        SusPanel {
            Text(
                text = "YOUR DISPLAY NAME",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = playerName,
                onValueChange = { playerName = it },
                singleLine = true,
                placeholder = { Text("e.g. Alex") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.accent,
                    unfocusedBorderColor = tokens.panelBorder,
                    focusedTextColor = tokens.textPrimary,
                    unfocusedTextColor = tokens.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("guest_name_input")
            )
        }

        QrScannerBox(
            onQrDetected = { raw -> onQrDetected(raw, playerName) }
        )

        SusPanel {
            Text(
                text = "OR ENTER 4-LETTER ROOM CODE",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = codeFilter,
                onValueChange = { codeFilter = it.uppercase().take(4) },
                singleLine = true,
                placeholder = { Text("e.g. KQXP") },
                textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.accent,
                    unfocusedBorderColor = tokens.panelBorder,
                    focusedTextColor = tokens.textPrimary,
                    unfocusedTextColor = tokens.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("room_code_input")
            )
            Spacer(Modifier.height(10.dp))
            ChunkyButton(
                text = "Scan Nearby BLE Rooms",
                leadingEmoji = "🔍",
                onClick = {
                    val perms = requiredBlePermissions()
                    if (hasAllPermissions(context, perms)) {
                        onScanBle(codeFilter)
                    } else {
                        blePermLauncher.launch(perms)
                    }
                },
                testTag = "scan_ble_button"
            )
        }

        if (state.discoveredRooms.isNotEmpty()) {
            SusPanel(borderColor = tokens.accent) {
                Text(
                    text = "NEARBY ROOMS",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accent
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.discoveredRooms.forEach { room ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJoinRoom(room, playerName) }
                                .testTag("discovered_room_${room.roomCode}"),
                            shape = RoundedCornerShape(14.dp),
                            color = tokens.panelElevated,
                            border = BorderStroke(1.5.dp, tokens.accent)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Room ${room.roomCode}",
                                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                                        color = tokens.accent
                                    )
                                    Text(
                                        text = "${room.advertisedName} · ${room.rssi} dBm",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = tokens.textSecondary
                                    )
                                }
                                Text(
                                    text = "JOIN →",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = tokens.accent
                                )
                            }
                        }
                    }
                }
            }
        }

        if (permError != null || state.errorNote != null) {
            Text(
                text = permError ?: state.errorNote.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = DangerRed
            )
        }

        ChunkyButton(
            text = "Try Guest Demo Instead",
            leadingEmoji = "🤖",
            onClick = { onStartDemoGuest(playerName) },
            faceColor = tokens.panelElevated,
            edgeColor = tokens.panelBorder,
            textColor = tokens.textPrimary,
            testTag = "join_demo_guest_button"
        )
    }
}

@Composable
fun GuestWaitScreen(
    state: SusMissionUiState,
    onLeave: () -> Unit
) {
    val tokens = LocalSusTokens.current
    val theme = ThemeCatalog.themeById(state.themeId)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        EmojiHeaderBar(
            emoji = theme.emoji,
            eyebrow = "ROOM ${state.roomCode}",
            title = "Sus Mission · ${state.localPlayerName}",
            trailingBadge = if (state.isDemoMode) "DEMO" else "BLE"
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(30.dp),
            color = tokens.creamCard,
            border = BorderStroke(2.dp, tokens.accent)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "LOBBY STATUS",
                    style = MaterialTheme.typography.labelSmall,
                    color = com.example.ui.theme.TextMutedOnCream
                )
                Text(
                    text = state.statusNote ?: "Waiting for the host to start…",
                    style = MaterialTheme.typography.headlineMedium,
                    color = com.example.ui.theme.TextOnCream
                )
                Text(
                    text = "Your X25519 keypair is generated locally. Missions won't leave your device until the end-of-night reveal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = com.example.ui.theme.TextMutedOnCream
                )
            }
        }

        if (state.players.isNotEmpty()) {
            SusPanel {
                Text(
                    text = "PLAYERS IN ROOM (${state.players.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary
                )
                Spacer(Modifier.height(8.dp))
                state.players.forEach { p ->
                    Text(
                        text = "• ${p.name}${if (p.isHost) " (Host)" else ""}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (p.id == state.localPlayerId) tokens.accent else tokens.textPrimary,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        ChunkyButton(
            text = "Leave Room",
            onClick = onLeave,
            faceColor = tokens.panelElevated,
            edgeColor = tokens.panelBorder,
            textColor = tokens.textPrimary,
            testTag = "guest_wait_leave_button"
        )
    }
}
