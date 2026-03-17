package com.xywz.nebulalock

import java.nio.ByteBuffer

object NfcProtocol {

    // AID (Application ID)
    val AID = byteArrayOf(
        0xF0.toByte(), 0x39.toByte(), 0x41.toByte(), 0x48.toByte(),
        0x14.toByte(), 0x81.toByte(), 0x00.toByte()
    )

    // APDU 指令字节
    const val CLA = 0x00.toByte()
    const val INS_SELECT = 0xA4.toByte()
    const val INS_HANDSHAKE = 0x01.toByte()
    const val INS_DATA_CHUNK = 0x02.toByte()
    const val INS_VERIFY = 0x03.toByte()
    const val INS_STATUS = 0x04.toByte()
    const val INS_BULK_CHUNK = 0x05.toByte()      // 新增：批量请求分片
    const val INS_RETRY = 0x06.toByte()           // 新增：重传缺失分片

    // 响应状态码
    val SW_SUCCESS = byteArrayOf(0x90.toByte(), 0x00.toByte())
    val SW_FILE_NOT_FOUND = byteArrayOf(0x6A.toByte(), 0x82.toByte())
    val SW_WRONG_LENGTH = byteArrayOf(0x67.toByte(), 0x00.toByte())
    val SW_CLA_NOT_SUPPORTED = byteArrayOf(0x6E.toByte(), 0x00.toByte())
    val SW_INS_NOT_SUPPORTED = byteArrayOf(0x6D.toByte(), 0x00.toByte())
    val SW_ERROR = byteArrayOf(0x64.toByte(), 0x00.toByte())

    // 每片最大数据大小
    const val CHUNK_SIZE = 240
    // 批量请求最大返回数据长度（保守设为 1024 字节，可容纳最多 4 个分片）
    const val MAX_BULK_RESPONSE_SIZE = 1024

    // 创建 APDU 命令
    fun createApdu(ins: Byte, p1: Byte = 0, p2: Byte = 0, data: ByteArray? = null): ByteArray {
        val header = byteArrayOf(CLA, ins, p1, p2)
        return if (data != null && data.isNotEmpty()) {
            val lc = byteArrayOf(data.size.toByte())
            val le = byteArrayOf(0x00.toByte())
            header + lc + data + le
        } else {
            header + byteArrayOf(0x00.toByte())
        }
    }

    // 解析响应
    fun parseResponse(response: ByteArray): Pair<ByteArray?, ByteArray> {
        if (response.size < 2) return null to SW_ERROR
        val data = if (response.size > 2) response.copyOfRange(0, response.size - 2) else null
        val sw = response.copyOfRange(response.size - 2, response.size)
        return data to sw
    }

    // 计算校验和
    fun calculateChecksum(data: ByteArray): ByteArray {
        var sum = 0L
        for (b in data) sum += b.toLong() and 0xFF
        return byteArrayOf(
            ((sum shr 24) and 0xFF).toByte(),
            ((sum shr 16) and 0xFF).toByte(),
            ((sum shr 8) and 0xFF).toByte(),
            (sum and 0xFF).toByte()
        )
    }

    // ========== 能力信息（新增） ==========
    data class Capability(
        val maxResponseSize: Int,        // 发送方最大响应长度（字节）
        val supportsExtended: Boolean     // 是否支持扩展 APDU（预留）
    ) {
        fun toBytes(): ByteArray {
            val buffer = ByteBuffer.allocate(4 + 1)
            buffer.putInt(maxResponseSize)
            buffer.put(if (supportsExtended) 1.toByte() else 0.toByte())
            return buffer.array()
        }

        companion object {
            fun fromBytes(data: ByteArray): Capability? {
                if (data.size < 5) return null
                val buffer = ByteBuffer.wrap(data)
                val maxResp = buffer.int
                val extended = buffer.get() != 0.toByte()
                return Capability(maxResp, extended)
            }
        }
    }

    // ========== 握手包（扩展能力字段） ==========
    data class HandshakePacket(
        val sessionId: ByteArray,
        val totalChunks: Int,
        val totalSize: Int,
        val fileName: String,
        val checksum: ByteArray,
        val capability: Capability? = null  // 新增能力字段（可选）
    ) {
        fun toBytes(): ByteArray {
            val nameBytes = fileName.toByteArray(Charsets.UTF_8)
            // 基本部分：sessionId(16) + totalChunks(4) + totalSize(4) + nameLen(1) + nameBytes + checksum(4)
            val baseLen = 16 + 4 + 4 + 1 + nameBytes.size + 4
            // 如果有能力信息，再加5字节
            val totalLen = baseLen + (capability?.toBytes()?.size ?: 0)
            val buffer = ByteBuffer.allocate(totalLen)
            buffer.put(sessionId)
            buffer.putInt(totalChunks)
            buffer.putInt(totalSize)
            buffer.put(nameBytes.size.toByte())
            buffer.put(nameBytes)
            buffer.put(checksum)
            capability?.toBytes()?.let { buffer.put(it) }
            return buffer.array()
        }

        companion object {
            fun fromBytes(data: ByteArray): HandshakePacket? = try {
                val buffer = ByteBuffer.wrap(data)
                val sessionId = ByteArray(16).apply { buffer.get(this) }
                val totalChunks = buffer.int
                val totalSize = buffer.int
                val nameLen = buffer.get().toInt() and 0xFF
                val fileNameBytes = ByteArray(nameLen).apply { buffer.get(this) }
                val checksum = ByteArray(4).apply { buffer.get(this) }
                // 剩余字节尝试解析为能力信息
                val capability = if (buffer.remaining() >= 5) {
                    val capBytes = ByteArray(buffer.remaining()).apply { buffer.get(this) }
                    Capability.fromBytes(capBytes)
                } else null
                HandshakePacket(
                    sessionId, totalChunks, totalSize,
                    String(fileNameBytes, Charsets.UTF_8), checksum, capability
                )
            } catch (e: Exception) { null }
        }
    }

    // ========== 数据分片包 ==========
    data class ChunkPacket(
        val sessionId: ByteArray,
        val chunkIndex: Int,
        val data: ByteArray
    ) {
        fun toBytes(): ByteArray {
            val buffer = ByteBuffer.allocate(16 + 4 + data.size)
            buffer.put(sessionId)
            buffer.putInt(chunkIndex)
            buffer.put(data)
            return buffer.array()
        }

        companion object {
            fun fromBytes(bytes: ByteArray): ChunkPacket? = try {
                val buffer = ByteBuffer.wrap(bytes)
                val sessionId = ByteArray(16).apply { buffer.get(this) }
                val chunkIndex = buffer.int
                val data = ByteArray(bytes.size - 20).apply { buffer.get(this) }
                ChunkPacket(sessionId, chunkIndex, data)
            } catch (e: Exception) { null }
        }
    }

    // ========== 最终校验包 ==========
    data class FinalPacket(
        val sessionId: ByteArray,
        val totalChecksum: ByteArray
    ) {
        fun toBytes(): ByteArray {
            val buffer = ByteBuffer.allocate(16 + 4)
            buffer.put(sessionId)
            buffer.put(totalChecksum)
            return buffer.array()
        }

        companion object {
            fun fromBytes(bytes: ByteArray): FinalPacket? = try {
                val buffer = ByteBuffer.wrap(bytes)
                val sessionId = ByteArray(16).apply { buffer.get(this) }
                val checksum = ByteArray(4).apply { buffer.get(this) }
                FinalPacket(sessionId, checksum)
            } catch (e: Exception) { null }
        }
    }

    // ========== 批量请求包（接收方 -> 发送方） ==========
    data class BulkRequest(
        val sessionId: ByteArray,
        val startIndex: Int,
        val count: Int      // 请求的分片数量（最多建议 4）
    ) {
        fun toBytes(): ByteArray {
            val buffer = ByteBuffer.allocate(16 + 4 + 4)
            buffer.put(sessionId)
            buffer.putInt(startIndex)
            buffer.putInt(count)
            return buffer.array()
        }

        companion object {
            fun fromBytes(data: ByteArray): BulkRequest? = try {
                val buffer = ByteBuffer.wrap(data)
                val sessionId = ByteArray(16).apply { buffer.get(this) }
                val startIndex = buffer.int
                val count = buffer.int
                BulkRequest(sessionId, startIndex, count)
            } catch (e: Exception) { null }
        }
    }

    // ========== 批量响应包（发送方返回多个分片） ==========
    data class BulkResponse(
        val sessionId: ByteArray,
        val chunks: List<Pair<Int, ByteArray>>   // 分片索引和数据
    ) {
        fun toBytes(): ByteArray {
            // 格式：sessionId(16) + count(4) + 对每个分片 [index(4) + len(4) + data]
            var totalSize = 16 + 4
            for ((_, data) in chunks) totalSize += 4 + 4 + data.size
            val buffer = ByteBuffer.allocate(totalSize)
            buffer.put(sessionId)
            buffer.putInt(chunks.size)
            for ((index, data) in chunks) {
                buffer.putInt(index)
                buffer.putInt(data.size)
                buffer.put(data)
            }
            return buffer.array()
        }

        companion object {
            fun fromBytes(bytes: ByteArray): BulkResponse? = try {
                val buffer = ByteBuffer.wrap(bytes)
                val sessionId = ByteArray(16).apply { buffer.get(this) }
                val count = buffer.int
                val chunks = mutableListOf<Pair<Int, ByteArray>>()
                repeat(count) {
                    val index = buffer.int
                    val len = buffer.int
                    val data = ByteArray(len).apply { buffer.get(this) }
                    chunks.add(index to data)
                }
                BulkResponse(sessionId, chunks)
            } catch (e: Exception) { null }
        }
    }

    // ========== 重传请求包（缺失分片索引列表） ==========
    data class RetryRequest(
        val sessionId: ByteArray,
        val missingIndices: List<Int>
    ) {
        fun toBytes(): ByteArray {
            val buffer = ByteBuffer.allocate(16 + 2 + missingIndices.size * 2)
            buffer.put(sessionId)
            buffer.putShort(missingIndices.size.toShort())
            missingIndices.forEach { buffer.putShort(it.toShort()) }
            return buffer.array()
        }

        companion object {
            fun fromBytes(bytes: ByteArray): RetryRequest? = try {
                val buffer = ByteBuffer.wrap(bytes)
                val sessionId = ByteArray(16).apply { buffer.get(this) }
                val count = buffer.short.toInt() and 0xFFFF
                val indices = mutableListOf<Int>()
                repeat(count) {
                    indices.add(buffer.short.toInt() and 0xFFFF)
                }
                RetryRequest(sessionId, indices)
            } catch (e: Exception) { null }
        }
    }
}