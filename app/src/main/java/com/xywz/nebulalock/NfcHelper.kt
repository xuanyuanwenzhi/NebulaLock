package com.xywz.nebulalock

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * NFC 传输协议辅助类
 * 握手包格式: [协议版本(1)][会话ID(16)][总片数(2)][总大小(4)][文件名长度(2)][文件名][文件哈希(32)]
 * 数据分包格式: [协议版本(1)][会话ID(16)][片序号(2)][数据]
 * 校验包格式: [协议版本(1)][会话ID(16)][文件哈希(32)]
 */
object NfcHelper {
    const val PROTOCOL_VERSION = 0x01
    const val CHUNK_SIZE = 512 // 每片数据大小（字节）

    // 生成握手 NdefMessage
    fun createHandshakeMessage(
        sessionId: ByteArray,
        totalChunks: Int,
        totalSize: Int,
        fileName: String,
        fileHash: ByteArray
    ): NdefMessage {
        val baos = ByteArrayOutputStream()
        baos.write(PROTOCOL_VERSION) // Int 直接写入
        baos.write(sessionId, 0, sessionId.size)
        baos.write((totalChunks shr 8) and 0xFF)
        baos.write(totalChunks and 0xFF)
        baos.write((totalSize shr 24) and 0xFF)
        baos.write((totalSize shr 16) and 0xFF)
        baos.write((totalSize shr 8) and 0xFF)
        baos.write(totalSize and 0xFF)
        val fileNameBytes = fileName.toByteArray(Charsets.UTF_8)
        baos.write((fileNameBytes.size shr 8) and 0xFF)
        baos.write(fileNameBytes.size and 0xFF)
        baos.write(fileNameBytes, 0, fileNameBytes.size)
        baos.write(fileHash, 0, fileHash.size)
        val payload = baos.toByteArray()
        val record = NdefRecord(NdefRecord.TNF_WELL_KNOWN, NdefRecord.RTD_TEXT, null, payload)
        return NdefMessage(arrayOf(record))
    }

    // 解析握手消息，返回 HandshakeInfo
    fun parseHandshake(message: NdefMessage): HandshakeInfo? {
        val record = message.records[0] ?: return null
        val payload = record.payload
        if (payload.size < 1 + 16 + 2 + 4 + 2) return null
        var index = 0
        val version = payload[index++].toInt() and 0xFF
        if (version != PROTOCOL_VERSION) return null
        val sessionId = payload.sliceArray(index until index + 16)
        index += 16
        val totalChunks = ((payload[index++].toInt() and 0xFF) shl 8) or (payload[index++].toInt() and 0xFF)
        val totalSize = ((payload[index++].toInt() and 0xFF) shl 24) or
                ((payload[index++].toInt() and 0xFF) shl 16) or
                ((payload[index++].toInt() and 0xFF) shl 8) or
                (payload[index++].toInt() and 0xFF)
        val fileNameLen = ((payload[index++].toInt() and 0xFF) shl 8) or (payload[index++].toInt() and 0xFF)
        if (payload.size < index + fileNameLen + 32) return null
        val fileNameBytes = payload.sliceArray(index until index + fileNameLen)
        index += fileNameLen
        val fileHash = payload.sliceArray(index until index + 32)
        return HandshakeInfo(
            sessionId = sessionId,
            totalChunks = totalChunks,
            totalSize = totalSize,
            fileName = String(fileNameBytes, Charsets.UTF_8),
            fileHash = fileHash
        )
    }

    // 生成数据分片 NdefMessage
    fun createDataChunkMessage(sessionId: ByteArray, chunkIndex: Int, data: ByteArray): NdefMessage {
        val baos = ByteArrayOutputStream()
        baos.write(PROTOCOL_VERSION)
        baos.write(sessionId, 0, sessionId.size)
        baos.write((chunkIndex shr 8) and 0xFF)
        baos.write(chunkIndex and 0xFF)
        baos.write(data, 0, data.size)
        val payload = baos.toByteArray()
        val record = NdefRecord(NdefRecord.TNF_WELL_KNOWN, NdefRecord.RTD_TEXT, null, payload)
        return NdefMessage(arrayOf(record))
    }

    // 解析数据分片，返回 ChunkInfo
    fun parseDataChunk(message: NdefMessage): ChunkInfo? {
        val record = message.records[0] ?: return null
        val payload = record.payload
        if (payload.size < 1 + 16 + 2) return null
        var index = 0
        val version = payload[index++].toInt() and 0xFF
        if (version != PROTOCOL_VERSION) return null
        val sessionId = payload.sliceArray(index until index + 16)
        index += 16
        val chunkIndex = ((payload[index++].toInt() and 0xFF) shl 8) or (payload[index++].toInt() and 0xFF)
        val data = payload.sliceArray(index until payload.size)
        return ChunkInfo(sessionId, chunkIndex, data)
    }

    // 生成校验包
    fun createFinalMessage(sessionId: ByteArray, fileHash: ByteArray): NdefMessage {
        val baos = ByteArrayOutputStream()
        baos.write(PROTOCOL_VERSION)
        baos.write(sessionId, 0, sessionId.size)
        baos.write(fileHash, 0, fileHash.size)
        val payload = baos.toByteArray()
        val record = NdefRecord(NdefRecord.TNF_WELL_KNOWN, NdefRecord.RTD_TEXT, null, payload)
        return NdefMessage(arrayOf(record))
    }

    // 解析校验包，返回 FinalInfo
    fun parseFinalMessage(message: NdefMessage): FinalInfo? {
        val record = message.records[0] ?: return null
        val payload = record.payload
        if (payload.size < 1 + 16 + 32) return null
        var index = 0
        val version = payload[index++].toInt() and 0xFF
        if (version != PROTOCOL_VERSION) return null
        val sessionId = payload.sliceArray(index until index + 16)
        index += 16
        val fileHash = payload.sliceArray(index until index + 32)
        return FinalInfo(sessionId, fileHash)
    }

    // 计算文件的 SHA-256 哈希
    fun calculateFileHash(data: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(data)
    }

    data class HandshakeInfo(
        val sessionId: ByteArray,
        val totalChunks: Int,
        val totalSize: Int,
        val fileName: String,
        val fileHash: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as HandshakeInfo
            if (!sessionId.contentEquals(other.sessionId)) return false
            if (totalChunks != other.totalChunks) return false
            if (totalSize != other.totalSize) return false
            if (fileName != other.fileName) return false
            if (!fileHash.contentEquals(other.fileHash)) return false
            return true
        }

        override fun hashCode(): Int {
            var result = sessionId.contentHashCode()
            result = 31 * result + totalChunks
            result = 31 * result + totalSize
            result = 31 * result + fileName.hashCode()
            result = 31 * result + fileHash.contentHashCode()
            return result
        }
    }

    data class ChunkInfo(
        val sessionId: ByteArray,
        val chunkIndex: Int,
        val data: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as ChunkInfo
            if (!sessionId.contentEquals(other.sessionId)) return false
            if (chunkIndex != other.chunkIndex) return false
            if (!data.contentEquals(other.data)) return false
            return true
        }

        override fun hashCode(): Int {
            var result = sessionId.contentHashCode()
            result = 31 * result + chunkIndex
            result = 31 * result + data.contentHashCode()
            return result
        }
    }

    data class FinalInfo(
        val sessionId: ByteArray,
        val fileHash: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as FinalInfo
            if (!sessionId.contentEquals(other.sessionId)) return false
            if (!fileHash.contentEquals(other.fileHash)) return false
            return true
        }

        override fun hashCode(): Int {
            var result = sessionId.contentHashCode()
            result = 31 * result + fileHash.contentHashCode()
            return result
        }
    }
}