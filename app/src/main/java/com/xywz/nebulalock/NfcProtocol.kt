package com.xywz.nebulalock

import java.nio.ByteBuffer

/**
 * NFC 传输协议定义
 * 使用 ISO-DEP APDU 协议，适用于 Android 12-15
 */
object NfcProtocol {

    // AID (Application ID) - 自定义 AID，用于选择我们的服务
    val AID = byteArrayOf(
        0xF0.toByte(), 0x39.toByte(), 0x41.toByte(), 0x48.toByte(),
        0x14.toByte(), 0x81.toByte(), 0x00.toByte()
    )

    // APDU 指令字节
    const val CLA = 0x00.toByte()
    const val INS_SELECT = 0xA4.toByte()
    const val INS_HANDSHAKE = 0x01.toByte()      // 握手
    const val INS_DATA_CHUNK = 0x02.toByte()     // 数据分片
    const val INS_VERIFY = 0x03.toByte()         // 校验
    const val INS_STATUS = 0x04.toByte()         // 状态查询
    const val P1 = 0x00.toByte()
    const val P2 = 0x00.toByte()

    // 响应状态码
    val SW_SUCCESS = byteArrayOf(0x90.toByte(), 0x00.toByte())
    val SW_FILE_NOT_FOUND = byteArrayOf(0x6A.toByte(), 0x82.toByte())
    val SW_WRONG_LENGTH = byteArrayOf(0x67.toByte(), 0x00.toByte())
    val SW_CLA_NOT_SUPPORTED = byteArrayOf(0x6E.toByte(), 0x00.toByte())
    val SW_INS_NOT_SUPPORTED = byteArrayOf(0x6D.toByte(), 0x00.toByte())
    val SW_ERROR = byteArrayOf(0x64.toByte(), 0x00.toByte())

    // 每片最大数据大小（NFC 单次传输限制）
    const val CHUNK_SIZE = 240

    /**
     * 创建 APDU 命令
     */
    fun createApdu(ins: Byte, p1: Byte = P1, p2: Byte = P2, data: ByteArray? = null): ByteArray {
        val header = byteArrayOf(CLA, ins, p1, p2)
        return if (data != null && data.isNotEmpty()) {
            val lc = byteArrayOf(data.size.toByte())
            val le = byteArrayOf(0x00.toByte()) // 期望返回最大长度
            header + lc + data + le
        } else {
            header + byteArrayOf(0x00.toByte())
        }
    }

    /**
     * 解析 APDU 响应
     * @return Pair(数据, 状态码)
     */
    fun parseResponse(response: ByteArray): Pair<ByteArray?, ByteArray> {
        if (response.size < 2) return null to SW_ERROR
        val data = if (response.size > 2) response.copyOfRange(0, response.size - 2) else null
        val sw = response.copyOfRange(response.size - 2, response.size)
        return data to sw
    }

    /**
     * 计算校验和（简单求和，可替换为 SHA-256 等）
     */
    fun calculateChecksum(data: ByteArray): ByteArray {
        var sum = 0L
        for (b in data) {
            sum += b.toLong() and 0xFF
        }
        return byteArrayOf(
            ((sum shr 24) and 0xFF).toByte(),
            ((sum shr 16) and 0xFF).toByte(),
            ((sum shr 8) and 0xFF).toByte(),
            (sum and 0xFF).toByte()
        )
    }

    // ========== 握手包 ==========
    data class HandshakePacket(
        val sessionId: ByteArray,      // 16 bytes
        val totalChunks: Int,          // 4 bytes
        val totalSize: Int,            // 4 bytes
        val fileName: String,          // 变长
        val checksum: ByteArray        // 4 bytes
    ) {
        fun toBytes(): ByteArray {
            val nameBytes = fileName.toByteArray(Charsets.UTF_8)
            val buffer = ByteBuffer.allocate(16 + 4 + 4 + 1 + nameBytes.size + 4)
            buffer.put(sessionId)
            buffer.putInt(totalChunks)
            buffer.putInt(totalSize)
            buffer.put(nameBytes.size.toByte())
            buffer.put(nameBytes)
            buffer.put(checksum)
            return buffer.array()
        }

        companion object {
            fun fromBytes(data: ByteArray): HandshakePacket? {
                return try {
                    val buffer = ByteBuffer.wrap(data)
                    val sessionId = ByteArray(16).apply { buffer.get(this) }
                    val totalChunks = buffer.int
                    val totalSize = buffer.int
                    val nameLen = buffer.get().toInt() and 0xFF
                    val fileNameBytes = ByteArray(nameLen).apply { buffer.get(this) }
                    val checksum = ByteArray(4).apply { buffer.get(this) }
                    HandshakePacket(
                        sessionId, totalChunks, totalSize,
                        String(fileNameBytes, Charsets.UTF_8), checksum
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    // ========== 数据分片包 ==========
    data class ChunkPacket(
        val sessionId: ByteArray,      // 16 bytes
        val chunkIndex: Int,           // 4 bytes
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
            fun fromBytes(bytes: ByteArray): ChunkPacket? {
                return try {
                    val buffer = ByteBuffer.wrap(bytes)
                    val sessionId = ByteArray(16).apply { buffer.get(this) }
                    val chunkIndex = buffer.int
                    val data = ByteArray(bytes.size - 20).apply { buffer.get(this) }
                    ChunkPacket(sessionId, chunkIndex, data)
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    // ========== 最终校验包 ==========
    data class FinalPacket(
        val sessionId: ByteArray,      // 16 bytes
        val totalChecksum: ByteArray   // 4 bytes
    ) {
        fun toBytes(): ByteArray {
            val buffer = ByteBuffer.allocate(16 + 4)
            buffer.put(sessionId)
            buffer.put(totalChecksum)
            return buffer.array()
        }

        companion object {
            fun fromBytes(bytes: ByteArray): FinalPacket? {
                return try {
                    val buffer = ByteBuffer.wrap(bytes)
                    val sessionId = ByteArray(16).apply { buffer.get(this) }
                    val checksum = ByteArray(4).apply { buffer.get(this) }
                    FinalPacket(sessionId, checksum)
                } catch (e: Exception) {
                    null
                }
            }
        }
    }
}