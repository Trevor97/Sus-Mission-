package com.example.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import com.example.protocol.ChunkCodec
import com.example.protocol.ChunkReassembler
import com.example.protocol.ProtocolEnvelope
import com.example.protocol.ProtocolJson
import com.example.transport.DiscoveredRoom
import com.example.transport.GattUuids
import com.example.transport.Transport
import com.example.transport.TransportEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@SuppressLint("MissingPermission")
class BleTransport(
    private val context: Context,
    override val isHostRole: Boolean
) : Transport {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _events = MutableSharedFlow<TransportEvent>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val events: Flow<TransportEvent> = _events.asSharedFlow()

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val reassembler = ChunkReassembler()
    private val writeMutex = Mutex()
    private val notifyMutex = Mutex()

    // Host state
    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var broadcastChar: BluetoothGattCharacteristic? = null
    private var directChar: BluetoothGattCharacteristic? = null
    private val connectedDevices = ConcurrentHashMap<String, BluetoothDevice>()
    private val deviceMtus = ConcurrentHashMap<String, Int>()
    private val playerToDeviceAddr = ConcurrentHashMap<String, String>()
    private var notifyPending: CompletableDeferred<Boolean>? = null
    private var currentAdvertiseCallback: AdvertiseCallback? = null

    // Guest state
    private var scanner: BluetoothLeScanner? = null
    private var currentScanCallback: ScanCallback? = null
    private var clientGatt: BluetoothGatt? = null
    private var guestControlChar: BluetoothGattCharacteristic? = null
    private var guestMtu: Int = ChunkCodec.DEFAULT_BLE_MTU
    private var writePending: CompletableDeferred<Boolean>? = null
    private var targetRoomCache: DiscoveredRoom? = null
    private var guestAutoReconnect = false

    override suspend fun startHost(roomCode: String, serviceUuid: String) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _events.tryEmit(TransportEvent.Error("Bluetooth is turned off. Enable Bluetooth or use Demo Mode."))
            return
        }
        val leAdvertiser = adapter.bluetoothLeAdvertiser
        if (leAdvertiser == null) {
            _events.tryEmit(TransportEvent.Error("This device does not support BLE advertising. Try Demo Mode!"))
            return
        }
        advertiser = leAdvertiser

        try {
            val server = bluetoothManager?.openGattServer(context, hostServerCallback)
            if (server == null) {
                _events.tryEmit(TransportEvent.Error("Unable to start BLE GATT Server."))
                return
            }
            gattServer = server

            val service = BluetoothGattService(
                UUID.fromString(serviceUuid),
                BluetoothGattService.SERVICE_TYPE_PRIMARY
            )

            val control = BluetoothGattCharacteristic(
                GattUuids.CHAR_CONTROL,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE
            )
            val broadcast = BluetoothGattCharacteristic(
                GattUuids.CHAR_BROADCAST,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ
            ).apply {
                addDescriptor(
                    BluetoothGattDescriptor(
                        GattUuids.CCCD_UUID,
                        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                    )
                )
            }
            val direct = BluetoothGattCharacteristic(
                GattUuids.CHAR_DIRECT,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ
            ).apply {
                addDescriptor(
                    BluetoothGattDescriptor(
                        GattUuids.CCCD_UUID,
                        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                    )
                )
            }

            broadcastChar = broadcast
            directChar = direct
            service.addCharacteristic(control)
            service.addCharacteristic(broadcast)
            service.addCharacteristic(direct)
            server.addService(service)

            val advName = GattUuids.advertisedLocalName(roomCode)
            runCatching { adapter.name = advName }

            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setConnectable(true)
                .setTimeout(0)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .build()

            val advData = AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(UUID.fromString(serviceUuid)))
                .build()

            val scanResponse = AdvertiseData.Builder()
                .setIncludeDeviceName(true)
                .build()

            val callback = object : AdvertiseCallback() {
                override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                    BleHostForegroundService.start(context, roomCode)
                    _events.tryEmit(TransportEvent.HostStarted(roomCode))
                }

                override fun onStartFailure(errorCode: Int) {
                    _events.tryEmit(TransportEvent.Error("BLE Advertising failed (code $errorCode)."))
                }
            }
            currentAdvertiseCallback = callback
            leAdvertiser.startAdvertising(settings, advData, scanResponse, callback)
        } catch (se: SecurityException) {
            _events.tryEmit(TransportEvent.Error("Missing Bluetooth permissions for hosting."))
        }
    }

    override suspend fun stopHost() {
        runCatching {
            currentAdvertiseCallback?.let { advertiser?.stopAdvertising(it) }
            gattServer?.close()
            BleHostForegroundService.stop(context)
        }
        gattServer = null
        connectedDevices.clear()
    }

    override suspend fun startScan(targetRoomCode: String?, targetServiceUuid: String?) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _events.tryEmit(TransportEvent.Error("Bluetooth is off. Turn on Bluetooth to scan for rooms."))
            return
        }
        val leScanner = adapter.bluetoothLeScanner
        if (leScanner == null) {
            _events.tryEmit(TransportEvent.Error("BLE Scanner unavailable on this device."))
            return
        }
        scanner = leScanner

        val filters = buildList {
            if (!targetServiceUuid.isNullOrBlank()) {
                add(ScanFilter.Builder().setServiceUuid(ParcelUuid(UUID.fromString(targetServiceUuid))).build())
            } else {
                add(ScanFilter.Builder().setServiceUuid(ParcelUuid(GattUuids.SERVICE_UUID)).build())
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val advName = result.scanRecord?.deviceName ?: device.name.orEmpty()
                val extractedCode = if (advName.startsWith("SUS-", ignoreCase = true)) {
                    advName.removePrefix("SUS-").uppercase()
                } else {
                    targetRoomCode?.uppercase() ?: "ROOM"
                }

                if (!targetRoomCode.isNullOrBlank() &&
                    !extractedCode.equals(targetRoomCode, ignoreCase = true)
                ) {
                    return
                }

                val uuid = result.scanRecord?.serviceUuids?.firstOrNull()?.uuid?.toString()
                    ?: targetServiceUuid
                    ?: GattUuids.SERVICE_UUID.toString()

                _events.tryEmit(
                    TransportEvent.RoomDiscovered(
                        DiscoveredRoom(
                            roomCode = extractedCode,
                            serviceUuid = uuid,
                            deviceAddress = device.address,
                            advertisedName = advName.ifBlank { "Sus Room" },
                            rssi = result.rssi
                        )
                    )
                )
            }

            override fun onScanFailed(errorCode: Int) {
                _events.tryEmit(TransportEvent.Error("BLE scan failed (code $errorCode)."))
            }
        }
        currentScanCallback = callback
        try {
            leScanner.startScan(filters, settings, callback)
        } catch (se: SecurityException) {
            _events.tryEmit(TransportEvent.Error("Missing Bluetooth scan permission."))
        }
    }

    override suspend fun stopScan() {
        runCatching {
            currentScanCallback?.let { scanner?.stopScan(it) }
        }
        currentScanCallback = null
    }

    override suspend fun connectToRoom(room: DiscoveredRoom) {
        stopScan()
        targetRoomCache = room
        guestAutoReconnect = true
        val adapter = bluetoothAdapter ?: return
        try {
            val device = adapter.getRemoteDevice(room.deviceAddress)
            clientGatt?.close()
            clientGatt = device.connectGatt(context, false, guestGattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            _events.tryEmit(TransportEvent.Error("Unable to connect to host: ${e.message}"))
        }
    }

    override suspend fun disconnectGuest() {
        guestAutoReconnect = false
        runCatching {
            clientGatt?.disconnect()
            clientGatt?.close()
        }
        clientGatt = null
        guestControlChar = null
    }

    override suspend fun sendToHost(envelope: ProtocolEnvelope) {
        val gatt = clientGatt ?: return
        val control = guestControlChar ?: return
        val bytes = ProtocolJson.encodeEnvelope(envelope)
        val frames = ChunkCodec.chunkMessage(bytes, guestMtu)

        writeMutex.withLock {
            for (frame in frames) {
                var delivered = false
                for (attempt in 0 until 3) {
                    val deferred = CompletableDeferred<Boolean>()
                    writePending = deferred
                    val started = writeCharacteristicCompat(gatt, control, frame)
                    if (!started) {
                        delay(40)
                        continue
                    }
                    val ok = withTimeoutOrNull(1500) { deferred.await() } ?: false
                    if (ok) {
                        delivered = true
                        break
                    }
                    delay(50)
                }
                if (!delivered) {
                    _events.tryEmit(TransportEvent.OutOfRangeChanged(true))
                    break
                }
            }
        }
    }

    override suspend fun sendDirect(peerId: String, envelope: ProtocolEnvelope) {
        val addr = playerToDeviceAddr[peerId] ?: peerId
        val device = connectedDevices[addr] ?: return
        val char = directChar ?: return
        sendNotificationToDevice(device, char, envelope)
    }

    override suspend fun broadcast(envelope: ProtocolEnvelope) {
        val char = broadcastChar ?: return
        for (device in connectedDevices.values) {
            sendNotificationToDevice(device, char, envelope)
        }
    }

    private suspend fun sendNotificationToDevice(
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic,
        envelope: ProtocolEnvelope
    ) {
        val server = gattServer ?: return
        val mtu = deviceMtus[device.address] ?: ChunkCodec.DEFAULT_BLE_MTU
        val frames = ChunkCodec.chunkMessage(ProtocolJson.encodeEnvelope(envelope), mtu)
        notifyMutex.withLock {
            for (frame in frames) {
                val deferred = CompletableDeferred<Boolean>()
                notifyPending = deferred
                val started = notifyCharacteristicCompat(server, device, characteristic, frame)
                if (started) {
                    withTimeoutOrNull(1200) { deferred.await() }
                }
            }
        }
    }

    override fun bindPeerId(transportPeerId: String, playerId: String) {
        playerToDeviceAddr[playerId] = transportPeerId
    }

    override fun close() {
        scope.launch {
            if (isHostRole) stopHost() else disconnectGuest()
        }
        scope.cancel()
    }

    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                value,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ) == BluetoothGatt.GATT_SUCCESS
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            characteristic.value = value
            gatt.writeCharacteristic(characteristic)
        }
    }

    @Suppress("DEPRECATION")
    private fun notifyCharacteristicCompat(
        server: BluetoothGattServer,
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            server.notifyCharacteristicChanged(device, characteristic, false, value) == BluetoothGatt.GATT_SUCCESS
        } else {
            characteristic.value = value
            server.notifyCharacteristicChanged(device, characteristic, false)
        }
    }

    private val hostServerCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedDevices[device.address] = device
                deviceMtus.putIfAbsent(device.address, ChunkCodec.DEFAULT_BLE_MTU)
                _events.tryEmit(TransportEvent.PeerConnected(device.address))
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectedDevices.remove(device.address)
                _events.tryEmit(TransportEvent.PeerDisconnected(device.address))
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            deviceMtus[device.address] = mtu
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            }
            if (value == null) return
            val (fullBytes, _) = reassembler.accept(device.address, value)
            if (fullBytes != null) {
                val env = ProtocolJson.decodeEnvelope(fullBytes) ?: return
                _events.tryEmit(TransportEvent.MessageReceived(device.address, env))
            }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            notifyPending?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }
    }

    private val guestGattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                _events.tryEmit(TransportEvent.OutOfRangeChanged(false))
                gatt.requestMtu(ChunkCodec.TARGET_BLE_MTU)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                _events.tryEmit(TransportEvent.DisconnectedFromHost)
                if (guestAutoReconnect) {
                    scope.launch {
                        delay(1500)
                        targetRoomCache?.let { connectToRoom(it) }
                    }
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            guestMtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu else ChunkCodec.DEFAULT_BLE_MTU
            gatt.discoverServices()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val serviceUuid = targetRoomCache?.serviceUuid?.let(UUID::fromString) ?: GattUuids.SERVICE_UUID
            val service = gatt.getService(serviceUuid) ?: return
            guestControlChar = service.getCharacteristic(GattUuids.CHAR_CONTROL)
            val broadcast = service.getCharacteristic(GattUuids.CHAR_BROADCAST)
            val direct = service.getCharacteristic(GattUuids.CHAR_DIRECT)

            scope.launch {
                enableNotifications(gatt, broadcast)
                delay(120)
                enableNotifications(gatt, direct)
                _events.tryEmit(TransportEvent.ConnectedToHost)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            writePending?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            handleNotificationBytes(characteristic.value ?: return)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleNotificationBytes(value)
        }
    }

    @Suppress("DEPRECATION")
    private fun enableNotifications(gatt: BluetoothGatt, char: BluetoothGattCharacteristic?) {
        if (char == null) return
        gatt.setCharacteristicNotification(char, true)
        val descriptor = char.getDescriptor(GattUuids.CCCD_UUID) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun handleNotificationBytes(bytes: ByteArray) {
        val (fullBytes, _) = reassembler.accept("HOST", bytes)
        if (fullBytes != null) {
            val env = ProtocolJson.decodeEnvelope(fullBytes) ?: return
            _events.tryEmit(TransportEvent.MessageReceived("HOST", env))
        }
    }
}
