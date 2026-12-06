package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ThemeCatalog
import com.example.game.GameUtils
import com.example.game.SusMissionUiState
import com.example.model.AccessState
import com.example.model.FeedEvent
import com.example.model.MissionStatus
import com.example.model.PendingClaim
import com.example.model.PlayerSummary
import com.example.model.RoomPhase
import com.example.model.TimerOption
import com.example.protocol.AccessReqPayload
import com.example.ui.components.ChunkyButton
import com.example.ui.components.CreamMissionCard
import com.example.ui.components.EmojiHeaderBar
import com.example.ui.components.RingTimerWithCounters
import com.example.ui.components.ScorePillsRow
import com.example.ui.components.SusPanel
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedDark
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalSusTokens
import com.example.ui.theme.WarningAmber

@Composable
fun PlayerDashboardScreen(
    state: SusMissionUiState,
    onCompleteMission: () -> Unit,
    onFailMission: () -> Unit,
    onShuffleMissions: () -> Unit,
    onAnswerClaim: (PendingClaim, Boolean) -> Unit,
    onAnswerAccessRequest: (Boolean) -> Unit,
    onRequestOpenGameRoom: () -> Unit,
    onToggleDemoDenyAccess: () -> Unit,
    onToggleDemoOutOfRange: () -> Unit,
    onDemoEndGame: () -> Unit,
    onCycleAppearance: () -> Unit
) {
    val tokens = LocalSusTokens.current
    val theme = ThemeCatalog.themeById(state.themeId)
    val activeMission = state.activeMission
    val allResolved = state.pendingCount == 0
    val pointsWorth = GameUtils.missionPoints(state.timerOption)

    val (timerProgress, centerLabel) = if (state.timerOption == TimerOption.OFF || activeMission == null || allResolved) {
        null to "∞"
    } else {
        val totalWindowMs = activeMission.slot * state.timerOption.seconds * 1000L
        val deadline = activeMission.deadlineHostMs ?: state.nowHostTimeMs
        val remainingMs = (deadline - state.nowHostTimeMs).coerceAtLeast(0L)
        val frac = (remainingMs.toFloat() / totalWindowMs.toFloat()).coerceIn(0f, 1f)
        frac to GameUtils.formatDurationMs(remainingMs)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        EmojiHeaderBar(
            emoji = theme.emoji,
            eyebrow = theme.title,
            title = "Sus Mission · ${state.localPlayerName}",
            onCycleAppearance = onCycleAppearance,
            appearanceMode = state.appearanceMode,
            trailingBadge = if (state.isHost) "HOST" else "ROOM ${state.roomCode}"
        )

        // Resilience banners
        if (state.outOfRange || state.hostDropped || state.phase == RoomPhase.PAUSED_HOST_DROP) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = WarningAmber.copy(alpha = 0.16f),
                border = BorderStroke(2.dp, WarningAmber)
            ) {
                Text(
                    text = if (state.hostDropped || state.phase == RoomPhase.PAUSED_HOST_DROP) {
                        "⚠ Host dropped — timers paused until host returns."
                    } else {
                        "📡 Out of range — reconnecting to host…"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = WarningAmber,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Guests only: score pills for all players
        if (!state.isHost && state.players.isNotEmpty()) {
            ScorePillsRow(players = state.players, viewerId = state.localPlayerId)
        }

        // Incoming Host Anti-Cheat Access Request prompt
        state.incomingAccessRequest?.let { req ->
            AccessPromptCard(req = req, onAnswer = onAnswerAccessRequest)
        }

        // Incoming E2E-decrypted Target Confirmation Claims
        state.pendingClaims.forEach { claim ->
            IncomingClaimCard(claim = claim, onAnswer = { allow -> onAnswerClaim(claim, allow) })
        }

        // Ring Timer + Mono Counters
        RingTimerWithCounters(
            progress = timerProgress,
            centerLabel = centerLabel,
            doneCount = state.doneCount,
            pendingCount = state.pendingCount,
            failedCount = state.failedCount
        )

        // Big 40dp-radius Cream Mission Card
        CreamMissionCard(
            slot = activeMission?.slot ?: 3,
            totalSlots = state.localMissions.size.coerceAtLeast(3),
            pointsWorth = pointsWorth,
            missionText = activeMission?.text ?: "",
            awaitingConfirmation = activeMission?.status == MissionStatus.AWAITING_CONFIRMATION,
            targetName = activeMission?.targetName ?: "",
            allResolved = allResolved,
            doneCount = state.doneCount,
            failedCount = state.failedCount
        )

        // Primary Mission Action Buttons
        if (!allResolved && activeMission != null) {
            val isPending = activeMission.status == MissionStatus.PENDING
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ChunkyButton(
                    text = "Not completed",
                    onClick = onFailMission,
                    modifier = Modifier.weight(1f),
                    faceColor = tokens.panelElevated,
                    edgeColor = tokens.panelBorder,
                    textColor = tokens.textPrimary,
                    testTag = "mission_fail_button"
                )
                ChunkyButton(
                    text = if (isPending) "Completed" else "Pending…",
                    enabled = isPending,
                    onClick = onCompleteMission,
                    modifier = Modifier.weight(1f),
                    testTag = "mission_done_button"
                )
            }

            ChunkyButton(
                text = if (state.canShuffle) "Shuffle my missions" else "Shuffle disabled (<2 left)",
                enabled = state.canShuffle,
                onClick = onShuffleMissions,
                faceColor = tokens.panel,
                edgeColor = tokens.panelBorder,
                textColor = tokens.textPrimary,
                testTag = "shuffle_missions_button"
            )
        }

        // Optional Mission List Preview (when Host enabled showList)
        if (state.showList && state.localMissions.isNotEmpty()) {
            SusPanel {
                Text(
                    text = "ALL YOUR MISSIONS",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accent
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.localMissions.forEach { m ->
                        val glyph = when (m.status) {
                            MissionStatus.COMPLETED -> "✓"
                            MissionStatus.FAILED -> "✗"
                            MissionStatus.PENDING, MissionStatus.AWAITING_CONFIRMATION -> "○"
                        }
                        val glyphColor = when (m.status) {
                            MissionStatus.COMPLETED -> tokens.accent
                            MissionStatus.FAILED -> DangerRed
                            else -> tokens.textSecondary
                        }
                        val countdown = m.deadlineHostMs?.let { dl ->
                            if (m.status == MissionStatus.PENDING || m.status == MissionStatus.AWAITING_CONFIRMATION) {
                                GameUtils.formatDurationMs((dl - state.nowHostTimeMs).coerceAtLeast(0L))
                            } else null
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = glyph,
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = glyphColor
                            )
                            Text(
                                text = m.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (countdown != null) {
                                Text(
                                    text = countdown,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tokens.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Host Anti-Cheat "Open game room" gate (Host hides leaderboard & feed here)
        if (state.isHost) {
            SusPanel(borderColor = tokens.accent.copy(alpha = 0.55f)) {
                Text(
                    text = "HOST GAME ROOM (ANTI-CHEAT LOCKED)",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accent
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when (state.accessState) {
                        AccessState.REQUESTING -> "Waiting for unanimous approval from all players…"
                        AccessState.DENIED -> "Denied by ${state.accessDeniedByName ?: "a player"}. Ask permission again to peek."
                        else -> "Scores and the room feed stay hidden until every player approves."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.accessState == AccessState.DENIED) DangerRed else tokens.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                ChunkyButton(
                    text = if (state.accessState == AccessState.REQUESTING) "Waiting for Votes…" else "Open game room",
                    enabled = state.accessState != AccessState.REQUESTING,
                    onClick = onRequestOpenGameRoom,
                    testTag = "open_game_room_button"
                )
            }
        } else {
            // Guests see live leaderboard & activity feed
            LeaderboardPanel(players = state.players)
            ActivityFeedPanel(events = state.events)
        }

        // Demo Mode quick simulator strip
        if (state.isDemoMode) {
            SusPanel(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = "DEMO SIMULATOR CONTROLS",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accent
                )
                Spacer(Modifier.height(8.dp))
                if (state.isHost) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Bot denies next Game Room request",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textPrimary
                        )
                        Switch(
                            checked = state.demoDenyNextAccess,
                            onCheckedChange = { onToggleDemoDenyAccess() }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Simulate Alex out of range",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textPrimary
                        )
                        Switch(
                            checked = state.demoOutOfRangeSimulated,
                            onCheckedChange = { onToggleDemoOutOfRange() }
                        )
                    }
                } else {
                    ChunkyButton(
                        text = "Simulate Host Ending Game",
                        onClick = onDemoEndGame,
                        faceColor = tokens.panelElevated,
                        edgeColor = tokens.panelBorder,
                        textColor = tokens.textPrimary,
                        testTag = "demo_trigger_end_button"
                    )
                }
            }
        }
    }
}

@Composable
fun GameRoomScreen(
    state: SusMissionUiState,
    onToggleShowList: () -> Unit,
    onEndGame: () -> Unit,
    onBackToMyMissions: () -> Unit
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
            emoji = "🔓",
            eyebrow = "${theme.title} · UNLOCKED BY PLAYERS",
            title = "Game Room",
            trailingBadge = "ROOM ${state.roomCode}"
        )

        LeaderboardPanel(players = state.players)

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
                        text = if (state.showList) "Visible to all players" else "Hidden",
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
                    )
                )
            }
        }

        ActivityFeedPanel(events = state.events)

        ChunkyButton(
            text = "Back to my missions",
            onClick = onBackToMyMissions,
            faceColor = tokens.panelElevated,
            edgeColor = tokens.panelBorder,
            textColor = tokens.textPrimary,
            testTag = "back_to_missions_button"
        )

        ChunkyButton(
            text = "End Game & Reveal",
            leadingEmoji = "🎭",
            onClick = onEndGame,
            faceColor = DangerRed,
            edgeColor = DangerRedDark,
            textColor = Color.White,
            testTag = "end_game_button"
        )
    }
}

@Composable
private fun IncomingClaimCard(
    claim: PendingClaim,
    onAnswer: (Boolean) -> Unit
) {
    val tokens = LocalSusTokens.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = tokens.creamCard,
        border = BorderStroke(2.dp, tokens.accent)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "🔐 CONFIRM MISSION FOR ${claim.senderName.uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = com.example.ui.theme.TextMutedOnCream
            )
            Text(
                text = claim.missionText,
                style = MaterialTheme.typography.titleMedium,
                color = com.example.ui.theme.TextOnCream
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onAnswer(false) }
                        .testTag("deny_claim_${claim.claimId}"),
                    shape = RoundedCornerShape(14.dp),
                    color = DangerRed
                ) {
                    Text(
                        text = "Not true",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 12.dp)
                    )
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onAnswer(true) }
                        .testTag("confirm_claim_${claim.claimId}"),
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.phoneFrame
                ) {
                    Text(
                        text = "Confirm ✓",
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.accent,
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AccessPromptCard(
    req: AccessReqPayload,
    onAnswer: (Boolean) -> Unit
) {
    val tokens = LocalSusTokens.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = tokens.creamCard,
        border = BorderStroke(2.dp, WarningAmber)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "HOST ACCESS REQUEST",
                style = MaterialTheme.typography.labelSmall,
                color = com.example.ui.theme.TextMutedOnCream
            )
            Text(
                text = "The host wants to view the game room. They'll see scores, not missions. Allow it?",
                style = MaterialTheme.typography.titleMedium,
                color = com.example.ui.theme.TextOnCream
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onAnswer(false) }
                        .testTag("access_deny_${req.requestId}"),
                    shape = RoundedCornerShape(14.dp),
                    color = DangerRed
                ) {
                    Text(
                        text = "Deny",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp)
                    )
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onAnswer(true) }
                        .testTag("access_allow_${req.requestId}"),
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.phoneFrame
                ) {
                    Text(
                        text = "Allow",
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.accent,
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun LeaderboardPanel(players: List<PlayerSummary>) {
    val tokens = LocalSusTokens.current
    val ranked = GameUtils.sortedLeaderboard(players)
    val mostRoastedId = ranked.maxByOrNull { it.fails }?.takeIf { it.fails > 0 }?.id

    SusPanel {
        Text(
            text = "LEADERBOARD",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.accent
        )
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ranked.forEachIndexed { idx, player ->
                val tag = when {
                    idx == 0 && player.points > 0 -> "Smoothest operator"
                    player.id == mostRoastedId -> "Most roasted"
                    else -> null
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (idx == 0) "👑" else "#${idx + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.accent
                        )
                        Column {
                            Text(
                                text = player.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.textPrimary
                            )
                            if (tag != null) {
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (tag == "Most roasted") DangerRed else tokens.accent
                                )
                            }
                        }
                    }
                    Text(
                        text = "${player.points} pts · ${player.completions}✓",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun ActivityFeedPanel(events: List<FeedEvent>) {
    val tokens = LocalSusTokens.current
    SusPanel {
        Text(
            text = "ROOM ACTIVITY",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textSecondary
        )
        Spacer(Modifier.height(8.dp))
        if (events.isEmpty()) {
            Text(
                text = "Quiet so far… nobody has blown their cover yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                events.take(10).forEach { ev ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ev.message,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (ev.kind == "ROAST") FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (ev.kind == "ROAST") DangerRed else tokens.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (ev.reactions.isNotEmpty()) {
                            Text(
                                text = ev.reactions.entries.joinToString(" ") { "${it.key}${it.value}" },
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.accent
                            )
                        }
                    }
                }
            }
        }
    }
}
