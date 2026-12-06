package com.example.transport

import com.example.protocol.ProtocolEnvelope
import kotlinx.coroutines.flow.Flow
import java.util.UUID

object GattUuids {
    val SERVICE_UUID: UUID = UUID.fromString("7a9c0001-5f4b-4c6e-9c8a-2026505a1551")
    val CHAR_CONTROL: UUID = UUID.fromString("7a9c0002-5f4b-4c6e-9c8a-2026505a1551")
    val CHAR_BROADCAST: UUID = UUID.fromString("7a9c0003-5f4b-4c6e-9c8a-2026505a1551")
    val CHAR_DIRECT: UUID = UUID.fromString("7a9c0004-5f4b-4c6e-9c8a-2026505a1551")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    fun advertisedLocalName(roomCode: String): String = "SUS-${roomCode.uppercase()}"
}

data class DiscoveredRoom(
    val roomCode: String,
    val serviceUuid: String,
    val deviceAddress: String,
    val advertisedName: String,
    val rssi: Int,
    val hostPublicKey: String? = null
)

sealed class TransportEvent {
    data class HostStarted(val roomCode: String) : TransportEvent()
    data class PeerConnected(val transportPeerId: String) : TransportEvent()
    data class PeerDisconnected(val transportPeerId: String) : TransportEvent()
    data class RoomDiscovered(val room: DiscoveredRoom) : TransportEvent()
    data object ConnectedToHost : TransportEvent()
    data object DisconnectedFromHost : TransportEvent()
    data class OutOfRangeChanged(val outOfRange: Boolean) : TransportEvent()
    data class MessageReceived(val fromPeerId: String, val envelope: ProtocolEnvelope) : TransportEvent()
    data class Error(val message: String) : TransportEvent()
}

interface Transport {
    val events: Flow<TransportEvent>
    val isHostRole: Boolean

    suspend fun startHost(roomCode: String, serviceUuid: String)
    suspend fun stopHost()

    suspend fun startScan(targetRoomCode: String?, targetServiceUuid: String?)
    suspend fun stopScan()
    suspend fun connectToRoom(room: DiscoveredRoom)
    suspend fun disconnectGuest()

    suspend fun sendToHost(envelope: ProtocolEnvelope)
    suspend fun sendDirect(peerId: String, envelope: ProtocolEnvelope)
    suspend fun broadcast(envelope: ProtocolEnvelope)

    fun bindPeerId(transportPeerId: String, playerId: String)
    fun close()
}
