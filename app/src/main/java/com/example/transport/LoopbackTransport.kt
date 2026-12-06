package com.example.transport

import com.example.protocol.ChunkCodec
import com.example.protocol.ChunkReassembler
import com.example.protocol.ProtocolEnvelope
import com.example.protocol.ProtocolJson
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory hub-and-spoke bus simulating BLE GATT characteristics (`control`, `broadcast`, `direct`)
 * while running real ChunkCodec MTU splitting, ChunkReassembler, and ACK simulation.
 * Used by both unit tests and Interactive Demo Mode.
 */
class LoopbackBus(
    val mtu: Int = ChunkCodec.TARGET_BLE_MTU,
    val simulatedLatencyMs: Long = 0L
) {
    private var activeRoomCode: String? = null
    private var activeServiceUuid: String? = null
    private var hostEndpoint: LoopbackTransport? = null
    private val guestsByPeerId = ConcurrentHashMap<String, LoopbackTransport>()
    private val playerToTransportPeer = ConcurrentHashMap<String, String>()
    @Volatile
    var hostDropped: Boolean = false

    fun registerHost(roomCode: String, serviceUuid: String, host: LoopbackTransport) {
        activeRoomCode = roomCode
        activeServiceUuid = serviceUuid
        hostEndpoint = host
        hostDropped = false
    }

    fun unregisterHost() {
        hostDropped = true
        hostEndpoint = null
        guestsByPeerId.values.forEach { guest ->
            guest.emitEvent(TransportEvent.DisconnectedFromHost)
        }
    }

    fun currentRoom(): DiscoveredRoom? {
        val code = activeRoomCode ?: return null
        val uuid = activeServiceUuid ?: return null
        if (hostDropped || hostEndpoint == null) return null
        return DiscoveredRoom(
            roomCode = code,
            serviceUuid = uuid,
            deviceAddress = "LOOPBACK-HOST-$code",
            advertisedName = GattUuids.advertisedLocalName(code),
            rssi = -42
        )
    }

    suspend fun connectGuest(guest: LoopbackTransport) {
        if (hostDropped || hostEndpoint == null) {
            guest.emitEvent(TransportEvent.Error("Host room is offline"))
            return
        }
        guestsByPeerId[guest.endpointId] = guest
        if (simulatedLatencyMs > 0) delay(simulatedLatencyMs)
        guest.emitEvent(TransportEvent.ConnectedToHost)
        hostEndpoint?.emitEvent(TransportEvent.PeerConnected(guest.endpointId))
    }

    fun disconnectGuest(guest: LoopbackTransport) {
        guestsByPeerId.remove(guest.endpointId)
        hostEndpoint?.emitEvent(TransportEvent.PeerDisconnected(guest.endpointId))
        guest.emitEvent(TransportEvent.DisconnectedFromHost)
    }

    fun bindPlayerId(transportPeerId: String, playerId: String) {
        playerToTransportPeer[playerId] = transportPeerId
    }

    suspend fun sendControlToHost(fromGuest: LoopbackTransport, envelope: ProtocolEnvelope) {
        val host = hostEndpoint
        if (hostDropped || host == null) {
            fromGuest.emitEvent(TransportEvent.OutOfRangeChanged(true))
            return
        }
        if (simulatedLatencyMs > 0) delay(simulatedLatencyMs)
        val raw = ProtocolJson.encodeEnvelope(envelope)
        val frames = ChunkCodec.chunkMessage(raw, mtu)
        for (frame in frames) {
            host.acceptRawFrame(fromGuest.endpointId, frame)
        }
    }

    suspend fun sendDirectFromHost(targetPeerOrPlayerId: String, envelope: ProtocolEnvelope) {
        if (hostDropped) return
        val resolvedId = playerToTransportPeer[targetPeerOrPlayerId] ?: targetPeerOrPlayerId
        val guest = guestsByPeerId[resolvedId] ?: return
        if (guest.simulatedOutOfRange) return
        if (simulatedLatencyMs > 0) delay(simulatedLatencyMs)
        val raw = ProtocolJson.encodeEnvelope(envelope)
        val frames = ChunkCodec.chunkMessage(raw, mtu)
        for (frame in frames) {
            guest.acceptRawFrame("HOST", frame)
        }
    }

    suspend fun broadcastFromHost(envelope: ProtocolEnvelope) {
        if (hostDropped) return
        if (simulatedLatencyMs > 0) delay(simulatedLatencyMs)
        val raw = ProtocolJson.encodeEnvelope(envelope)
        val frames = ChunkCodec.chunkMessage(raw, mtu)
        guestsByPeerId.values.forEach { guest ->
            if (!guest.simulatedOutOfRange) {
                for (frame in frames) {
                    guest.acceptRawFrame("HOST", frame)
                }
            }
        }
    }

    suspend fun simulateHostDropAndRestore(dropped: Boolean) {
        hostDropped = dropped
        if (dropped) {
            guestsByPeerId.values.forEach { it.emitEvent(TransportEvent.DisconnectedFromHost) }
        } else {
            guestsByPeerId.values.forEach { it.emitEvent(TransportEvent.ConnectedToHost) }
        }
    }
}

class LoopbackTransport(
    val endpointId: String,
    private val bus: LoopbackBus,
    override val isHostRole: Boolean
) : Transport {

    private val _events = MutableSharedFlow<TransportEvent>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val events: Flow<TransportEvent> = _events.asSharedFlow()

    private val reassembler = ChunkReassembler()
    @Volatile
    var simulatedOutOfRange: Boolean = false

    fun emitEvent(event: TransportEvent) {
        _events.tryEmit(event)
    }

    fun acceptRawFrame(fromPeerId: String, frame: ByteArray) {
        val (fullBytes, _) = reassembler.accept(fromPeerId, frame)
        if (fullBytes != null) {
            val envelope = ProtocolJson.decodeEnvelope(fullBytes) ?: return
            emitEvent(TransportEvent.MessageReceived(fromPeerId, envelope))
        }
    }

    fun setOutOfRange(outOfRange: Boolean) {
        simulatedOutOfRange = outOfRange
        emitEvent(TransportEvent.OutOfRangeChanged(outOfRange))
    }

    override suspend fun startHost(roomCode: String, serviceUuid: String) {
        bus.registerHost(roomCode, serviceUuid, this)
        emitEvent(TransportEvent.HostStarted(roomCode))
    }

    override suspend fun stopHost() {
        bus.unregisterHost()
    }

    override suspend fun startScan(targetRoomCode: String?, targetServiceUuid: String?) {
        val room = bus.currentRoom()
        if (room != null) {
            val matchesCode = targetRoomCode == null || room.roomCode.equals(targetRoomCode, ignoreCase = true)
            val matchesUuid = targetServiceUuid == null || room.serviceUuid.equals(targetServiceUuid, ignoreCase = true)
            if (matchesCode && matchesUuid) {
                emitEvent(TransportEvent.RoomDiscovered(room))
            }
        }
    }

    override suspend fun stopScan() = Unit

    override suspend fun connectToRoom(room: DiscoveredRoom) {
        bus.connectGuest(this)
    }

    override suspend fun disconnectGuest() {
        bus.disconnectGuest(this)
    }

    override suspend fun sendToHost(envelope: ProtocolEnvelope) {
        if (!simulatedOutOfRange) {
            bus.sendControlToHost(this, envelope)
        }
    }

    override suspend fun sendDirect(peerId: String, envelope: ProtocolEnvelope) {
        bus.sendDirectFromHost(peerId, envelope)
    }

    override suspend fun broadcast(envelope: ProtocolEnvelope) {
        bus.broadcastFromHost(envelope)
    }

    override fun bindPeerId(transportPeerId: String, playerId: String) {
        bus.bindPlayerId(transportPeerId, playerId)
    }

    override fun close() {
        if (isHostRole) bus.unregisterHost() else bus.disconnectGuest(this)
    }
}
