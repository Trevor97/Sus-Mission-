package com.example.protocol

import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * BLE GATT Packet Chunking, Reassembly, and ACK/Retry Codec.
 *
 * Frame layout (9-byte header + chunk payload):
 * [0]     frameType: 0x01 = DATA, 0x02 = ACK
 * [1..4]  messageId (Int32)
 * [5..6]  chunkIndex (UInt16)
 * [7..8]  totalChunks (UInt16)
 * [9..]   payload slice (UTF-8 JSON bytes of ProtocolEnvelope)
 */
object ChunkCodec {
    const val FRAME_DATA: Byte = 0x01
    const val FRAME_ACK: Byte = 0x02
    const val HEADER_SIZE = 9
    const val DEFAULT_BLE_MTU = 23
    const val TARGET_BLE_MTU = 517

    private val messageIdCounter = AtomicInteger(1)

    fun maxChunkPayloadSize(mtu: Int): Int {
        val attPayload = (mtu - 3).coerceAtLeast(20)
        return (attPayload - HEADER_SIZE).coerceAtLeast(11)
    }

    fun chunkMessage(
        data: ByteArray,
        mtu: Int,
        messageId: Int = messageIdCounter.getAndIncrement()
    ): List<ByteArray> {
        val chunkSize = maxChunkPayloadSize(mtu)
        val totalChunks = ((data.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
        val frames = ArrayList<ByteArray>(totalChunks)
        for (index in 0 until totalChunks) {
            val start = index * chunkSize
            val end = minOf(start + chunkSize, data.size)
            val sliceLen = end - start
            val buffer = ByteBuffer.allocate(HEADER_SIZE + sliceLen)
            buffer.put(FRAME_DATA)
            buffer.putInt(messageId)
            buffer.putShort(index.toShort())
            buffer.putShort(totalChunks.toShort())
            buffer.put(data, start, sliceLen)
            frames.add(buffer.array())
        }
        return frames
    }

    fun buildAck(messageId: Int, chunkIndex: Int): ByteArray {
        val buffer = ByteBuffer.allocate(HEADER_SIZE)
        buffer.put(FRAME_ACK)
        buffer.putInt(messageId)
        buffer.putShort(chunkIndex.toShort())
        buffer.putShort(0)
        return buffer.array()
    }

    sealed class DecodedFrame {
        data class DataChunk(
            val messageId: Int,
            val chunkIndex: Int,
            val totalChunks: Int,
            val payload: ByteArray
        ) : DecodedFrame()

        data class Ack(
            val messageId: Int,
            val chunkIndex: Int
        ) : DecodedFrame()
    }

    fun decodeFrame(frame: ByteArray): DecodedFrame? {
        if (frame.size < HEADER_SIZE) return null
        val buffer = ByteBuffer.wrap(frame)
        val frameType = buffer.get()
        val messageId = buffer.int
        val chunkIndex = buffer.short.toInt() and 0xFFFF
        val totalChunks = buffer.short.toInt() and 0xFFFF
        return when (frameType) {
            FRAME_DATA -> {
                val payload = ByteArray(frame.size - HEADER_SIZE)
                buffer.get(payload)
                DecodedFrame.DataChunk(messageId, chunkIndex, totalChunks, payload)
            }
            FRAME_ACK -> DecodedFrame.Ack(messageId, chunkIndex)
            else -> null
        }
    }
}

/**
 * Reassembles multi-chunk BLE frames per sender key until all chunks arrive.
 */
class ChunkReassembler {
    private data class AssemblyKey(val senderKey: String, val messageId: Int)
    private data class AssemblyBucket(
        val totalChunks: Int,
        val chunks: Array<ByteArray?>,
        val createdAtMs: Long = System.currentTimeMillis()
    )

    private val buckets = ConcurrentHashMap<AssemblyKey, AssemblyBucket>()

    fun accept(senderKey: String, frame: ByteArray): Pair<ByteArray?, ByteArray?> {
        val decoded = ChunkCodec.decodeFrame(frame) ?: return null to null
        return when (decoded) {
            is ChunkCodec.DecodedFrame.Ack -> null to null
            is ChunkCodec.DecodedFrame.DataChunk -> {
                val ack = ChunkCodec.buildAck(decoded.messageId, decoded.chunkIndex)
                if (decoded.totalChunks <= 0 || decoded.chunkIndex >= decoded.totalChunks) {
                    return null to ack
                }
                if (decoded.totalChunks == 1) {
                    return decoded.payload to ack
                }
                val key = AssemblyKey(senderKey, decoded.messageId)
                val bucket = buckets.computeIfAbsent(key) {
                    AssemblyBucket(decoded.totalChunks, arrayOfNulls(decoded.totalChunks))
                }
                synchronized(bucket) {
                    if (decoded.totalChunks != bucket.totalChunks) {
                        buckets.remove(key)
                        return null to ack
                    }
                    bucket.chunks[decoded.chunkIndex] = decoded.payload
                    if (bucket.chunks.all { it != null }) {
                        buckets.remove(key)
                        val totalSize = bucket.chunks.sumOf { it!!.size }
                        val full = ByteArray(totalSize)
                        var offset = 0
                        for (part in bucket.chunks) {
                            System.arraycopy(part!!, 0, full, offset, part.size)
                            offset += part.size
                        }
                        full to ack
                    } else {
                        null to ack
                    }
                }
            }
        }
    }

    fun pruneStale(maxAgeMs: Long = 15_000L) {
        val now = System.currentTimeMillis()
        buckets.entries.removeIf { now - it.value.createdAtMs > maxAgeMs }
    }
}
