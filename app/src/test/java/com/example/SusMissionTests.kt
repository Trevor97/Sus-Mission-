package com.example

import com.example.crypto.CryptoBox
import com.example.game.AccessApprovalStateMachine
import com.example.game.AppRoute
import com.example.game.GameUtils
import com.example.game.SusMissionController
import com.example.model.AccessState
import com.example.model.ConfirmationMode
import com.example.model.GameThemeId
import com.example.model.MissionStatus
import com.example.model.PlayerMission
import com.example.model.PlayerStatus
import com.example.model.PlayerSummary
import com.example.model.ReactionEmoji
import com.example.model.RevealedMissionItem
import com.example.model.RevealedPlayerResult
import com.example.model.RoomPhase
import com.example.model.TimerOption
import com.example.protocol.ChunkCodec
import com.example.protocol.ChunkReassembler
import com.example.protocol.MessageType
import com.example.protocol.ProtocolEnvelope
import com.example.protocol.ProtocolJson
import com.example.transport.DiscoveredRoom
import com.example.transport.GattUuids
import com.example.transport.LoopbackBus
import com.example.transport.LoopbackTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SusMissionTests {

    @Test
    fun `scoring and cumulative slot timers calculate correctly`() {
        assertEquals(1, GameUtils.missionPoints(TimerOption.OFF))
        assertEquals(2, GameUtils.missionPoints(TimerOption.DEMO_30S))
        assertEquals(2, GameUtils.missionPoints(TimerOption.TWO_MIN))
        assertEquals(2, GameUtils.missionPoints(TimerOption.FIVE_MIN))

        val startMs = 1_000_000L
        assertEquals(null, GameUtils.cumulativeDeadlineHostMs(startMs, 1, TimerOption.OFF))
        assertEquals(startMs + 120_000L, GameUtils.cumulativeDeadlineHostMs(startMs, 1, TimerOption.TWO_MIN))
        assertEquals(startMs + 240_000L, GameUtils.cumulativeDeadlineHostMs(startMs, 2, TimerOption.TWO_MIN))
        assertEquals(startMs + 360_000L, GameUtils.cumulativeDeadlineHostMs(startMs, 3, TimerOption.TWO_MIN))
    }

    @Test
    fun `shuffle preserves each slot deadline and disables below two pending`() {
        val missions = listOf(
            PlayerMission("m1", 1, "Mission A", "t1", "Alex", MissionStatus.PENDING, deadlineHostMs = 10_000L),
            PlayerMission("m2", 2, "Mission B", "t2", "Maya", MissionStatus.PENDING, deadlineHostMs = 20_000L),
            PlayerMission("m3", 3, "Mission C", "t3", "Sam", MissionStatus.COMPLETED, deadlineHostMs = 30_000L)
        )

        val shuffled = GameUtils.shufflePendingMissionsPreservingDeadlines(missions)
        assertEquals(1, shuffled[0].slot)
        assertEquals(10_000L, shuffled[0].deadlineHostMs)
        assertEquals(2, shuffled[1].slot)
        assertEquals(20_000L, shuffled[1].deadlineHostMs)
        assertEquals(3, shuffled[2].slot)
        assertEquals("Mission C", shuffled[2].text)
        assertNotEquals(missions.take(2).map { it.text }, shuffled.take(2).map { it.text })

        // With only 1 pending left, shuffle is a no-op
        val onePending = listOf(
            shuffled[0].copy(status = MissionStatus.FAILED),
            shuffled[1],
            shuffled[2]
        )
        assertEquals(onePending, GameUtils.shufflePendingMissionsPreservingDeadlines(onePending))
    }

    @Test
    fun `leaderboard ranking, last-place-first reveal, and awards work`() {
        val p1 = PlayerSummary("1", "Alex", "k1", PlayerStatus.APPROVED, points = 6, completions = 3, fails = 0, reactionsReceived = 1)
        val p2 = PlayerSummary("2", "Maya", "k2", PlayerStatus.APPROVED, points = 4, completions = 2, fails = 1, reactionsReceived = 5)
        val p3 = PlayerSummary("3", "Sam", "k3", PlayerStatus.APPROVED, points = 2, completions = 1, fails = 2, reactionsReceived = 0)

        val ranked = GameUtils.sortedLeaderboard(listOf(p3, p1, p2))
        assertEquals(listOf("Alex", "Maya", "Sam"), ranked.map { it.name })

        val revealOrder = GameUtils.revealOrderLastPlaceFirst(listOf(p1, p2, p3))
        assertEquals(listOf("Sam", "Maya", "Alex"), revealOrder.map { it.name })

        val revealed = listOf(
            RevealedPlayerResult("1", "Alex", 6, 3, 0, 1, listOf(RevealedMissionItem(1, "M1", "Sam", MissionStatus.COMPLETED, 25_000L))),
            RevealedPlayerResult("2", "Maya", 4, 2, 1, 5, listOf(RevealedMissionItem(1, "M2", "Alex", MissionStatus.COMPLETED, 9_000L)))
        )
        val awards = GameUtils.computeAwards(listOf(p1, p2, p3), revealed)
        assertEquals("Alex", awards.first { it.title == "Smoothest operator" }.playerName)
        assertEquals("Maya", awards.first { it.title == "Fastest operator" }.playerName)
        assertEquals("Sam", awards.first { it.title == "Most roasted" }.playerName)
        assertEquals("Maya", awards.first { it.title == "Crowd favourite" }.playerName)
    }

    @Test
    fun `chunking and reassembly handles small BLE MTU 23 and large envelopes`() {
        val largePayload = "A".repeat(480)
        val envelope = ProtocolEnvelope(
            type = MessageType.SNAPSHOT,
            seq = 99L,
            senderId = "host_1",
            payload = largePayload
        )
        val rawBytes = ProtocolJson.encodeEnvelope(envelope)
        val frames = ChunkCodec.chunkMessage(rawBytes, mtu = ChunkCodec.DEFAULT_BLE_MTU)
        assertTrue("Expected > 20 chunks for 23-byte MTU", frames.size > 20)

        val reassembler = ChunkReassembler()
        var output: ByteArray? = null
        // Feed frames in reverse order to verify out-of-order reassembly
        for (frame in frames.reversed()) {
            val (assembled, ack) = reassembler.accept("peer_1", frame)
            assertNotNull(ack)
            if (assembled != null) {
                output = assembled
            }
        }

        assertNotNull(output)
        val decoded = ProtocolJson.decodeEnvelope(output!!)
        assertEquals(envelope, decoded)
    }

    @Test
    fun `crypto sealed box encrypts for target and rejects wrong private key`() {
        val targetKeys = CryptoBox.generateKeyPair()
        val hostKeys = CryptoBox.generateKeyPair()
        val secretText = "Get Alex to say pineapple out loud."

        val sealed = CryptoBox.sealString(secretText, targetKeys.publicKeyBase64)
        assertFalse(sealed.contains("pineapple"))

        val opened = CryptoBox.openString(sealed, targetKeys)
        assertEquals(secretText, opened)

        assertThrows(Exception::class.java) {
            CryptoBox.openString(sealed, hostKeys)
        }
    }

    @Test
    fun `access approval state machine enforces unanimous allow, single deny, and relock`() {
        val machine = AccessApprovalStateMachine()
        assertEquals(AccessState.LOCKED, machine.state)

        // Request with 2 guests
        assertEquals(
            AccessState.REQUESTING,
            machine.requestAccess("req_1", setOf("g1", "g2"))
        )
        assertEquals(AccessState.REQUESTING, machine.recordVote("req_1", "g1", "Alex", true))
        assertEquals(AccessState.UNLOCKED, machine.recordVote("req_1", "g2", "Maya", true))

        // Leaving re-locks immediately
        assertEquals(AccessState.LOCKED, machine.leaveGameRoom())

        // Single deny blocks and records who denied
        machine.requestAccess("req_2", setOf("g1", "g2"))
        assertEquals(AccessState.DENIED, machine.recordVote("req_2", "g2", "Maya", false))
        assertEquals("Maya", machine.deniedByName)
    }

    @Test
    fun `full loopback multiplayer session from join to encrypted claim to reveal`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val bus = LoopbackBus(mtu = 23, simulatedLatencyMs = 0L)

        val hostTransport = LoopbackTransport("host_ep", bus, isHostRole = true)
        val guestTransport = LoopbackTransport("guest_ep", bus, isHostRole = false)

        val host = SusMissionController(context = null, scope = scope)
        val guest = SusMissionController(context = null, scope = scope)

        host.updateSetupConfig(
            themeId = GameThemeId.OFFICE,
            timerOption = TimerOption.TWO_MIN,
            confirmationMode = ConfirmationMode.TARGET_CONFIRMS
        )
        host.startHostingRoom("Jordan", demoMode = false, customTransport = hostTransport)
        runCurrent()

        val roomCode = host.state.value.roomCode
        val room = DiscoveredRoom(
            roomCode = roomCode,
            serviceUuid = GattUuids.SERVICE_UUID.toString(),
            deviceAddress = "LOOPBACK-HOST-$roomCode",
            advertisedName = GattUuids.advertisedLocalName(roomCode),
            rssi = -40
        )

        guest.startScanningForRooms(roomCode, customTransport = guestTransport)
        guest.joinRoom(room, "Alex")
        runCurrent()

        // Host sees join request and approves
        assertEquals(1, host.state.value.pendingJoinRequests.size)
        val guestReqId = host.state.value.pendingJoinRequests.first().id
        host.approveJoinRequest(guestReqId)
        runCurrent()

        assertEquals(2, host.state.value.players.size)
        assertEquals(2, guest.state.value.players.size)

        // Start game
        host.startGame()
        runCurrent()
        assertEquals(AppRoute.DASHBOARD, host.state.value.route)
        assertEquals(AppRoute.DASHBOARD, guest.state.value.route)
        assertEquals(3, host.state.value.localMissions.size)
        assertEquals(3, guest.state.value.localMissions.size)

        // Guest completes mission 1 -> sends encrypted CLAIM to Host (the only other player)
        guest.completeActiveMission()
        runCurrent()
        assertEquals(MissionStatus.AWAITING_CONFIRMATION, guest.state.value.localMissions.first().status)
        assertEquals(1, host.state.value.pendingClaims.size)

        // Host confirms claim
        host.answerIncomingClaim(host.state.value.pendingClaims.first(), approved = true)
        runCurrent()
        assertEquals(MissionStatus.COMPLETED, guest.state.value.localMissions.first().status)
        assertEquals(2, host.state.value.players.first { it.id == guest.state.value.localPlayerId }.points)

        // Host requests Game Room access -> Guest allows -> Host unlocks
        host.requestOpenGameRoom()
        runCurrent()
        assertNotNull(guest.state.value.incomingAccessRequest)
        guest.answerAccessRequest(allow = true)
        runCurrent()
        assertEquals(AccessState.UNLOCKED, host.state.value.accessState)
        assertEquals(AppRoute.GAME_ROOM, host.state.value.route)

        // End game & upload results
        host.endGame()
        runCurrent()
        assertEquals(RoomPhase.REVEAL, host.state.value.phase)
        assertEquals(RoomPhase.REVEAL, guest.state.value.phase)

        host.cleanupSession()
        guest.cleanupSession()
    }
}
