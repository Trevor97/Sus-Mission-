package com.example.game

import android.content.Context
import android.graphics.Bitmap
import com.example.ble.BleTransport
import com.example.ble.QrHelper
import com.example.crypto.CryptoBox
import com.example.crypto.KeyPairBytes
import com.example.data.ThemeCatalog
import com.example.data.local.AppearancePreferences
import com.example.data.local.LocalSessionEntity
import com.example.data.local.SusMissionDatabase
import com.example.data.local.SusMissionRepository
import com.example.model.AccessState
import com.example.model.AppearanceMode
import com.example.model.AwardWinner
import com.example.model.ConfirmationMode
import com.example.model.FeedEvent
import com.example.model.GameThemeId
import com.example.model.MissionStatus
import com.example.model.PendingClaim
import com.example.model.PlayerMission
import com.example.model.PlayerStatus
import com.example.model.PlayerSummary
import com.example.model.QrJoinPayload
import com.example.model.ReactionEmoji
import com.example.model.RevealedMissionItem
import com.example.model.RevealedPlayerResult
import com.example.model.RoomPhase
import com.example.model.TimerOption
import com.example.protocol.AccessAnsPayload
import com.example.protocol.AccessReqPayload
import com.example.protocol.ClaimPayload
import com.example.protocol.ClaimSecretPayload
import com.example.protocol.ConfirmPayload
import com.example.protocol.EndPayload
import com.example.protocol.HeartbeatPayload
import com.example.protocol.JoinNoPayload
import com.example.protocol.JoinOkPayload
import com.example.protocol.JoinReqPayload
import com.example.protocol.ListTogglePayload
import com.example.protocol.MessageType
import com.example.protocol.MissionDonePayload
import com.example.protocol.MissionFailPayload
import com.example.protocol.ProtocolEnvelope
import com.example.protocol.ProtocolJson
import com.example.protocol.ReactPayload
import com.example.protocol.ResultsUploadPayload
import com.example.protocol.RevealNextPayload
import com.example.protocol.RosterPayload
import com.example.protocol.ScoresPayload
import com.example.protocol.SnapshotPayload
import com.example.protocol.StartPayload
import com.example.transport.DiscoveredRoom
import com.example.transport.GattUuids
import com.example.transport.LoopbackBus
import com.example.transport.LoopbackTransport
import com.example.transport.Transport
import com.example.transport.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class AppRoute {
    HOME,
    HOST_SETUP,
    HOST_LOBBY,
    JOIN_SCAN,
    GUEST_WAIT,
    DASHBOARD,
    GAME_ROOM,
    REVEAL
}

enum class HapticCue {
    TAP,
    SUCCESS,
    FAIL,
    CLAIM,
    REACTION
}

data class ToastBanner(
    val id: String,
    val title: String,
    val body: String,
    val eventId: String? = null,
    val actorId: String? = null,
    val canReact: Boolean = false,
    val isRoast: Boolean = false
)

data class SusMissionUiState(
    val route: AppRoute = AppRoute.HOME,
    val appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    val isDemoMode: Boolean = false,
    val isHost: Boolean = false,
    val localPlayerId: String = "",
    val localPlayerName: String = "",
    val roomCode: String = "",
    val serviceUuid: String = GattUuids.SERVICE_UUID.toString(),
    val qrBitmap: Bitmap? = null,
    val qrRawPayload: String = "",
    val themeId: GameThemeId = GameThemeId.PARTY_NIGHT,
    val timerOption: TimerOption = TimerOption.TWO_MIN,
    val confirmationMode: ConfirmationMode = ConfirmationMode.TARGET_CONFIRMS,
    val showList: Boolean = false,
    val phase: RoomPhase = RoomPhase.LOBBY,
    val pendingJoinRequests: List<PlayerSummary> = emptyList(),
    val players: List<PlayerSummary> = emptyList(),
    val localMissions: List<PlayerMission> = emptyList(),
    val startHostTimeMs: Long? = null,
    val nowHostTimeMs: Long = System.currentTimeMillis(),
    val pendingClaims: List<PendingClaim> = emptyList(),
    val incomingAccessRequest: AccessReqPayload? = null,
    val accessState: AccessState = AccessState.LOCKED,
    val accessDeniedByName: String? = null,
    val events: List<FeedEvent> = emptyList(),
    val activeToast: ToastBanner? = null,
    val outOfRange: Boolean = false,
    val hostDropped: Boolean = false,
    val discoveredRooms: List<DiscoveredRoom> = emptyList(),
    val revealedResults: List<RevealedPlayerResult> = emptyList(),
    val revealIndex: Int = -1,
    val revealFinishedAll: Boolean = false,
    val awards: List<AwardWinner> = emptyList(),
    val demoDenyNextAccess: Boolean = false,
    val demoOutOfRangeSimulated: Boolean = false,
    val statusNote: String? = null,
    val errorNote: String? = null
) {
    val activeMission: PlayerMission?
        get() = localMissions.firstOrNull {
            it.status == MissionStatus.PENDING || it.status == MissionStatus.AWAITING_CONFIRMATION
        } ?: localMissions.lastOrNull()

    val pendingCount: Int
        get() = localMissions.count {
            it.status == MissionStatus.PENDING || it.status == MissionStatus.AWAITING_CONFIRMATION
        }

    val doneCount: Int
        get() = localMissions.count { it.status == MissionStatus.COMPLETED }

    val failedCount: Int
        get() = localMissions.count { it.status == MissionStatus.FAILED }

    val canShuffle: Boolean
        get() = localMissions.count { it.status == MissionStatus.PENDING } >= 2
}

class SusMissionController(
    private val context: Context?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val repository: SusMissionRepository? = context?.let {
        SusMissionRepository(SusMissionDatabase.getInstance(it).susMissionDao())
    }
    private val appearancePrefs: AppearancePreferences? = context?.let { AppearancePreferences(it) }

    private val _state = MutableStateFlow(SusMissionUiState())
    val state: StateFlow<SusMissionUiState> = _state.asStateFlow()

    private val _haptics = MutableSharedFlow<HapticCue>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val haptics: Flow<HapticCue> = _haptics.asSharedFlow()

    private val seq = AtomicLong(1)
    private var transport: Transport? = null
    private var transportJob: Job? = null
    private var tickerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var toastJob: Job? = null

    private var keyPair: KeyPairBytes = CryptoBox.generateKeyPair()
    private var sessionToken: String = ""
    private var clockOffsetMs: Long = 0L
    private var lastHeartbeatReceivedLocalMs: Long = System.currentTimeMillis()
    private var connectedRoom: DiscoveredRoom? = null

    // Host-authoritative state
    private val accessMachine = AccessApprovalStateMachine()
    private val peerTokensById = ConcurrentHashMap<String, String>()
    private val pendingTransportPeerMap = ConcurrentHashMap<String, String>() // playerId -> transportPeerId
    private val uploadedResults = ConcurrentHashMap<String, RevealedPlayerResult>()
    private var hostPauseStartedMs: Long? = null

    // Demo simulator
    private var demoBus: LoopbackBus? = null
    private var demoSimulator: DemoBotSimulator? = null

    init {
        if (context != null) {
            ThemeCatalog.loadFromContext(context)
        }
        appearancePrefs?.let { prefs ->
            scope.launch {
                prefs.appearanceMode.collect { mode ->
                    _state.update { it.copy(appearanceMode = mode) }
                }
            }
        }
    }

    fun setAppearanceMode(mode: AppearanceMode) {
        _state.update { it.copy(appearanceMode = mode) }
        scope.launch { appearancePrefs?.setAppearanceMode(mode) }
    }

    fun navigateTo(route: AppRoute) {
        _state.update { it.copy(route = route, errorNote = null) }
    }

    fun clearError() {
        _state.update { it.copy(errorNote = null) }
    }

    fun updateSetupConfig(
        themeId: GameThemeId = _state.value.themeId,
        timerOption: TimerOption = _state.value.timerOption,
        confirmationMode: ConfirmationMode = _state.value.confirmationMode
    ) {
        _state.update {
            it.copy(
                themeId = themeId,
                timerOption = timerOption,
                confirmationMode = confirmationMode
            )
        }
    }

    // -------------------------------------------------------------------------
    // HOST FLOW
    // -------------------------------------------------------------------------

    fun startHostingRoom(hostName: String, demoMode: Boolean, customTransport: Transport? = null) {
        cleanupSession()
        val cleanName = hostName.trim().ifBlank { "Host" }
        val roomCode = GameUtils.generateRoomCode()
        val serviceUuid = GattUuids.SERVICE_UUID.toString()
        keyPair = CryptoBox.generateKeyPair()
        val hostId = "host_${UUID.randomUUID().toString().take(8)}"
        sessionToken = UUID.randomUUID().toString()
        clockOffsetMs = 0L

        val qrPayload = QrHelper.encodePayload(
            QrJoinPayload(
                roomCode = roomCode,
                serviceUuid = serviceUuid,
                hostPublicKey = keyPair.publicKeyBase64
            )
        )
        val qrBmp = if (context != null) QrHelper.generateQrBitmap(qrPayload) else null

        val hostPlayer = PlayerSummary(
            id = hostId,
            name = cleanName,
            publicKey = keyPair.publicKeyBase64,
            status = PlayerStatus.APPROVED,
            isHost = true,
            connected = true
        )
        peerTokensById[hostId] = sessionToken

        val chosenTransport: Transport = when {
            customTransport != null -> customTransport
            demoMode -> {
                val bus = LoopbackBus(simulatedLatencyMs = 40L)
                demoBus = bus
                demoSimulator = DemoBotSimulator(scope, bus)
                LoopbackTransport("host_endpoint", bus, isHostRole = true)
            }
            else -> BleTransport(requireNotNull(context), isHostRole = true)
        }
        transport = chosenTransport
        listenToTransport(chosenTransport)

        _state.update {
            it.copy(
                route = AppRoute.HOST_LOBBY,
                isDemoMode = demoMode,
                isHost = true,
                localPlayerId = hostId,
                localPlayerName = cleanName,
                roomCode = roomCode,
                serviceUuid = serviceUuid,
                qrBitmap = qrBmp,
                qrRawPayload = qrPayload,
                phase = RoomPhase.LOBBY,
                pendingJoinRequests = emptyList(),
                players = listOf(hostPlayer),
                localMissions = emptyList(),
                events = emptyList(),
                accessState = AccessState.LOCKED,
                revealedResults = emptyList(),
                revealIndex = -1,
                revealFinishedAll = false,
                awards = emptyList(),
                errorNote = null,
                statusNote = if (demoMode) "Demo Mode active: simulated bots are joining" else "Advertising BLE room $roomCode"
            )
        }

        scope.launch {
            chosenTransport.startHost(roomCode, serviceUuid)
            persistHostState()
            if (demoMode) {
                demoSimulator?.startBotsJoiningHostRoom(roomCode, serviceUuid, hostId, cleanName)
            }
        }
    }

    fun approveJoinRequest(playerId: String) {
        val pending = _state.value.pendingJoinRequests.firstOrNull { it.id == playerId } ?: return
        val approved = pending.copy(status = PlayerStatus.APPROVED, connected = true)
        val token = UUID.randomUUID().toString()
        peerTokensById[playerId] = token
        val peerAddr = pendingTransportPeerMap[playerId] ?: playerId
        transport?.bindPeerId(peerAddr, playerId)

        val updatedPlayers = _state.value.players.filterNot { it.id == playerId } + approved
        _state.update {
            it.copy(
                pendingJoinRequests = it.pendingJoinRequests.filterNot { req -> req.id == playerId },
                players = updatedPlayers
            )
        }
        _haptics.tryEmit(HapticCue.TAP)

        scope.launch {
            val s = _state.value
            val joinOk = JoinOkPayload(
                assignedPlayerId = playerId,
                sessionToken = token,
                hostTimeMs = System.currentTimeMillis(),
                themeId = s.themeId,
                timerOption = s.timerOption,
                confirmationMode = s.confirmationMode,
                showList = s.showList,
                roomCode = s.roomCode
            )
            transport?.sendDirect(
                playerId,
                ProtocolEnvelope(
                    type = MessageType.JOIN_OK,
                    seq = seq.getAndIncrement(),
                    senderId = s.localPlayerId,
                    targetId = playerId,
                    payload = ProtocolJson.toJson(joinOk)
                )
            )
            broadcastRoster(locked = false)
            persistHostState()
        }
    }

    fun declineJoinRequest(playerId: String) {
        val pending = _state.value.pendingJoinRequests.firstOrNull { it.id == playerId } ?: return
        val peerAddr = pendingTransportPeerMap[playerId] ?: playerId
        transport?.bindPeerId(peerAddr, playerId)
        _state.update {
            it.copy(pendingJoinRequests = it.pendingJoinRequests.filterNot { req -> req.id == playerId })
        }
        scope.launch {
            transport?.sendDirect(
                playerId,
                ProtocolEnvelope(
                    type = MessageType.JOIN_NO,
                    seq = seq.getAndIncrement(),
                    senderId = _state.value.localPlayerId,
                    targetId = playerId,
                    payload = ProtocolJson.toJson(JoinNoPayload("Host declined your join request."))
                )
            )
        }
    }

    fun toggleMissionListPreview() {
        val next = !_state.value.showList
        _state.update { it.copy(showList = next) }
        if (_state.value.isHost) {
            scope.launch {
                transport?.broadcast(
                    ProtocolEnvelope(
                        type = MessageType.LIST_TOGGLE,
                        seq = seq.getAndIncrement(),
                        senderId = _state.value.localPlayerId,
                        payload = ProtocolJson.toJson(ListTogglePayload(next))
                    )
                )
                persistHostState()
            }
        }
    }

    fun startGame() {
        val s = _state.value
        if (!s.isHost) return
        val guestCount = s.players.count { !it.isHost && it.status == PlayerStatus.APPROVED }
        if (guestCount < 1) {
            _state.update { it.copy(errorNote = "Need at least 1 approved guest to start!") }
            return
        }

        // Auto-decline any lingering pending join requests
        val pendingToDecline = s.pendingJoinRequests
        val startMs = System.currentTimeMillis()
        accessMachine.leaveGameRoom()

        val localMissions = GameUtils.generateLocalMissions(
            localPlayerId = s.localPlayerId,
            themeId = s.themeId,
            timerOption = s.timerOption,
            startHostTimeMs = startMs,
            roster = s.players
        )
        val gameOnEvent = FeedEvent(
            id = UUID.randomUUID().toString(),
            timestampHostMs = startMs,
            kind = "GAME_ON",
            actorId = s.localPlayerId,
            actorName = s.localPlayerName,
            message = "Game on! Secret missions deployed."
        )

        _state.update {
            it.copy(
                route = AppRoute.DASHBOARD,
                phase = RoomPhase.IN_GAME,
                pendingJoinRequests = emptyList(),
                startHostTimeMs = startMs,
                nowHostTimeMs = startMs,
                localMissions = localMissions,
                accessState = AccessState.LOCKED,
                events = listOf(gameOnEvent),
                activeToast = ToastBanner(
                    id = UUID.randomUUID().toString(),
                    title = "Game on!",
                    body = "3 secret missions assigned. Stay cool."
                ),
                errorNote = null
            )
        }
        _haptics.tryEmit(HapticCue.SUCCESS)
        startGameTicker()
        startHostHeartbeatLoop()

        scope.launch {
            transport?.stopScan()
            pendingToDecline.forEach { req ->
                val addr = pendingTransportPeerMap[req.id] ?: req.id
                transport?.bindPeerId(addr, req.id)
                transport?.sendDirect(
                    req.id,
                    ProtocolEnvelope(
                        type = MessageType.JOIN_NO,
                        seq = seq.getAndIncrement(),
                        senderId = s.localPlayerId,
                        targetId = req.id,
                        payload = ProtocolJson.toJson(JoinNoPayload("Room locked — game already started."))
                    )
                )
            }
            broadcastRoster(locked = true)
            transport?.broadcast(
                ProtocolEnvelope(
                    type = MessageType.START,
                    seq = seq.getAndIncrement(),
                    senderId = s.localPlayerId,
                    payload = ProtocolJson.toJson(
                        StartPayload(
                            startHostTimeMs = startMs,
                            themeId = s.themeId,
                            timerOption = s.timerOption,
                            confirmationMode = s.confirmationMode,
                            showList = s.showList,
                            players = s.players
                        )
                    )
                )
            )
            persistHostState()
            repository?.saveLocalMissions(s.roomCode, localMissions)
        }
    }

    // -------------------------------------------------------------------------
    // GUEST FLOW
    // -------------------------------------------------------------------------

    fun startScanningForRooms(targetCode: String? = null, customTransport: Transport? = null) {
        cleanupSession()
        val chosenTransport: Transport = customTransport ?: BleTransport(requireNotNull(context), isHostRole = false)
        transport = chosenTransport
        listenToTransport(chosenTransport)
        _state.update {
            it.copy(
                route = AppRoute.JOIN_SCAN,
                isHost = false,
                isDemoMode = false,
                discoveredRooms = emptyList(),
                errorNote = null
            )
        }
        scope.launch {
            chosenTransport.startScan(targetCode?.trim()?.uppercase()?.ifBlank { null }, null)
        }
    }

    fun startGuestDemo(playerName: String) {
        cleanupSession()
        val bus = LoopbackBus(simulatedLatencyMs = 40L)
        demoBus = bus
        val simulator = DemoBotSimulator(scope, bus)
        demoSimulator = simulator
        val guestTransport = LoopbackTransport("human_guest_endpoint", bus, isHostRole = false)
        transport = guestTransport
        listenToTransport(guestTransport)

        _state.update {
            it.copy(
                isDemoMode = true,
                isHost = false,
                localPlayerName = playerName.trim().ifBlank { "You" }
            )
        }

        val discovered = simulator.startVirtualHostForGuestDemo(
            themeId = _state.value.themeId,
            timerOption = _state.value.timerOption,
            confirmationMode = _state.value.confirmationMode
        )
        joinRoom(discovered, playerName.trim().ifBlank { "You" })
    }

    fun joinByQrRaw(rawQr: String, playerName: String): Boolean {
        val parsed = QrHelper.decodePayload(rawQr) ?: return false
        val room = DiscoveredRoom(
            roomCode = parsed.roomCode,
            serviceUuid = parsed.serviceUuid,
            deviceAddress = "",
            advertisedName = GattUuids.advertisedLocalName(parsed.roomCode),
            rssi = -40,
            hostPublicKey = parsed.hostPublicKey
        )
        if (transport is BleTransport) {
            _state.update { it.copy(statusNote = "Scanning for room ${parsed.roomCode}…") }
            scope.launch {
                transport?.startScan(parsed.roomCode, parsed.serviceUuid)
            }
            return true
        }
        joinRoom(room, playerName)
        return true
    }

    fun joinRoom(room: DiscoveredRoom, playerName: String) {
        val cleanName = playerName.trim().ifBlank { "Agent" }
        keyPair = CryptoBox.generateKeyPair()
        connectedRoom = room
        _state.update {
            it.copy(
                route = AppRoute.GUEST_WAIT,
                localPlayerName = cleanName,
                roomCode = room.roomCode,
                serviceUuid = room.serviceUuid,
                statusNote = "Connecting to ${room.roomCode}…",
                errorNote = null
            )
        }
        scope.launch {
            transport?.connectToRoom(room)
        }
    }

    // -------------------------------------------------------------------------
    // IN-SESSION PLAYER ACTIONS (IDENTICAL FOR HOST & GUESTS)
    // -------------------------------------------------------------------------

    fun completeActiveMission() {
        val s = _state.value
        val mission = s.activeMission ?: return
        if (mission.status != MissionStatus.PENDING) return
        if (s.phase == RoomPhase.PAUSED_HOST_DROP) {
            _state.update { it.copy(errorNote = "Game paused while host reconnects.") }
            return
        }

        val nowHostMs = currentHostTimeMs()
        val elapsed = ((nowHostMs - (s.startHostTimeMs ?: nowHostMs))).coerceAtLeast(1000L)

        if (s.confirmationMode == ConfirmationMode.TARGET_CONFIRMS) {
            val targetPlayer = s.players.firstOrNull { it.id == mission.targetId }
            if (targetPlayer != null && targetPlayer.publicKey.isNotBlank()) {
                val claimId = "claim_${s.localPlayerId}_${mission.slot}_${UUID.randomUUID().toString().take(4)}"
                val secret = ClaimSecretPayload(
                    claimId = claimId,
                    senderName = s.localPlayerName,
                    missionSlot = mission.slot,
                    missionText = mission.text
                )
                val sealed = CryptoBox.sealString(ProtocolJson.toJson(secret), targetPlayer.publicKey)
                val updatedMissions = s.localMissions.map {
                    if (it.id == mission.id) it.copy(status = MissionStatus.AWAITING_CONFIRMATION) else it
                }
                _state.update {
                    it.copy(
                        localMissions = updatedMissions,
                        statusNote = "Waiting for ${mission.targetName} to confirm…"
                    )
                }
                _haptics.tryEmit(HapticCue.CLAIM)
                val claim = ClaimPayload(
                    claimId = claimId,
                    senderId = s.localPlayerId,
                    targetId = targetPlayer.id,
                    slot = mission.slot,
                    sealedPayload = sealed
                )
                scope.launch {
                    if (s.isHost) {
                        transport?.sendDirect(
                            targetPlayer.id,
                            ProtocolEnvelope(
                                type = MessageType.CLAIM,
                                seq = seq.getAndIncrement(),
                                senderId = s.localPlayerId,
                                targetId = targetPlayer.id,
                                payload = ProtocolJson.toJson(claim)
                            )
                        )
                    } else {
                        transport?.sendToHost(
                            ProtocolEnvelope(
                                type = MessageType.CLAIM,
                                seq = seq.getAndIncrement(),
                                senderId = s.localPlayerId,
                                targetId = targetPlayer.id,
                                payload = ProtocolJson.toJson(claim)
                            )
                        )
                    }
                    repository?.saveLocalMissions(s.roomCode, updatedMissions)
                }
                return
            }
        }

        // Self-report path (or fallback if target has no key)
        finalizeLocalMissionSuccess(mission.slot, elapsed)
    }

    private fun finalizeLocalMissionSuccess(slot: Int, elapsedMs: Long) {
        val s = _state.value
        val nowHostMs = currentHostTimeMs()
        val pts = GameUtils.missionPoints(s.timerOption)
        val updated = s.localMissions.map {
            if (it.slot == slot && it.status != MissionStatus.COMPLETED) {
                it.copy(status = MissionStatus.COMPLETED, doneAtHostMs = nowHostMs, elapsedMs = elapsedMs)
            } else it
        }
        _state.update { it.copy(localMissions = updated, statusNote = null) }
        _haptics.tryEmit(HapticCue.SUCCESS)

        val payload = MissionDonePayload(
            playerId = s.localPlayerId,
            playerName = s.localPlayerName,
            slot = slot,
            pointsDelta = pts,
            elapsedMs = elapsedMs,
            eventId = UUID.randomUUID().toString(),
            hostTimeMs = nowHostMs
        )
        scope.launch {
            repository?.saveLocalMissions(s.roomCode, updated)
            if (s.isHost) {
                handleHostMissionDone(payload)
            } else {
                transport?.sendToHost(
                    ProtocolEnvelope(
                        type = MessageType.MISSION_DONE,
                        seq = seq.getAndIncrement(),
                        senderId = s.localPlayerId,
                        payload = ProtocolJson.toJson(payload)
                    )
                )
            }
        }
    }

    fun failActiveMission(isTimeout: Boolean = false) {
        val s = _state.value
        val mission = s.activeMission ?: return
        if (mission.status != MissionStatus.PENDING && mission.status != MissionStatus.AWAITING_CONFIRMATION) return
        failMissionBySlot(mission.slot, isTimeout)
    }

    private fun failMissionBySlot(slot: Int, isTimeout: Boolean) {
        val s = _state.value
        val nowHostMs = currentHostTimeMs()
        val updated = s.localMissions.map {
            if (it.slot == slot && (it.status == MissionStatus.PENDING || it.status == MissionStatus.AWAITING_CONFIRMATION)) {
                it.copy(status = MissionStatus.FAILED)
            } else it
        }
        _state.update { it.copy(localMissions = updated, statusNote = null) }
        _haptics.tryEmit(HapticCue.FAIL)

        val roast = ThemeCatalog.randomRoast(s.localPlayerName, isTimeout)
        val payload = MissionFailPayload(
            playerId = s.localPlayerId,
            playerName = s.localPlayerName,
            slot = slot,
            isTimeout = isTimeout,
            roastMessage = roast,
            eventId = UUID.randomUUID().toString(),
            hostTimeMs = nowHostMs
        )
        scope.launch {
            repository?.saveLocalMissions(s.roomCode, updated)
            if (s.isHost) {
                handleHostMissionFail(payload)
            } else {
                transport?.sendToHost(
                    ProtocolEnvelope(
                        type = MessageType.MISSION_FAIL,
                        seq = seq.getAndIncrement(),
                        senderId = s.localPlayerId,
                        payload = ProtocolJson.toJson(payload)
                    )
                )
            }
        }
    }

    fun shuffleRemainingMissions() {
        val s = _state.value
        if (!s.canShuffle) return
        val shuffled = GameUtils.shufflePendingMissionsPreservingDeadlines(s.localMissions)
        _state.update { it.copy(localMissions = shuffled) }
        _haptics.tryEmit(HapticCue.TAP)
        scope.launch { repository?.saveLocalMissions(s.roomCode, shuffled) }
    }

    fun answerIncomingClaim(claim: PendingClaim, approved: Boolean) {
        val s = _state.value
        _state.update { it.copy(pendingClaims = it.pendingClaims.filterNot { c -> c.claimId == claim.claimId }) }
        _haptics.tryEmit(if (approved) HapticCue.SUCCESS else HapticCue.FAIL)
        val nowHostMs = currentHostTimeMs()
        val elapsed = (nowHostMs - (s.startHostTimeMs ?: nowHostMs)).coerceAtLeast(1000L)
        val confirm = ConfirmPayload(
            claimId = claim.claimId,
            senderId = claim.senderId,
            targetId = s.localPlayerId,
            approved = approved,
            slot = claim.missionSlot,
            elapsedMs = elapsed
        )
        scope.launch {
            if (s.isHost) {
                handleHostConfirm(confirm)
            } else {
                transport?.sendToHost(
                    ProtocolEnvelope(
                        type = MessageType.CONFIRM,
                        seq = seq.getAndIncrement(),
                        senderId = s.localPlayerId,
                        payload = ProtocolJson.toJson(confirm)
                    )
                )
            }
        }
    }

    fun sendReaction(eventId: String, targetActorId: String, emoji: ReactionEmoji) {
        val s = _state.value
        if (targetActorId == s.localPlayerId) return
        _haptics.tryEmit(HapticCue.REACTION)
        _state.update { state ->
            val nextToast = if (state.activeToast?.eventId == eventId) {
                state.activeToast.copy(canReact = false)
            } else state.activeToast
            state.copy(activeToast = nextToast)
        }
        val payload = ReactPayload(
            eventId = eventId,
            fromPlayerId = s.localPlayerId,
            fromPlayerName = s.localPlayerName,
            targetActorId = targetActorId,
            emoji = emoji.glyph
        )
        scope.launch {
            if (s.isHost) {
                handleHostReact(payload)
            } else {
                transport?.sendToHost(
                    ProtocolEnvelope(
                        type = MessageType.REACT,
                        seq = seq.getAndIncrement(),
                        senderId = s.localPlayerId,
                        payload = ProtocolJson.toJson(payload)
                    )
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // HOST ANTI-CHEAT GAME ROOM FLOW
    // -------------------------------------------------------------------------

    fun requestOpenGameRoom() {
        val s = _state.value
        if (!s.isHost) return
        val voters = s.players
            .filter { !it.isHost && it.status == PlayerStatus.APPROVED }
            .map { it.id }
            .toSet()
        val reqId = "acc_${UUID.randomUUID().toString().take(6)}"
        val newState = accessMachine.requestAccess(reqId, voters)

        _state.update {
            it.copy(
                accessState = newState,
                accessDeniedByName = null,
                route = if (newState == AccessState.UNLOCKED) AppRoute.GAME_ROOM else it.route
            )
        }
        if (newState == AccessState.REQUESTING) {
            scope.launch {
                transport?.broadcast(
                    ProtocolEnvelope(
                        type = MessageType.ACCESS_REQ,
                        seq = seq.getAndIncrement(),
                        senderId = s.localPlayerId,
                        payload = ProtocolJson.toJson(AccessReqPayload(reqId, s.localPlayerId))
                    )
                )
            }
        }
    }

    fun answerAccessRequest(allow: Boolean) {
        val s = _state.value
        val req = s.incomingAccessRequest ?: return
        _state.update { it.copy(incomingAccessRequest = null) }
        _haptics.tryEmit(HapticCue.TAP)
        scope.launch {
            transport?.sendToHost(
                ProtocolEnvelope(
                    type = MessageType.ACCESS_ANS,
                    seq = seq.getAndIncrement(),
                    senderId = s.localPlayerId,
                    payload = ProtocolJson.toJson(
                        AccessAnsPayload(
                            requestId = req.requestId,
                            playerId = s.localPlayerId,
                            playerName = s.localPlayerName,
                            allow = allow
                        )
                    )
                )
            )
        }
    }

    fun leaveGameRoomToMissions() {
        if (_state.value.isHost) {
            val locked = accessMachine.leaveGameRoom()
            _state.update {
                it.copy(
                    route = AppRoute.DASHBOARD,
                    accessState = locked,
                    accessDeniedByName = null
                )
            }
        } else {
            _state.update { it.copy(route = AppRoute.DASHBOARD) }
        }
    }

    // -------------------------------------------------------------------------
    // END-OF-NIGHT REVEAL
    // -------------------------------------------------------------------------

    fun endGame() {
        val s = _state.value
        if (!s.isHost) return
        tickerJob?.cancel()
        heartbeatJob?.cancel()
        uploadedResults.clear()

        // Host contributes own results locally
        val hostUpload = RevealedPlayerResult(
            playerId = s.localPlayerId,
            playerName = s.localPlayerName,
            points = s.players.firstOrNull { it.id == s.localPlayerId }?.points ?: 0,
            completions = s.players.firstOrNull { it.id == s.localPlayerId }?.completions ?: 0,
            fails = s.players.firstOrNull { it.id == s.localPlayerId }?.fails ?: 0,
            reactionsReceived = s.players.firstOrNull { it.id == s.localPlayerId }?.reactionsReceived ?: 0,
            missions = s.localMissions.map {
                RevealedMissionItem(it.slot, it.text, it.targetName, it.status, it.elapsedMs)
            }
        )
        uploadedResults[s.localPlayerId] = hostUpload

        val order = GameUtils.revealOrderLastPlaceFirst(s.players)
        val initialRevealed = order.map { p ->
            uploadedResults[p.id] ?: RevealedPlayerResult(
                p.id, p.name, p.points, p.completions, p.fails, p.reactionsReceived, emptyList()
            )
        }

        _state.update {
            it.copy(
                route = AppRoute.REVEAL,
                phase = RoomPhase.REVEAL,
                revealedResults = initialRevealed,
                revealIndex = 0,
                revealFinishedAll = false
            )
        }
        scope.launch {
            transport?.broadcast(
                ProtocolEnvelope(
                    type = MessageType.END,
                    seq = seq.getAndIncrement(),
                    senderId = s.localPlayerId,
                    payload = ProtocolJson.toJson(EndPayload(System.currentTimeMillis()))
                )
            )
            delay(400L)
            broadcastRevealState()
            persistHostState()
        }
    }

    fun revealNextPlayer() {
        val s = _state.value
        if (!s.isHost) return
        val nextIndex = s.revealIndex + 1
        val finishedAll = nextIndex >= s.revealedResults.size
        val awards = if (finishedAll) GameUtils.computeAwards(s.players, s.revealedResults) else emptyList()
        _state.update {
            it.copy(
                revealIndex = nextIndex.coerceAtMost(s.revealedResults.lastIndex.coerceAtLeast(0)),
                revealFinishedAll = finishedAll,
                awards = awards
            )
        }
        _haptics.tryEmit(HapticCue.SUCCESS)
        scope.launch { broadcastRevealState() }
    }

    private suspend fun broadcastRevealState() {
        val s = _state.value
        transport?.broadcast(
            ProtocolEnvelope(
                type = MessageType.REVEAL_NEXT,
                seq = seq.getAndIncrement(),
                senderId = s.localPlayerId,
                payload = ProtocolJson.toJson(
                    RevealNextPayload(
                        revealIndex = s.revealIndex,
                        revealedResults = s.revealedResults,
                        finishedAll = s.revealFinishedAll
                    )
                )
            )
        )
    }

    // -------------------------------------------------------------------------
    // DEMO / RESILIENCE HELPERS
    // -------------------------------------------------------------------------

    fun toggleDemoDenyNextAccess() {
        val next = !_state.value.demoDenyNextAccess
        demoSimulator?.denyNextAccessRequest = next
        _state.update { it.copy(demoDenyNextAccess = next) }
    }

    fun toggleDemoSimulateOutOfRange() {
        val next = !_state.value.demoOutOfRangeSimulated
        demoSimulator?.simulateBotDrop(next)
        _state.update { it.copy(demoOutOfRangeSimulated = next) }
    }

    fun triggerDemoHostEnd() {
        demoSimulator?.triggerBotHostEndGame()
    }

    fun cleanupSession() {
        tickerJob?.cancel()
        heartbeatJob?.cancel()
        transportJob?.cancel()
        demoSimulator?.stopAll()
        demoSimulator = null
        demoBus = null
        transport?.close()
        transport = null
        accessMachine.leaveGameRoom()
        peerTokensById.clear()
        pendingTransportPeerMap.clear()
        uploadedResults.clear()
    }

    fun exitToHome() {
        cleanupSession()
        scope.launch { repository?.clearActiveRoomData() }
        _state.value = SusMissionUiState(appearanceMode = _state.value.appearanceMode)
    }

    // -------------------------------------------------------------------------
    // TRANSPORT LISTENER & MESSAGE ROUTING
    // -------------------------------------------------------------------------

    private fun listenToTransport(t: Transport) {
        transportJob?.cancel()
        transportJob = scope.launch {
            t.events.collect { event ->
                when (event) {
                    is TransportEvent.RoomDiscovered -> {
                        _state.update { s ->
                            val existing = s.discoveredRooms.filterNot { it.roomCode == event.room.roomCode }
                            s.copy(discoveredRooms = existing + event.room)
                        }
                    }

                    is TransportEvent.ConnectedToHost -> {
                        _state.update { it.copy(outOfRange = false, hostDropped = false) }
                        if (!_state.value.isHost) {
                            sendJoinRequestToHost()
                        }
                    }

                    is TransportEvent.DisconnectedFromHost -> {
                        if (!_state.value.isHost) {
                            _state.update {
                                it.copy(
                                    outOfRange = true,
                                    hostDropped = it.phase == RoomPhase.IN_GAME,
                                    phase = if (it.phase == RoomPhase.IN_GAME) RoomPhase.PAUSED_HOST_DROP else it.phase,
                                    statusNote = "Connection lost — reconnecting…"
                                )
                            }
                        }
                    }

                    is TransportEvent.OutOfRangeChanged -> {
                        _state.update { it.copy(outOfRange = event.outOfRange) }
                    }

                    is TransportEvent.PeerDisconnected -> {
                        if (_state.value.isHost) {
                            val playerId = pendingTransportPeerMap.entries.firstOrNull { it.value == event.transportPeerId }?.key
                            if (playerId != null) {
                                _state.update { s ->
                                    s.copy(
                                        players = s.players.map {
                                            if (it.id == playerId) it.copy(connected = false, status = PlayerStatus.DISCONNECTED) else it
                                        }
                                    )
                                }
                            }
                        }
                    }

                    is TransportEvent.MessageReceived -> {
                        if (_state.value.isHost) {
                            handleHostIncoming(event.fromPeerId, event.envelope)
                        } else {
                            handleGuestIncoming(event.envelope)
                        }
                    }

                    is TransportEvent.Error -> {
                        _state.update { it.copy(errorNote = event.message) }
                    }

                    else -> Unit
                }
            }
        }
    }

    private suspend fun sendJoinRequestToHost() {
        val s = _state.value
        val req = JoinReqPayload(
            roomCode = s.roomCode,
            playerName = s.localPlayerName,
            publicKey = keyPair.publicKeyBase64,
            sessionToken = sessionToken.ifBlank { null }
        )
        transport?.sendToHost(
            ProtocolEnvelope(
                type = MessageType.JOIN_REQ,
                seq = seq.getAndIncrement(),
                senderId = s.localPlayerId.ifBlank { "pending" },
                payload = ProtocolJson.toJson(req)
            )
        )
    }

    // --- HOST MESSAGE HANDLERS ---

    private suspend fun handleHostIncoming(fromPeerId: String, env: ProtocolEnvelope) {
        val s = _state.value
        when (env.type) {
            MessageType.JOIN_REQ -> {
                val req = ProtocolJson.fromJson<JoinReqPayload>(env.payload) ?: return
                // Check reconnect with existing session token
                if (!req.sessionToken.isNullOrBlank()) {
                    val existingId = peerTokensById.entries.firstOrNull { it.value == req.sessionToken }?.key
                    if (existingId != null) {
                        pendingTransportPeerMap[existingId] = fromPeerId
                        transport?.bindPeerId(fromPeerId, existingId)
                        _state.update { state ->
                            state.copy(
                                players = state.players.map {
                                    if (it.id == existingId) it.copy(connected = true, status = PlayerStatus.APPROVED) else it
                                }
                            )
                        }
                        sendSnapshotToPeer(existingId)
                        return
                    }
                }
                if (s.phase != RoomPhase.LOBBY) {
                    transport?.bindPeerId(fromPeerId, fromPeerId)
                    transport?.sendDirect(
                        fromPeerId,
                        ProtocolEnvelope(
                            type = MessageType.JOIN_NO,
                            seq = seq.getAndIncrement(),
                            senderId = s.localPlayerId,
                            payload = ProtocolJson.toJson(JoinNoPayload("Game already started."))
                        )
                    )
                    return
                }
                val newPlayerId = "p_${UUID.randomUUID().toString().take(8)}"
                pendingTransportPeerMap[newPlayerId] = fromPeerId
                val candidate = PlayerSummary(
                    id = newPlayerId,
                    name = req.playerName,
                    publicKey = req.publicKey,
                    status = PlayerStatus.PENDING
                )
                _state.update { state ->
                    state.copy(pendingJoinRequests = state.pendingJoinRequests + candidate)
                }
            }

            MessageType.CLAIM -> {
                val claim = ProtocolJson.fromJson<ClaimPayload>(env.payload) ?: return
                // Zero-knowledge relay: host never decrypts sealedPayload
                if (claim.targetId == s.localPlayerId) {
                    val decrypted = runCatching { CryptoBox.openString(claim.sealedPayload, keyPair) }.getOrNull()
                    val secret = decrypted?.let { ProtocolJson.fromJson<ClaimSecretPayload>(it) }
                    if (secret != null) {
                        _state.update { state ->
                            state.copy(
                                pendingClaims = state.pendingClaims + PendingClaim(
                                    claimId = secret.claimId,
                                    senderId = claim.senderId,
                                    senderName = secret.senderName,
                                    missionSlot = secret.missionSlot,
                                    missionText = secret.missionText,
                                    receivedAtMs = System.currentTimeMillis()
                                )
                            )
                        }
                        _haptics.tryEmit(HapticCue.CLAIM)
                    }
                } else {
                    transport?.sendDirect(claim.targetId, env)
                }
            }

            MessageType.CONFIRM -> {
                val confirm = ProtocolJson.fromJson<ConfirmPayload>(env.payload) ?: return
                handleHostConfirm(confirm)
            }

            MessageType.MISSION_DONE -> {
                val done = ProtocolJson.fromJson<MissionDonePayload>(env.payload) ?: return
                handleHostMissionDone(done)
            }

            MessageType.MISSION_FAIL -> {
                val fail = ProtocolJson.fromJson<MissionFailPayload>(env.payload) ?: return
                handleHostMissionFail(fail)
            }

            MessageType.REACT -> {
                val react = ProtocolJson.fromJson<ReactPayload>(env.payload) ?: return
                handleHostReact(react)
            }

            MessageType.ACCESS_ANS -> {
                val ans = ProtocolJson.fromJson<AccessAnsPayload>(env.payload) ?: return
                val nextAccess = accessMachine.recordVote(ans.requestId, ans.playerId, ans.playerName, ans.allow)
                _state.update { state ->
                    state.copy(
                        accessState = nextAccess,
                        accessDeniedByName = accessMachine.deniedByName,
                        route = if (nextAccess == AccessState.UNLOCKED) AppRoute.GAME_ROOM else state.route
                    )
                }
                if (nextAccess == AccessState.DENIED) {
                    showToast(
                        ToastBanner(
                            id = UUID.randomUUID().toString(),
                            title = "Access denied",
                            body = "${ans.playerName} blocked viewing the game room."
                        )
                    )
                }
            }

            MessageType.RESULTS_UPLOAD -> {
                val upload = ProtocolJson.fromJson<ResultsUploadPayload>(env.payload) ?: return
                val summary = _state.value.players.firstOrNull { it.id == upload.playerId }
                uploadedResults[upload.playerId] = RevealedPlayerResult(
                    playerId = upload.playerId,
                    playerName = upload.playerName,
                    points = summary?.points ?: 0,
                    completions = summary?.completions ?: 0,
                    fails = summary?.fails ?: 0,
                    reactionsReceived = summary?.reactionsReceived ?: 0,
                    missions = upload.missions
                )
                val order = GameUtils.revealOrderLastPlaceFirst(_state.value.players)
                val merged = order.map { p ->
                    uploadedResults[p.id] ?: RevealedPlayerResult(
                        p.id, p.name, p.points, p.completions, p.fails, p.reactionsReceived, emptyList()
                    )
                }
                _state.update { it.copy(revealedResults = merged) }
                broadcastRevealState()
            }

            else -> Unit
        }
    }

    private suspend fun handleHostConfirm(confirm: ConfirmPayload) {
        val s = _state.value
        if (confirm.approved) {
            val sender = s.players.firstOrNull { it.id == confirm.senderId } ?: return
            val pts = GameUtils.missionPoints(s.timerOption)
            val payload = MissionDonePayload(
                playerId = sender.id,
                playerName = sender.name,
                slot = confirm.slot,
                pointsDelta = pts,
                elapsedMs = confirm.elapsedMs,
                eventId = UUID.randomUUID().toString(),
                hostTimeMs = System.currentTimeMillis()
            )
            handleHostMissionDone(payload)
        }
        // Forward CONFIRM to sender so their AWAITING_CONFIRMATION updates
        if (confirm.senderId == s.localPlayerId) {
            applyConfirmLocally(confirm)
        } else {
            transport?.sendDirect(
                confirm.senderId,
                ProtocolEnvelope(
                    type = MessageType.CONFIRM,
                    seq = seq.getAndIncrement(),
                    senderId = s.localPlayerId,
                    targetId = confirm.senderId,
                    payload = ProtocolJson.toJson(confirm)
                )
            )
        }
    }

    private suspend fun handleHostMissionDone(done: MissionDonePayload) {
        val event = FeedEvent(
            id = done.eventId,
            timestampHostMs = done.hostTimeMs,
            kind = "MISSION_DONE",
            actorId = done.playerId,
            actorName = done.playerName,
            message = "${done.playerName} completed a mission (+${done.pointsDelta} pts)!"
        )
        _state.update { s ->
            val updatedPlayers = s.players.map { p ->
                if (p.id == done.playerId) {
                    val best = p.fastestMissionMs?.let { minOf(it, done.elapsedMs) } ?: done.elapsedMs
                    p.copy(
                        points = p.points + done.pointsDelta,
                        completions = p.completions + 1,
                        fastestMissionMs = best
                    )
                } else p
            }
            s.copy(players = updatedPlayers, events = listOf(event) + s.events)
        }
        val canReact = done.playerId != _state.value.localPlayerId
        showToast(
            ToastBanner(
                id = done.eventId,
                title = "Mission cleared!",
                body = event.message,
                eventId = done.eventId,
                actorId = done.playerId,
                canReact = canReact
            )
        )
        transport?.broadcast(
            ProtocolEnvelope(
                type = MessageType.MISSION_DONE,
                seq = seq.getAndIncrement(),
                senderId = _state.value.localPlayerId,
                payload = ProtocolJson.toJson(done)
            )
        )
        broadcastScores(event)
        repository?.saveHostEvent(_state.value.roomCode, event)
        persistHostState()
    }

    private suspend fun handleHostMissionFail(fail: MissionFailPayload) {
        val event = FeedEvent(
            id = fail.eventId,
            timestampHostMs = fail.hostTimeMs,
            kind = "ROAST",
            actorId = fail.playerId,
            actorName = fail.playerName,
            message = fail.roastMessage
        )
        _state.update { s ->
            val updatedPlayers = s.players.map { p ->
                if (p.id == fail.playerId) p.copy(fails = p.fails + 1) else p
            }
            s.copy(players = updatedPlayers, events = listOf(event) + s.events)
        }
        showToast(
            ToastBanner(
                id = fail.eventId,
                title = if (fail.isTimeout) "⏱ Time's up!" else "Busted!",
                body = fail.roastMessage,
                isRoast = true
            )
        )
        transport?.broadcast(
            ProtocolEnvelope(
                type = MessageType.MISSION_FAIL,
                seq = seq.getAndIncrement(),
                senderId = _state.value.localPlayerId,
                payload = ProtocolJson.toJson(fail)
            )
        )
        broadcastScores(event)
        repository?.saveHostEvent(_state.value.roomCode, event)
        persistHostState()
    }

    private suspend fun handleHostReact(react: ReactPayload) {
        _state.update { s ->
            val updatedPlayers = s.players.map { p ->
                if (p.id == react.targetActorId) p.copy(reactionsReceived = p.reactionsReceived + 1) else p
            }
            val updatedEvents = s.events.map { ev ->
                if (ev.id == react.eventId) {
                    val map = ev.reactions.toMutableMap()
                    map[react.emoji] = (map[react.emoji] ?: 0) + 1
                    ev.copy(reactions = map)
                } else ev
            }
            s.copy(players = updatedPlayers, events = updatedEvents)
        }
        if (react.targetActorId == _state.value.localPlayerId) {
            showToast(
                ToastBanner(
                    id = UUID.randomUUID().toString(),
                    title = "${react.emoji} Crowd reaction",
                    body = "${react.fromPlayerName} reacted ${react.emoji} to your mission!"
                )
            )
            _haptics.tryEmit(HapticCue.REACTION)
        }
        transport?.broadcast(
            ProtocolEnvelope(
                type = MessageType.REACT,
                seq = seq.getAndIncrement(),
                senderId = _state.value.localPlayerId,
                payload = ProtocolJson.toJson(react)
            )
        )
        broadcastScores(null)
        persistHostState()
    }

    // --- GUEST MESSAGE HANDLERS ---

    private suspend fun handleGuestIncoming(env: ProtocolEnvelope) {
        when (env.type) {
            MessageType.JOIN_OK -> {
                val ok = ProtocolJson.fromJson<JoinOkPayload>(env.payload) ?: return
                sessionToken = ok.sessionToken
                clockOffsetMs = ok.hostTimeMs - System.currentTimeMillis()
                lastHeartbeatReceivedLocalMs = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        localPlayerId = ok.assignedPlayerId,
                        themeId = ok.themeId,
                        timerOption = ok.timerOption,
                        confirmationMode = ok.confirmationMode,
                        showList = ok.showList,
                        roomCode = ok.roomCode,
                        statusNote = "Approved! Waiting for the host to start…"
                    )
                }
                repository?.saveLocalSession(
                    LocalSessionEntity(
                        roomCode = ok.roomCode,
                        playerId = ok.assignedPlayerId,
                        playerName = _state.value.localPlayerName,
                        sessionToken = ok.sessionToken,
                        publicKeyBase64 = keyPair.publicKeyBase64,
                        privateKeyBase64 = keyPair.privateKeyBase64,
                        clockOffsetMs = clockOffsetMs,
                        isHost = false
                    )
                )
            }

            MessageType.JOIN_NO -> {
                val no = ProtocolJson.fromJson<JoinNoPayload>(env.payload) ?: return
                _state.update {
                    it.copy(route = AppRoute.JOIN_SCAN, errorNote = no.reason, statusNote = null)
                }
            }

            MessageType.ROSTER -> {
                val roster = ProtocolJson.fromJson<RosterPayload>(env.payload) ?: return
                _state.update { it.copy(players = roster.players) }
            }

            MessageType.START -> {
                val start = ProtocolJson.fromJson<StartPayload>(env.payload) ?: return
                val s = _state.value
                val missions = GameUtils.generateLocalMissions(
                    localPlayerId = s.localPlayerId,
                    themeId = start.themeId,
                    timerOption = start.timerOption,
                    startHostTimeMs = start.startHostTimeMs,
                    roster = start.players
                )
                val gameOnEvent = FeedEvent(
                    id = UUID.randomUUID().toString(),
                    timestampHostMs = start.startHostTimeMs,
                    kind = "GAME_ON",
                    actorId = "host",
                    actorName = "Host",
                    message = "Game on! Secret missions deployed."
                )
                _state.update {
                    it.copy(
                        route = AppRoute.DASHBOARD,
                        phase = RoomPhase.IN_GAME,
                        themeId = start.themeId,
                        timerOption = start.timerOption,
                        confirmationMode = start.confirmationMode,
                        showList = start.showList,
                        players = start.players,
                        startHostTimeMs = start.startHostTimeMs,
                        nowHostTimeMs = currentHostTimeMs(),
                        localMissions = missions,
                        events = listOf(gameOnEvent),
                        activeToast = ToastBanner(
                            id = UUID.randomUUID().toString(),
                            title = "Game on!",
                            body = "3 secret missions assigned. Act natural."
                        ),
                        statusNote = null
                    )
                }
                _haptics.tryEmit(HapticCue.SUCCESS)
                startGameTicker()
                repository?.saveLocalMissions(s.roomCode, missions)
            }

            MessageType.CLAIM -> {
                val claim = ProtocolJson.fromJson<ClaimPayload>(env.payload) ?: return
                if (claim.targetId != _state.value.localPlayerId) return
                val decrypted = runCatching { CryptoBox.openString(claim.sealedPayload, keyPair) }.getOrNull() ?: return
                val secret = ProtocolJson.fromJson<ClaimSecretPayload>(decrypted) ?: return
                _state.update { state ->
                    state.copy(
                        pendingClaims = state.pendingClaims + PendingClaim(
                            claimId = secret.claimId,
                            senderId = claim.senderId,
                            senderName = secret.senderName,
                            missionSlot = secret.missionSlot,
                            missionText = secret.missionText,
                            receivedAtMs = System.currentTimeMillis()
                        )
                    )
                }
                _haptics.tryEmit(HapticCue.CLAIM)
            }

            MessageType.CONFIRM -> {
                val confirm = ProtocolJson.fromJson<ConfirmPayload>(env.payload) ?: return
                applyConfirmLocally(confirm)
            }

            MessageType.MISSION_DONE -> {
                val done = ProtocolJson.fromJson<MissionDonePayload>(env.payload) ?: return
                val event = FeedEvent(
                    id = done.eventId,
                    timestampHostMs = done.hostTimeMs,
                    kind = "MISSION_DONE",
                    actorId = done.playerId,
                    actorName = done.playerName,
                    message = "${done.playerName} completed a mission (+${done.pointsDelta} pts)!"
                )
                _state.update { s ->
                    val updatedMissions = if (done.playerId == s.localPlayerId) {
                        s.localMissions.map { m ->
                            if (m.slot == done.slot) m.copy(status = MissionStatus.COMPLETED, doneAtHostMs = done.hostTimeMs, elapsedMs = done.elapsedMs)
                            else m
                        }
                    } else s.localMissions
                    s.copy(
                        localMissions = updatedMissions,
                        events = listOf(event) + s.events
                    )
                }
                showToast(
                    ToastBanner(
                        id = done.eventId,
                        title = "Mission cleared!",
                        body = event.message,
                        eventId = done.eventId,
                        actorId = done.playerId,
                        canReact = done.playerId != _state.value.localPlayerId
                    )
                )
            }

            MessageType.MISSION_FAIL -> {
                val fail = ProtocolJson.fromJson<MissionFailPayload>(env.payload) ?: return
                val event = FeedEvent(
                    id = fail.eventId,
                    timestampHostMs = fail.hostTimeMs,
                    kind = "ROAST",
                    actorId = fail.playerId,
                    actorName = fail.playerName,
                    message = fail.roastMessage
                )
                _state.update { s -> s.copy(events = listOf(event) + s.events) }
                showToast(
                    ToastBanner(
                        id = fail.eventId,
                        title = if (fail.isTimeout) "⏱ Time's up!" else "Busted!",
                        body = fail.roastMessage,
                        isRoast = true
                    )
                )
            }

            MessageType.REACT -> {
                val react = ProtocolJson.fromJson<ReactPayload>(env.payload) ?: return
                _state.update { s ->
                    val updatedEvents = s.events.map { ev ->
                        if (ev.id == react.eventId) {
                            val map = ev.reactions.toMutableMap()
                            map[react.emoji] = (map[react.emoji] ?: 0) + 1
                            ev.copy(reactions = map)
                        } else ev
                    }
                    s.copy(events = updatedEvents)
                }
                if (react.targetActorId == _state.value.localPlayerId) {
                    showToast(
                        ToastBanner(
                            id = UUID.randomUUID().toString(),
                            title = "${react.emoji} Crowd reaction",
                            body = "${react.fromPlayerName} reacted ${react.emoji} to your mission!"
                        )
                    )
                    _haptics.tryEmit(HapticCue.REACTION)
                }
            }

            MessageType.ACCESS_REQ -> {
                val req = ProtocolJson.fromJson<AccessReqPayload>(env.payload) ?: return
                _state.update { it.copy(incomingAccessRequest = req) }
                _haptics.tryEmit(HapticCue.CLAIM)
            }

            MessageType.LIST_TOGGLE -> {
                val toggle = ProtocolJson.fromJson<ListTogglePayload>(env.payload) ?: return
                _state.update { it.copy(showList = toggle.showList) }
            }

            MessageType.SCORES -> {
                val scores = ProtocolJson.fromJson<ScoresPayload>(env.payload) ?: return
                _state.update { s -> s.copy(players = scores.players) }
            }

            MessageType.END -> {
                tickerJob?.cancel()
                val s = _state.value
                _state.update { it.copy(route = AppRoute.REVEAL, phase = RoomPhase.REVEAL) }
                val upload = ResultsUploadPayload(
                    playerId = s.localPlayerId,
                    playerName = s.localPlayerName,
                    missions = s.localMissions.map {
                        RevealedMissionItem(it.slot, it.text, it.targetName, it.status, it.elapsedMs)
                    }
                )
                transport?.sendToHost(
                    ProtocolEnvelope(
                        type = MessageType.RESULTS_UPLOAD,
                        seq = seq.getAndIncrement(),
                        senderId = s.localPlayerId,
                        payload = ProtocolJson.toJson(upload)
                    )
                )
            }

            MessageType.REVEAL_NEXT -> {
                val rev = ProtocolJson.fromJson<RevealNextPayload>(env.payload) ?: return
                val awards = if (rev.finishedAll) {
                    GameUtils.computeAwards(_state.value.players, rev.revealedResults)
                } else emptyList()
                _state.update {
                    it.copy(
                        route = AppRoute.REVEAL,
                        phase = RoomPhase.REVEAL,
                        revealedResults = rev.revealedResults,
                        revealIndex = rev.revealIndex,
                        revealFinishedAll = rev.finishedAll,
                        awards = awards
                    )
                }
            }

            MessageType.HEARTBEAT -> {
                val hb = ProtocolJson.fromJson<HeartbeatPayload>(env.payload) ?: return
                lastHeartbeatReceivedLocalMs = System.currentTimeMillis()
                clockOffsetMs = hb.hostTimeMs - lastHeartbeatReceivedLocalMs
                _state.update {
                    it.copy(
                        outOfRange = false,
                        hostDropped = false,
                        phase = hb.phase
                    )
                }
            }

            MessageType.SNAPSHOT -> {
                val snap = ProtocolJson.fromJson<SnapshotPayload>(env.payload) ?: return
                lastHeartbeatReceivedLocalMs = System.currentTimeMillis()
                clockOffsetMs = snap.hostTimeMs - lastHeartbeatReceivedLocalMs
                _state.update {
                    it.copy(
                        roomCode = snap.roomCode,
                        themeId = snap.themeId,
                        timerOption = snap.timerOption,
                        confirmationMode = snap.confirmationMode,
                        showList = snap.showList,
                        phase = snap.phase,
                        startHostTimeMs = snap.startHostTimeMs,
                        players = snap.players,
                        events = snap.events,
                        accessState = snap.accessState,
                        revealedResults = snap.revealedResults,
                        revealIndex = snap.revealIndex,
                        outOfRange = false,
                        hostDropped = false,
                        statusNote = null
                    )
                }
            }

            else -> Unit
        }
    }

    private fun applyConfirmLocally(confirm: ConfirmPayload) {
        _state.update { s ->
            val updated = s.localMissions.map { m ->
                if (m.slot == confirm.slot) {
                    if (confirm.approved) {
                        m.copy(
                            status = MissionStatus.COMPLETED,
                            doneAtHostMs = currentHostTimeMs(),
                            elapsedMs = confirm.elapsedMs
                        )
                    } else {
                        m.copy(status = MissionStatus.PENDING)
                    }
                } else m
            }
            val note = if (confirm.approved) "Confirmed! Points awarded." else "Target denied the claim — try again!"
            s.copy(localMissions = updated, statusNote = note)
        }
        _haptics.tryEmit(if (confirm.approved) HapticCue.SUCCESS else HapticCue.FAIL)
    }

    // -------------------------------------------------------------------------
    // TIMERS, HEARTBEATS & SNAPSHOTS
    // -------------------------------------------------------------------------

    private fun currentHostTimeMs(): Long = System.currentTimeMillis() + clockOffsetMs

    private fun startGameTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (true) {
                delay(250L)
                val s = _state.value
                if (s.phase != RoomPhase.IN_GAME) continue
                val nowHost = currentHostTimeMs()
                _state.update { it.copy(nowHostTimeMs = nowHost) }

                // Auto-fail expired missions
                if (s.timerOption != TimerOption.OFF) {
                    val expired = s.localMissions.filter {
                        (it.status == MissionStatus.PENDING || it.status == MissionStatus.AWAITING_CONFIRMATION) &&
                            it.deadlineHostMs != null && nowHost >= it.deadlineHostMs
                    }
                    expired.forEach { m -> failMissionBySlot(m.slot, isTimeout = true) }
                }

                // Guest heartbeat watchdog
                if (!s.isHost && System.currentTimeMillis() - lastHeartbeatReceivedLocalMs > 8_500L) {
                    if (!s.outOfRange) {
                        _state.update { it.copy(outOfRange = true) }
                    }
                }
            }
        }
    }

    private fun startHostHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                delay(3_000L)
                val s = _state.value
                if (!s.isHost || s.phase == RoomPhase.ENDED) break
                transport?.broadcast(
                    ProtocolEnvelope(
                        type = MessageType.HEARTBEAT,
                        seq = seq.getAndIncrement(),
                        senderId = s.localPlayerId,
                        payload = ProtocolJson.toJson(
                            HeartbeatPayload(System.currentTimeMillis(), s.phase)
                        )
                    )
                )
            }
        }
    }

    private suspend fun broadcastRoster(locked: Boolean) {
        val s = _state.value
        transport?.broadcast(
            ProtocolEnvelope(
                type = MessageType.ROSTER,
                seq = seq.getAndIncrement(),
                senderId = s.localPlayerId,
                payload = ProtocolJson.toJson(RosterPayload(s.players, locked))
            )
        )
    }

    private suspend fun broadcastScores(latestEvent: FeedEvent?) {
        val s = _state.value
        transport?.broadcast(
            ProtocolEnvelope(
                type = MessageType.SCORES,
                seq = seq.getAndIncrement(),
                senderId = s.localPlayerId,
                payload = ProtocolJson.toJson(
                    ScoresPayload(
                        players = s.players,
                        latestEvent = latestEvent,
                        accessState = s.accessState,
                        deniedByName = s.accessDeniedByName
                    )
                )
            )
        )
    }

    private suspend fun sendSnapshotToPeer(playerId: String) {
        val s = _state.value
        val snap = SnapshotPayload(
            roomCode = s.roomCode,
            themeId = s.themeId,
            timerOption = s.timerOption,
            confirmationMode = s.confirmationMode,
            showList = s.showList,
            phase = s.phase,
            hostTimeMs = System.currentTimeMillis(),
            startHostTimeMs = s.startHostTimeMs,
            players = s.players,
            events = s.events,
            accessState = s.accessState,
            revealedResults = s.revealedResults,
            revealIndex = s.revealIndex
        )
        transport?.sendDirect(
            playerId,
            ProtocolEnvelope(
                type = MessageType.SNAPSHOT,
                seq = seq.getAndIncrement(),
                senderId = s.localPlayerId,
                targetId = playerId,
                payload = ProtocolJson.toJson(snap)
            )
        )
    }

    private fun showToast(toast: ToastBanner) {
        toastJob?.cancel()
        _state.update { it.copy(activeToast = toast) }
        toastJob = scope.launch {
            delay(5_500L)
            _state.update { s -> if (s.activeToast?.id == toast.id) s.copy(activeToast = null) else s }
        }
    }

    fun dismissToast() {
        toastJob?.cancel()
        _state.update { it.copy(activeToast = null) }
    }

    private suspend fun persistHostState() {
        val s = _state.value
        if (!s.isHost) return
        repository?.saveHostState(
            roomCode = s.roomCode,
            serviceUuid = s.serviceUuid,
            themeId = s.themeId,
            timerOption = s.timerOption,
            confirmationMode = s.confirmationMode,
            showList = s.showList,
            phase = s.phase,
            accessState = s.accessState,
            startHostTimeMs = s.startHostTimeMs,
            players = s.players,
            sessionTokensById = peerTokensById
        )
    }
}
