package com.example.protocol

import com.example.model.AccessState
import com.example.model.ConfirmationMode
import com.example.model.FeedEvent
import com.example.model.GameThemeId
import com.example.model.PlayerSummary
import com.example.model.RevealedMissionItem
import com.example.model.RevealedPlayerResult
import com.example.model.RoomPhase
import com.example.model.TimerOption
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * All 19 protocol message types for the Sus Mission BLE hub-and-spoke protocol.
 */
enum class MessageType {
    JOIN_REQ,
    JOIN_OK,
    JOIN_NO,
    ROSTER,
    START,
    MISSION_DONE,
    MISSION_FAIL,
    CLAIM,
    CONFIRM,
    REACT,
    ACCESS_REQ,
    ACCESS_ANS,
    LIST_TOGGLE,
    SCORES,
    END,
    REVEAL_NEXT,
    RESULTS_UPLOAD,
    HEARTBEAT,
    SNAPSHOT
}

@JsonClass(generateAdapter = true)
data class ProtocolEnvelope(
    val type: MessageType,
    val seq: Long,
    val senderId: String,
    val targetId: String? = null,
    val payload: String
)

@JsonClass(generateAdapter = true)
data class JoinReqPayload(
    val roomCode: String,
    val playerName: String,
    val publicKey: String,
    val sessionToken: String? = null
)

@JsonClass(generateAdapter = true)
data class JoinOkPayload(
    val assignedPlayerId: String,
    val sessionToken: String,
    val hostTimeMs: Long,
    val themeId: GameThemeId,
    val timerOption: TimerOption,
    val confirmationMode: ConfirmationMode,
    val showList: Boolean,
    val roomCode: String
)

@JsonClass(generateAdapter = true)
data class JoinNoPayload(
    val reason: String
)

@JsonClass(generateAdapter = true)
data class RosterPayload(
    val players: List<PlayerSummary>,
    val locked: Boolean
)

@JsonClass(generateAdapter = true)
data class StartPayload(
    val startHostTimeMs: Long,
    val themeId: GameThemeId,
    val timerOption: TimerOption,
    val confirmationMode: ConfirmationMode,
    val showList: Boolean,
    val players: List<PlayerSummary>
)

@JsonClass(generateAdapter = true)
data class MissionDonePayload(
    val playerId: String,
    val playerName: String,
    val slot: Int,
    val pointsDelta: Int,
    val elapsedMs: Long,
    val eventId: String,
    val hostTimeMs: Long
)

@JsonClass(generateAdapter = true)
data class MissionFailPayload(
    val playerId: String,
    val playerName: String,
    val slot: Int,
    val isTimeout: Boolean,
    val roastMessage: String,
    val eventId: String,
    val hostTimeMs: Long
)

/**
 * E2E encrypted mission claim relayed via host to targetId.
 * Host inspects only senderId, targetId, and opaque sealedPayload.
 */
@JsonClass(generateAdapter = true)
data class ClaimPayload(
    val claimId: String,
    val senderId: String,
    val targetId: String,
    val slot: Int,
    val sealedPayload: String // Encrypted ClaimSecretPayload
)

@JsonClass(generateAdapter = true)
data class ClaimSecretPayload(
    val claimId: String,
    val senderName: String,
    val missionSlot: Int,
    val missionText: String
)

@JsonClass(generateAdapter = true)
data class ConfirmPayload(
    val claimId: String,
    val senderId: String,
    val targetId: String,
    val approved: Boolean,
    val slot: Int,
    val elapsedMs: Long
)

@JsonClass(generateAdapter = true)
data class ReactPayload(
    val eventId: String,
    val fromPlayerId: String,
    val fromPlayerName: String,
    val targetActorId: String,
    val emoji: String
)

@JsonClass(generateAdapter = true)
data class AccessReqPayload(
    val requestId: String,
    val hostId: String
)

@JsonClass(generateAdapter = true)
data class AccessAnsPayload(
    val requestId: String,
    val playerId: String,
    val playerName: String,
    val allow: Boolean
)

@JsonClass(generateAdapter = true)
data class ListTogglePayload(
    val showList: Boolean
)

@JsonClass(generateAdapter = true)
data class ScoresPayload(
    val players: List<PlayerSummary>,
    val latestEvent: FeedEvent? = null,
    val accessState: AccessState? = null,
    val deniedByName: String? = null
)

@JsonClass(generateAdapter = true)
data class EndPayload(
    val hostTimeMs: Long
)

@JsonClass(generateAdapter = true)
data class ResultsUploadPayload(
    val playerId: String,
    val playerName: String,
    val missions: List<RevealedMissionItem>
)

@JsonClass(generateAdapter = true)
data class RevealNextPayload(
    val revealIndex: Int,
    val revealedResults: List<RevealedPlayerResult>,
    val finishedAll: Boolean
)

@JsonClass(generateAdapter = true)
data class HeartbeatPayload(
    val hostTimeMs: Long,
    val phase: RoomPhase
)

@JsonClass(generateAdapter = true)
data class SnapshotPayload(
    val roomCode: String,
    val themeId: GameThemeId,
    val timerOption: TimerOption,
    val confirmationMode: ConfirmationMode,
    val showList: Boolean,
    val phase: RoomPhase,
    val hostTimeMs: Long,
    val startHostTimeMs: Long?,
    val players: List<PlayerSummary>,
    val events: List<FeedEvent>,
    val accessState: AccessState,
    val revealedResults: List<RevealedPlayerResult>,
    val revealIndex: Int
)

object ProtocolJson {
    val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    inline fun <reified T> toJson(value: T): String =
        moshi.adapter(T::class.java).toJson(value)

    inline fun <reified T> fromJson(json: String): T? =
        runCatching { moshi.adapter(T::class.java).fromJson(json) }.getOrNull()

    fun encodeEnvelope(envelope: ProtocolEnvelope): ByteArray =
        toJson(envelope).toByteArray(Charsets.UTF_8)

    fun decodeEnvelope(bytes: ByteArray): ProtocolEnvelope? =
        fromJson<ProtocolEnvelope>(String(bytes, Charsets.UTF_8))
}
