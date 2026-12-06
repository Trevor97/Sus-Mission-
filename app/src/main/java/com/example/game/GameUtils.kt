package com.example.game

import com.example.data.ThemeCatalog
import com.example.model.AwardWinner
import com.example.model.GameThemeId
import com.example.model.MissionStatus
import com.example.model.PlayerMission
import com.example.model.PlayerStatus
import com.example.model.PlayerSummary
import com.example.model.RevealedPlayerResult
import com.example.model.TimerOption
import kotlin.random.Random

object GameUtils {
    private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ" // Excludes I/O for clarity

    fun generateRoomCode(random: Random = Random.Default): String =
        (1..4).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")

    fun missionPoints(timerOption: TimerOption): Int =
        if (timerOption == TimerOption.OFF) 1 else 2

    fun cumulativeDeadlineHostMs(
        startHostTimeMs: Long,
        slot: Int,
        timerOption: TimerOption
    ): Long? {
        if (timerOption == TimerOption.OFF) return null
        return startHostTimeMs + (slot.toLong() * timerOption.seconds * 1000L)
    }

    /**
     * Generates 3 secret missions locally for [localPlayerId] using [themeId] and random
     * approved targets from [roster] (never targeting self or non-players).
     */
    fun generateLocalMissions(
        localPlayerId: String,
        themeId: GameThemeId,
        timerOption: TimerOption,
        startHostTimeMs: Long,
        roster: List<PlayerSummary>,
        random: Random = Random.Default
    ): List<PlayerMission> {
        val theme = ThemeCatalog.themeById(themeId)
        val templates = theme.missionTemplates.shuffled(random)
        val targets = roster.filter { it.id != localPlayerId && it.status == PlayerStatus.APPROVED }
            .ifEmpty { roster.filter { it.id != localPlayerId } }

        return (1..3).map { slot ->
            val target = if (targets.isNotEmpty()) {
                targets[random.nextInt(targets.size)]
            } else {
                PlayerSummary(id = "anyone", name = "another player", publicKey = "", status = PlayerStatus.APPROVED)
            }
            val rawTemplate = templates[(slot - 1) % templates.size]
            val text = rawTemplate.replace("{target}", target.name)
            PlayerMission(
                id = "m_${localPlayerId}_$slot",
                slot = slot,
                text = text,
                targetId = target.id,
                targetName = target.name,
                status = MissionStatus.PENDING,
                deadlineHostMs = cumulativeDeadlineHostMs(startHostTimeMs, slot, timerOption)
            )
        }
    }

    /**
     * Shuffles remaining PENDING missions locally while preserving each slot's original deadline!
     * Disabled when fewer than 2 PENDING missions remain.
     */
    fun shufflePendingMissionsPreservingDeadlines(
        missions: List<PlayerMission>,
        random: Random = Random.Default
    ): List<PlayerMission> {
        val pendingIndices = missions.indices.filter { missions[it].status == MissionStatus.PENDING }
        if (pendingIndices.size < 2) return missions

        val pendingItems = pendingIndices.map { missions[it] }
        val shuffledBodies = pendingItems.shuffled(random)
        // Guarantee an actual permutation when 2+ exist
        val finalBodies = if (shuffledBodies.map { it.id } == pendingItems.map { it.id } && pendingItems.size >= 2) {
            pendingItems.drop(1) + pendingItems.first()
        } else {
            shuffledBodies
        }

        val mutable = missions.toMutableList()
        pendingIndices.forEachIndexed { idx, originalListIndex ->
            val slotKeeper = missions[originalListIndex]
            val movedContent = finalBodies[idx]
            mutable[originalListIndex] = movedContent.copy(
                slot = slotKeeper.slot,
                deadlineHostMs = slotKeeper.deadlineHostMs
            )
        }
        return mutable
    }

    /**
     * Leaderboard ranks by points DESC, then completions DESC, then fewer fails ASC.
     */
    fun sortedLeaderboard(players: List<PlayerSummary>): List<PlayerSummary> =
        players.filter { it.status == PlayerStatus.APPROVED || it.status == PlayerStatus.DISCONNECTED }
            .sortedWith(
                compareByDescending<PlayerSummary> { it.points }
                    .thenByDescending { it.completions }
                    .thenBy { it.fails }
                    .thenBy { it.name.lowercase() }
            )

    /**
     * Reveal order: last place first!
     */
    fun revealOrderLastPlaceFirst(players: List<PlayerSummary>): List<PlayerSummary> =
        sortedLeaderboard(players).reversed()

    fun computeAwards(
        players: List<PlayerSummary>,
        revealedResults: List<RevealedPlayerResult>
    ): List<AwardWinner> {
        if (players.isEmpty()) return emptyList()
        val leaderboard = sortedLeaderboard(players)
        val smoothest = leaderboard.firstOrNull()

        val fastestPair = revealedResults
            .flatMap { res ->
                res.missions.filter { it.status == MissionStatus.COMPLETED && it.elapsedMs != null }
                    .map { res.playerName to it.elapsedMs!! }
            }
            .minByOrNull { it.second }

        val mostRoasted = players.maxByOrNull { it.fails }
        val crowdFavourite = players.maxByOrNull { it.reactionsReceived }

        return buildList {
            if (smoothest != null) {
                add(
                    AwardWinner(
                        title = "Smoothest operator",
                        subtitle = "Top points & stealth mastery",
                        playerName = smoothest.name,
                        statLabel = "${smoothest.points} pts · ${smoothest.completions} done",
                        emoji = "🕶️"
                    )
                )
            }
            if (fastestPair != null) {
                add(
                    AwardWinner(
                        title = "Fastest operator",
                        subtitle = "Quickest mission completion",
                        playerName = fastestPair.first,
                        statLabel = formatDurationMs(fastestPair.second),
                        emoji = "⚡"
                    )
                )
            }
            if (mostRoasted != null) {
                add(
                    AwardWinner(
                        title = "Most roasted",
                        subtitle = "Caught in the act the most",
                        playerName = mostRoasted.name,
                        statLabel = "${mostRoasted.fails} failed",
                        emoji = "🔥"
                    )
                )
            }
            if (crowdFavourite != null) {
                add(
                    AwardWinner(
                        title = "Crowd favourite",
                        subtitle = "Most emoji reactions earned",
                        playerName = crowdFavourite.name,
                        statLabel = "${crowdFavourite.reactionsReceived} reactions",
                        emoji = "👏"
                    )
                )
            }
        }
    }

    fun formatDurationMs(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSeconds / 60
        val secs = totalSeconds % 60
        return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
    }
}
