package com.example.model

import com.squareup.moshi.JsonClass

enum class GameThemeId(val rawId: String) {
    PARTY_NIGHT("party_night"),
    WEDDING("wedding"),
    OFFICE("office"),
    BRAAI("braai"),
    DARE_SQUAD("dare_squad"),
    AFTER_DARK("after_dark");

    companion object {
        fun fromRaw(id: String): GameThemeId =
            entries.firstOrNull { it.rawId == id } ?: PARTY_NIGHT
    }
}

@JsonClass(generateAdapter = true)
data class ThemeJsonEntry(
    val id: String,
    val title: String,
    val emoji: String,
    val accentHex: String,
    val accentDarkHex: String,
    val subtitle: String,
    val disclaimer: String? = null,
    val missions: List<String>
)

@JsonClass(generateAdapter = true)
data class ThemesPayloadJson(
    val themes: List<ThemeJsonEntry>,
    val roasts: List<String>
)

data class GameTheme(
    val id: GameThemeId,
    val title: String,
    val emoji: String,
    val accentColorValue: Long,
    val accentDarkColorValue: Long,
    val subtitle: String,
    val disclaimer: String?,
    val missionTemplates: List<String>
)

enum class TimerOption(val seconds: Int, val label: String, val shortLabel: String) {
    OFF(0, "Off (Untimed)", "Off"),
    DEMO_30S(30, "30s demo", "30s"),
    TWO_MIN(120, "2 min", "2m"),
    FIVE_MIN(300, "5 min", "5m")
}

enum class ConfirmationMode(val label: String, val description: String) {
    TARGET_CONFIRMS(
        "Target confirms",
        "Encrypted prompt goes to your target to confirm"
    ),
    SELF_REPORT(
        "Self-report",
        "Tap Completed when you pull off the mission"
    )
}

enum class AppearanceMode(val label: String) {
    SYSTEM("System"),
    CREAM("Cream"),
    DARK("Dark")
}

enum class RoomPhase {
    LOBBY,
    IN_GAME,
    PAUSED_HOST_DROP,
    REVEAL,
    ENDED
}

enum class PlayerStatus {
    PENDING,
    APPROVED,
    DECLINED,
    DISCONNECTED
}

enum class MissionStatus {
    PENDING,
    AWAITING_CONFIRMATION,
    COMPLETED,
    FAILED
}

enum class AccessState {
    LOCKED,
    REQUESTING,
    UNLOCKED,
    DENIED
}

enum class ReactionEmoji(val glyph: String, val label: String) {
    GASP("😱", "Gasp"),
    PEEK("🫣", "Peek"),
    CLAP("👏", "Clap"),
    LAUGH("😂", "Laugh");

    companion object {
        fun fromGlyph(glyph: String): ReactionEmoji? =
            entries.firstOrNull { it.glyph == glyph }
    }
}

@JsonClass(generateAdapter = true)
data class PlayerMission(
    val id: String,
    val slot: Int, // 1, 2, 3
    val text: String,
    val targetId: String,
    val targetName: String,
    val status: MissionStatus = MissionStatus.PENDING,
    val deadlineHostMs: Long? = null,
    val doneAtHostMs: Long? = null,
    val elapsedMs: Long? = null
)

@JsonClass(generateAdapter = true)
data class PlayerSummary(
    val id: String,
    val name: String,
    val publicKey: String,
    val status: PlayerStatus,
    val points: Int = 0,
    val completions: Int = 0,
    val fails: Int = 0,
    val reactionsReceived: Int = 0,
    val isHost: Boolean = false,
    val connected: Boolean = true,
    val fastestMissionMs: Long? = null
)

@JsonClass(generateAdapter = true)
data class FeedEvent(
    val id: String,
    val timestampHostMs: Long,
    val kind: String, // GAME_ON, MISSION_DONE, MISSION_FAIL, ROAST, REACTION, ACCESS, SYSTEM
    val actorId: String,
    val actorName: String,
    val message: String,
    val reactions: Map<String, Int> = emptyMap(),
    val reactedByMe: Boolean = false
)

@JsonClass(generateAdapter = true)
data class PendingClaim(
    val claimId: String,
    val senderId: String,
    val senderName: String,
    val missionSlot: Int,
    val missionText: String,
    val receivedAtMs: Long
)

@JsonClass(generateAdapter = true)
data class RevealedMissionItem(
    val slot: Int,
    val text: String,
    val targetName: String,
    val status: MissionStatus,
    val elapsedMs: Long? = null
)

@JsonClass(generateAdapter = true)
data class RevealedPlayerResult(
    val playerId: String,
    val playerName: String,
    val points: Int,
    val completions: Int,
    val fails: Int,
    val reactionsReceived: Int,
    val missions: List<RevealedMissionItem>
)

@JsonClass(generateAdapter = true)
data class AwardWinner(
    val title: String,
    val subtitle: String,
    val playerName: String,
    val statLabel: String,
    val emoji: String
)

@JsonClass(generateAdapter = true)
data class QrJoinPayload(
    val roomCode: String,
    val serviceUuid: String,
    val hostPublicKey: String
)
