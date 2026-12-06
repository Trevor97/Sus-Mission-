package com.example.game

import com.example.crypto.CryptoBox
import com.example.crypto.KeyPairBytes
import com.example.data.ThemeCatalog
import com.example.model.ConfirmationMode
import com.example.model.GameThemeId
import com.example.model.MissionStatus
import com.example.model.PlayerMission
import com.example.model.PlayerStatus
import com.example.model.PlayerSummary
import com.example.model.ReactionEmoji
import com.example.model.RevealedMissionItem
import com.example.model.RoomPhase
import com.example.model.TimerOption
import com.example.protocol.AccessAnsPayload
import com.example.protocol.AccessReqPayload
import com.example.protocol.ClaimPayload
import com.example.protocol.ClaimSecretPayload
import com.example.protocol.ConfirmPayload
import com.example.protocol.JoinOkPayload
import com.example.protocol.JoinReqPayload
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
import com.example.protocol.StartPayload
import com.example.transport.DiscoveredRoom
import com.example.transport.GattUuids
import com.example.transport.LoopbackBus
import com.example.transport.LoopbackTransport
import com.example.transport.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Interactive Demo Mode simulator operating strictly over LoopbackTransport so all
 * ChunkCodec, CryptoBox E2E encryption, scoring, access votes, and reveal flows run for real.
 */
class DemoBotSimulator(
    private val scope: CoroutineScope,
    private val bus: LoopbackBus
) {
    private val seq = AtomicLong(1)
    private val jobs = mutableListOf<Job>()
    private val botTransports = mutableListOf<LoopbackTransport>()

    @Volatile
    var denyNextAccessRequest: Boolean = false

    private data class BotPeer(
        val id: String,
        val name: String,
        val keyPair: KeyPairBytes,
        val transport: LoopbackTransport,
        var missions: List<PlayerMission> = emptyList(),
        var sessionToken: String = "",
        var startHostTimeMs: Long = 0L,
        var confirmationMode: ConfirmationMode = ConfirmationMode.TARGET_CONFIRMS,
        var roster: List<PlayerSummary> = emptyList()
    )

    private val bots = mutableListOf<BotPeer>()
    private var virtualHostJob: Job? = null

    fun startBotsJoiningHostRoom(
        roomCode: String,
        serviceUuid: String,
        humanHostId: String,
        humanHostName: String
    ) {
        stopAll()
        val botNames = listOf("Alex", "Maya", "Sam")
        botNames.forEachIndexed { idx, name ->
            val kp = CryptoBox.generateKeyPair()
            val transport = LoopbackTransport(endpointId = "bot_peer_$idx", bus = bus, isHostRole = false)
            botTransports.add(transport)
            val bot = BotPeer(
                id = "bot_${idx + 1}",
                name = name,
                keyPair = kp,
                transport = transport
            )
            bots.add(bot)

            val job = scope.launch {
                launchBotMessageLoop(bot, humanHostId, humanHostName)
                delay(450L + idx * 550L)
                transport.connectToRoom(
                    DiscoveredRoom(
                        roomCode = roomCode,
                        serviceUuid = serviceUuid,
                        deviceAddress = "LOOPBACK-HOST-$roomCode",
                        advertisedName = GattUuids.advertisedLocalName(roomCode),
                        rssi = -38
                    )
                )
                delay(200L)
                val req = JoinReqPayload(
                    roomCode = roomCode,
                    playerName = bot.name,
                    publicKey = bot.keyPair.publicKeyBase64
                )
                transport.sendToHost(
                    ProtocolEnvelope(
                        type = MessageType.JOIN_REQ,
                        seq = seq.getAndIncrement(),
                        senderId = bot.transport.endpointId,
                        payload = ProtocolJson.toJson(req)
                    )
                )
            }
            jobs.add(job)
        }
    }

    private fun launchBotMessageLoop(
        bot: BotPeer,
        humanHostId: String,
        humanHostName: String
    ) {
        val job = scope.launch {
            var activeGameJob: Job? = null
            bot.transport.events.collect { ev ->
                if (ev !is TransportEvent.MessageReceived) return@collect
                val env = ev.envelope
                when (env.type) {
                    MessageType.JOIN_OK -> {
                        val ok = ProtocolJson.fromJson<JoinOkPayload>(env.payload) ?: return@collect
                        bot.sessionToken = ok.sessionToken
                    }

                    MessageType.START -> {
                        val start = ProtocolJson.fromJson<StartPayload>(env.payload) ?: return@collect
                        bot.startHostTimeMs = start.startHostTimeMs
                        bot.confirmationMode = start.confirmationMode
                        bot.roster = start.players
                        bot.missions = GameUtils.generateLocalMissions(
                            localPlayerId = bot.id,
                            themeId = start.themeId,
                            timerOption = start.timerOption,
                            startHostTimeMs = start.startHostTimeMs,
                            roster = start.players
                        )
                        activeGameJob?.cancel()
                        activeGameJob = scope.launch {
                            simulateBotPlayLoop(bot, start, humanHostId, humanHostName)
                        }
                    }

                    MessageType.CLAIM -> {
                        val claim = ProtocolJson.fromJson<ClaimPayload>(env.payload) ?: return@collect
                        if (claim.targetId != bot.id) return@collect
                        // Decrypt sealed box with bot's private key
                        val decryptedJson = runCatching {
                            CryptoBox.openString(claim.sealedPayload, bot.keyPair)
                        }.getOrNull() ?: return@collect
                        val secret = ProtocolJson.fromJson<ClaimSecretPayload>(decryptedJson) ?: return@collect
                        launch {
                            delay(1400L)
                            val confirm = ConfirmPayload(
                                claimId = secret.claimId,
                                senderId = claim.senderId,
                                targetId = bot.id,
                                approved = true,
                                slot = secret.missionSlot,
                                elapsedMs = (System.currentTimeMillis() - bot.startHostTimeMs).coerceAtLeast(1000L)
                            )
                            bot.transport.sendToHost(
                                ProtocolEnvelope(
                                    type = MessageType.CONFIRM,
                                    seq = seq.getAndIncrement(),
                                    senderId = bot.id,
                                    payload = ProtocolJson.toJson(confirm)
                                )
                            )
                        }
                    }

                    MessageType.MISSION_DONE -> {
                        val done = ProtocolJson.fromJson<MissionDonePayload>(env.payload) ?: return@collect
                        if (done.playerId != bot.id && Random.nextBoolean()) {
                            launch {
                                delay(Random.nextLong(600, 1800))
                                val emoji = ReactionEmoji.entries.random().glyph
                                val react = ReactPayload(
                                    eventId = done.eventId,
                                    fromPlayerId = bot.id,
                                    fromPlayerName = bot.name,
                                    targetActorId = done.playerId,
                                    emoji = emoji
                                )
                                bot.transport.sendToHost(
                                    ProtocolEnvelope(
                                        type = MessageType.REACT,
                                        seq = seq.getAndIncrement(),
                                        senderId = bot.id,
                                        payload = ProtocolJson.toJson(react)
                                    )
                                )
                            }
                        }
                    }

                    MessageType.ACCESS_REQ -> {
                        val req = ProtocolJson.fromJson<AccessReqPayload>(env.payload) ?: return@collect
                        launch {
                            delay(Random.nextLong(700, 1500))
                            val shouldDeny = denyNextAccessRequest && bot.id == "bot_2"
                            if (shouldDeny) denyNextAccessRequest = false
                            val ans = AccessAnsPayload(
                                requestId = req.requestId,
                                playerId = bot.id,
                                playerName = bot.name,
                                allow = !shouldDeny
                            )
                            bot.transport.sendToHost(
                                ProtocolEnvelope(
                                    type = MessageType.ACCESS_ANS,
                                    seq = seq.getAndIncrement(),
                                    senderId = bot.id,
                                    payload = ProtocolJson.toJson(ans)
                                )
                            )
                        }
                    }

                    MessageType.END -> {
                        activeGameJob?.cancel()
                        val upload = ResultsUploadPayload(
                            playerId = bot.id,
                            playerName = bot.name,
                            missions = bot.missions.map { m ->
                                RevealedMissionItem(
                                    slot = m.slot,
                                    text = m.text,
                                    targetName = m.targetName,
                                    status = m.status,
                                    elapsedMs = m.elapsedMs
                                )
                            }
                        )
                        bot.transport.sendToHost(
                            ProtocolEnvelope(
                                type = MessageType.RESULTS_UPLOAD,
                                seq = seq.getAndIncrement(),
                                senderId = bot.id,
                                payload = ProtocolJson.toJson(upload)
                            )
                        )
                    }

                    else -> Unit
                }
            }
        }
        jobs.add(job)
    }

    private suspend fun simulateBotPlayLoop(
        bot: BotPeer,
        start: StartPayload,
        humanHostId: String,
        humanHostName: String
    ) {
        val pointsValue = GameUtils.missionPoints(start.timerOption)
        for (idx in bot.missions.indices) {
            delay(Random.nextLong(7000L, 14000L))
            val m = bot.missions[idx]
            if (m.status != MissionStatus.PENDING) continue
            val succeed = Random.nextFloat() < 0.72f
            if (succeed) {
                val now = System.currentTimeMillis()
                val elapsed = (now - start.startHostTimeMs).coerceAtLeast(1500L)
                bot.missions = bot.missions.toMutableList().also {
                    it[idx] = m.copy(status = MissionStatus.COMPLETED, doneAtHostMs = now, elapsedMs = elapsed)
                }
                if (start.confirmationMode == ConfirmationMode.TARGET_CONFIRMS && m.targetId == humanHostId) {
                    val claimId = "claim_${bot.id}_${m.slot}"
                    val hostPubKey = bot.roster.firstOrNull { it.id == humanHostId }?.publicKey
                    if (!hostPubKey.isNullOrBlank()) {
                        val secret = ClaimSecretPayload(claimId, bot.name, m.slot, m.text)
                        val sealed = CryptoBox.sealString(ProtocolJson.toJson(secret), hostPubKey)
                        val claim = ClaimPayload(claimId, bot.id, humanHostId, m.slot, sealed)
                        bot.transport.sendToHost(
                            ProtocolEnvelope(
                                type = MessageType.CLAIM,
                                seq = seq.getAndIncrement(),
                                senderId = bot.id,
                                targetId = humanHostId,
                                payload = ProtocolJson.toJson(claim)
                            )
                        )
                        continue
                    }
                }
                val done = MissionDonePayload(
                    playerId = bot.id,
                    playerName = bot.name,
                    slot = m.slot,
                    pointsDelta = pointsValue,
                    elapsedMs = elapsed,
                    eventId = UUID.randomUUID().toString(),
                    hostTimeMs = now
                )
                bot.transport.sendToHost(
                    ProtocolEnvelope(
                        type = MessageType.MISSION_DONE,
                        seq = seq.getAndIncrement(),
                        senderId = bot.id,
                        payload = ProtocolJson.toJson(done)
                    )
                )
            } else {
                bot.missions = bot.missions.toMutableList().also {
                    it[idx] = m.copy(status = MissionStatus.FAILED)
                }
                val fail = MissionFailPayload(
                    playerId = bot.id,
                    playerName = bot.name,
                    slot = m.slot,
                    isTimeout = false,
                    roastMessage = ThemeCatalog.randomRoast(bot.name, isTimeout = false),
                    eventId = UUID.randomUUID().toString(),
                    hostTimeMs = System.currentTimeMillis()
                )
                bot.transport.sendToHost(
                    ProtocolEnvelope(
                        type = MessageType.MISSION_FAIL,
                        seq = seq.getAndIncrement(),
                        senderId = bot.id,
                        payload = ProtocolJson.toJson(fail)
                    )
                )
            }
        }
    }

    /**
     * Simulates a full virtual Host + 2 other virtual Guests when the human user chooses
     * "Demo as Guest" on a single phone.
     */
    fun startVirtualHostForGuestDemo(
        themeId: GameThemeId = GameThemeId.PARTY_NIGHT,
        timerOption: TimerOption = TimerOption.TWO_MIN,
        confirmationMode: ConfirmationMode = ConfirmationMode.TARGET_CONFIRMS
    ): DiscoveredRoom {
        stopAll()
        val roomCode = "DEMO"
        val serviceUuid = GattUuids.SERVICE_UUID.toString()
        val hostTransport = LoopbackTransport("virtual_host", bus, isHostRole = true)
        val hostKeys = CryptoBox.generateKeyPair()
        val botKeys = listOf(CryptoBox.generateKeyPair(), CryptoBox.generateKeyPair())
        val botNames = listOf("Jordan", "Priya")
        val players = mutableListOf(
            PlayerSummary(
                id = "host_demo",
                name = "Casey (Host)",
                publicKey = hostKeys.publicKeyBase64,
                status = PlayerStatus.APPROVED,
                isHost = true
            ),
            PlayerSummary(
                id = "bot_g1",
                name = botNames[0],
                publicKey = botKeys[0].publicKeyBase64,
                status = PlayerStatus.APPROVED
            ),
            PlayerSummary(
                id = "bot_g2",
                name = botNames[1],
                publicKey = botKeys[1].publicKeyBase64,
                status = PlayerStatus.APPROVED
            )
        )
        var humanId: String? = null
        var startHostTimeMs = 0L

        virtualHostJob = scope.launch {
            hostTransport.startHost(roomCode, serviceUuid)
            hostTransport.events.collect { ev ->
                if (ev !is TransportEvent.MessageReceived) return@collect
                val env = ev.envelope
                when (env.type) {
                    MessageType.JOIN_REQ -> {
                        val req = ProtocolJson.fromJson<JoinReqPayload>(env.payload) ?: return@collect
                        val assignedId = "guest_human"
                        humanId = assignedId
                        hostTransport.bindPeerId(ev.fromPeerId, assignedId)
                        val human = PlayerSummary(
                            id = assignedId,
                            name = req.playerName,
                            publicKey = req.publicKey,
                            status = PlayerStatus.APPROVED
                        )
                        players.add(human)
                        hostTransport.sendDirect(
                            assignedId,
                            ProtocolEnvelope(
                                type = MessageType.JOIN_OK,
                                seq = seq.getAndIncrement(),
                                senderId = "host_demo",
                                targetId = assignedId,
                                payload = ProtocolJson.toJson(
                                    JoinOkPayload(
                                        assignedPlayerId = assignedId,
                                        sessionToken = "tok_demo_human",
                                        hostTimeMs = System.currentTimeMillis(),
                                        themeId = themeId,
                                        timerOption = timerOption,
                                        confirmationMode = confirmationMode,
                                        showList = true,
                                        roomCode = roomCode
                                    )
                                )
                            )
                        )
                        hostTransport.broadcast(
                            ProtocolEnvelope(
                                type = MessageType.ROSTER,
                                seq = seq.getAndIncrement(),
                                senderId = "host_demo",
                                payload = ProtocolJson.toJson(RosterPayload(players.toList(), locked = false))
                            )
                        )
                        // Automatically start the demo match after a short lobby moment
                        launch {
                            delay(2400L)
                            startHostTimeMs = System.currentTimeMillis()
                            hostTransport.broadcast(
                                ProtocolEnvelope(
                                    type = MessageType.START,
                                    seq = seq.getAndIncrement(),
                                    senderId = "host_demo",
                                    payload = ProtocolJson.toJson(
                                        StartPayload(
                                            startHostTimeMs = startHostTimeMs,
                                            themeId = themeId,
                                            timerOption = timerOption,
                                            confirmationMode = confirmationMode,
                                            showList = true,
                                            players = players.toList()
                                        )
                                    )
                                )
                            )
                            // Periodically send simulated bot activity & a host access vote
                            delay(9000L)
                            val targetHuman = players.firstOrNull { it.id == humanId }
                            if (targetHuman != null) {
                                val secret = ClaimSecretPayload(
                                    claimId = "demo_claim_1",
                                    senderName = botNames[0],
                                    missionSlot = 1,
                                    missionText = "Get ${targetHuman.name} to give you an unprompted high five."
                                )
                                val sealed = CryptoBox.sealString(ProtocolJson.toJson(secret), targetHuman.publicKey)
                                hostTransport.sendDirect(
                                    targetHuman.id,
                                    ProtocolEnvelope(
                                        type = MessageType.CLAIM,
                                        seq = seq.getAndIncrement(),
                                        senderId = "bot_g1",
                                        targetId = targetHuman.id,
                                        payload = ProtocolJson.toJson(
                                            ClaimPayload("demo_claim_1", "bot_g1", targetHuman.id, 1, sealed)
                                        )
                                    )
                                )
                            }
                            delay(7000L)
                            hostTransport.broadcast(
                                ProtocolEnvelope(
                                    type = MessageType.ACCESS_REQ,
                                    seq = seq.getAndIncrement(),
                                    senderId = "host_demo",
                                    payload = ProtocolJson.toJson(AccessReqPayload("demo_acc_1", "host_demo"))
                                )
                            )
                        }
                    }

                    MessageType.CLAIM -> {
                        val claim = ProtocolJson.fromJson<ClaimPayload>(env.payload) ?: return@collect
                        // Auto-confirm on behalf of virtual target
                        launch {
                            delay(1300L)
                            val idx = players.indexOfFirst { it.id == claim.senderId }
                            if (idx >= 0) {
                                val p = players[idx]
                                val pts = GameUtils.missionPoints(timerOption)
                                players[idx] = p.copy(points = p.points + pts, completions = p.completions + 1)
                                hostTransport.broadcast(
                                    ProtocolEnvelope(
                                        type = MessageType.MISSION_DONE,
                                        seq = seq.getAndIncrement(),
                                        senderId = "host_demo",
                                        payload = ProtocolJson.toJson(
                                            MissionDonePayload(
                                                playerId = p.id,
                                                playerName = p.name,
                                                slot = claim.slot,
                                                pointsDelta = pts,
                                                elapsedMs = (System.currentTimeMillis() - startHostTimeMs).coerceAtLeast(1500L),
                                                eventId = UUID.randomUUID().toString(),
                                                hostTimeMs = System.currentTimeMillis()
                                            )
                                        )
                                    )
                                )
                                hostTransport.broadcast(
                                    ProtocolEnvelope(
                                        type = MessageType.SCORES,
                                        seq = seq.getAndIncrement(),
                                        senderId = "host_demo",
                                        payload = ProtocolJson.toJson(ScoresPayload(players.toList()))
                                    )
                                )
                            }
                        }
                    }

                    MessageType.CONFIRM -> {
                        val confirm = ProtocolJson.fromJson<ConfirmPayload>(env.payload) ?: return@collect
                        if (confirm.approved) {
                            val idx = players.indexOfFirst { it.id == confirm.senderId }
                            if (idx >= 0) {
                                val p = players[idx]
                                val pts = GameUtils.missionPoints(timerOption)
                                players[idx] = p.copy(points = p.points + pts, completions = p.completions + 1)
                                hostTransport.broadcast(
                                    ProtocolEnvelope(
                                        type = MessageType.MISSION_DONE,
                                        seq = seq.getAndIncrement(),
                                        senderId = "host_demo",
                                        payload = ProtocolJson.toJson(
                                            MissionDonePayload(
                                                playerId = p.id,
                                                playerName = p.name,
                                                slot = confirm.slot,
                                                pointsDelta = pts,
                                                elapsedMs = confirm.elapsedMs,
                                                eventId = UUID.randomUUID().toString(),
                                                hostTimeMs = System.currentTimeMillis()
                                            )
                                        )
                                    )
                                )
                            }
                        }
                    }

                    MessageType.MISSION_DONE -> {
                        val done = ProtocolJson.fromJson<MissionDonePayload>(env.payload) ?: return@collect
                        val idx = players.indexOfFirst { it.id == done.playerId }
                        if (idx >= 0) {
                            val p = players[idx]
                            players[idx] = p.copy(points = p.points + done.pointsDelta, completions = p.completions + 1)
                        }
                        hostTransport.broadcast(env)
                        hostTransport.broadcast(
                            ProtocolEnvelope(
                                type = MessageType.SCORES,
                                seq = seq.getAndIncrement(),
                                senderId = "host_demo",
                                payload = ProtocolJson.toJson(ScoresPayload(players.toList()))
                            )
                        )
                    }

                    MessageType.MISSION_FAIL -> {
                        val fail = ProtocolJson.fromJson<MissionFailPayload>(env.payload) ?: return@collect
                        val idx = players.indexOfFirst { it.id == fail.playerId }
                        if (idx >= 0) {
                            val p = players[idx]
                            players[idx] = p.copy(fails = p.fails + 1)
                        }
                        hostTransport.broadcast(env)
                        hostTransport.broadcast(
                            ProtocolEnvelope(
                                type = MessageType.SCORES,
                                seq = seq.getAndIncrement(),
                                senderId = "host_demo",
                                payload = ProtocolJson.toJson(ScoresPayload(players.toList()))
                            )
                        )
                    }

                    MessageType.RESULTS_UPLOAD -> {
                        val upload = ProtocolJson.fromJson<ResultsUploadPayload>(env.payload) ?: return@collect
                        val results = GameUtils.revealOrderLastPlaceFirst(players).map { p ->
                            if (p.id == upload.playerId) {
                                com.example.model.RevealedPlayerResult(
                                    p.id, p.name, p.points, p.completions, p.fails, p.reactionsReceived, upload.missions
                                )
                            } else {
                                com.example.model.RevealedPlayerResult(
                                    p.id, p.name, p.points, p.completions, p.fails, p.reactionsReceived,
                                    GameUtils.generateLocalMissions(p.id, themeId, timerOption, startHostTimeMs, players).map {
                                        RevealedMissionItem(it.slot, it.text, it.targetName, MissionStatus.COMPLETED, 28_000L)
                                    }
                                )
                            }
                        }
                        hostTransport.broadcast(
                            ProtocolEnvelope(
                                type = MessageType.REVEAL_NEXT,
                                seq = seq.getAndIncrement(),
                                senderId = "host_demo",
                                payload = ProtocolJson.toJson(
                                    RevealNextPayload(0, results, finishedAll = false)
                                )
                            )
                        )
                    }

                    else -> Unit
                }
            }
        }

        return DiscoveredRoom(
            roomCode = roomCode,
            serviceUuid = serviceUuid,
            deviceAddress = "LOOPBACK-HOST-$roomCode",
            advertisedName = GattUuids.advertisedLocalName(roomCode),
            rssi = -36,
            hostPublicKey = hostKeys.publicKeyBase64
        )
    }

    fun triggerBotHostEndGame() {
        scope.launch {
            val hostTransport = LoopbackTransport("virtual_host_trigger", bus, isHostRole = true)
            hostTransport.broadcast(
                ProtocolEnvelope(
                    type = MessageType.END,
                    seq = seq.getAndIncrement(),
                    senderId = "host_demo",
                    payload = ProtocolJson.toJson(com.example.protocol.EndPayload(System.currentTimeMillis()))
                )
            )
        }
    }

    fun simulateBotDrop(outOfRange: Boolean) {
        botTransports.firstOrNull()?.setOutOfRange(outOfRange)
    }

    fun stopAll() {
        virtualHostJob?.cancel()
        virtualHostJob = null
        jobs.forEach { it.cancel() }
        jobs.clear()
        botTransports.forEach { it.close() }
        botTransports.clear()
        bots.clear()
    }
}
