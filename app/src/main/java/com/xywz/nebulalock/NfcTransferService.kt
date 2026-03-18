package com.xywz.nebulalock

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
// import android.util.Log
import kotlinx.coroutines.*

class NfcTransferService : HostApduService() {

    companion object {
        private const val TAG = "NfcTransferService"

        private var pendingData: ByteArray? = null
        private var pendingFileName: String? = null
        private var currentSessionId: ByteArray? = null
        private var totalChunks: Int = 0
        private val sentChunks = mutableSetOf<Int>()
        private var currentChunkIndex = 0
        private var isTransferring = false

        private var progressCallback: ((Int, Int) -> Unit)? = null
        private var completeCallback: (() -> Unit)? = null

        // 发送方最大响应长度（由 Activity 设置，默认 1024）
        var senderMaxResponseSize = 1024

        fun setTransferData(data: ByteArray, fileName: String, sessionId: ByteArray) {
            // Log.d(TAG, "setTransferData: fileName=$fileName, size=${data.size}, sessionId=${sessionId.joinToString("") { "%02X".format(it) }}")
            pendingData = data
            pendingFileName = fileName
            currentSessionId = sessionId
            totalChunks = (data.size + NfcProtocol.CHUNK_SIZE - 1) / NfcProtocol.CHUNK_SIZE
            currentChunkIndex = 0
            sentChunks.clear()
            isTransferring = true
        }

        fun clearTransferData() {
            // Log.d(TAG, "clearTransferData")
            pendingData = null
            pendingFileName = null
            currentSessionId = null
            isTransferring = false
        }

        fun setCallbacks(onProgress: ((Int, Int) -> Unit)? = null, onComplete: (() -> Unit)? = null) {
            progressCallback = onProgress
            completeCallback = onComplete
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        // Log.d(TAG, "onCreate: HCE 服务创建")
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        // Log.d(TAG, "onDestroy: HCE 服务销毁")
    }

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray {
        // val cmdHex = commandApdu.joinToString("") { "%02X".format(it) }
        // Log.d(TAG, "processCommandApdu: 收到命令 APDU = $cmdHex")

        if (commandApdu.size < 4) {
            // Log.w(TAG, "processCommandApdu: APDU 长度不足，返回 SW_WRONG_LENGTH")
            return NfcProtocol.SW_WRONG_LENGTH
        }

        val cla = commandApdu[0]
        val ins = commandApdu[1]
        val p1 = commandApdu[2]
        val p2 = commandApdu[3]

        if (cla != NfcProtocol.CLA) {
            // Log.w(TAG, "processCommandApdu: CLA 不匹配，期望 ${NfcProtocol.CLA}，实际 $cla")
            return NfcProtocol.SW_CLA_NOT_SUPPORTED
        }

        return when (ins) {
            NfcProtocol.INS_SELECT -> {
                // Log.d(TAG, "处理 SELECT 命令")
                handleSelect(commandApdu)
            }
            NfcProtocol.INS_HANDSHAKE -> {
                // Log.d(TAG, "处理 HANDSHAKE 命令")
                handleHandshake()
            }
            NfcProtocol.INS_DATA_CHUNK -> {
                // Log.d(TAG, "处理 DATA_CHUNK 命令: p1=$p1, p2=$p2")
                handleDataChunk(p1, p2)
            }
            NfcProtocol.INS_BULK_CHUNK -> {
                // Log.d(TAG, "处理 BULK_CHUNK 命令")
                handleBulkChunk(commandApdu)
            }
            NfcProtocol.INS_RETRY -> {
                // Log.d(TAG, "处理 RETRY 命令")
                handleRetry(commandApdu)
            }
            NfcProtocol.INS_VERIFY -> {
                // Log.d(TAG, "处理 VERIFY 命令")
                handleVerify()
            }
            NfcProtocol.INS_STATUS -> {
                // Log.d(TAG, "处理 STATUS 命令")
                handleStatus()
            }
            else -> {
                // Log.w(TAG, "未知指令: $ins")
                NfcProtocol.SW_INS_NOT_SUPPORTED
            }
        }
    }

    private fun handleSelect(commandApdu: ByteArray): ByteArray {
        if (commandApdu.size < 5) {
            // Log.w(TAG, "SELECT: 命令太短")
            return NfcProtocol.SW_WRONG_LENGTH
        }
        val aidLength = commandApdu[4].toInt() and 0xFF
        if (commandApdu.size < 5 + aidLength) {
            // Log.w(TAG, "SELECT: AID 长度超出")
            return NfcProtocol.SW_WRONG_LENGTH
        }
        val aid = commandApdu.copyOfRange(5, 5 + aidLength)
        // val aidHex = aid.joinToString("") { "%02X".format(it) }
        // val expectedAidHex = NfcProtocol.AID.joinToString("") { "%02X".format(it) }
        // Log.d(TAG, "SELECT: 收到 AID = $aidHex, 期望 AID = $expectedAidHex")

        return if (aid.contentEquals(NfcProtocol.AID)) {
            // Log.d(TAG, "SELECT: AID 匹配成功，返回 SW_SUCCESS")
            NfcProtocol.SW_SUCCESS
        } else {
            // Log.w(TAG, "SELECT: AID 不匹配，返回 SW_FILE_NOT_FOUND")
            NfcProtocol.SW_FILE_NOT_FOUND
        }
    }

    private fun handleHandshake(): ByteArray {
        val data = pendingData ?: run {
            // Log.e(TAG, "HANDSHAKE: 无待发送数据")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x01)
        }
        val fileName = pendingFileName ?: run {
            // Log.e(TAG, "HANDSHAKE: 文件名为空")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x02)
        }
        val sessionId = currentSessionId ?: run {
            // Log.e(TAG, "HANDSHAKE: 会话 ID 为空")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x03)
        }

        val checksum = NfcProtocol.calculateChecksum(data)
        // 在握手包中加入发送方能力（最大响应长度）
        val capability = NfcProtocol.Capability(senderMaxResponseSize, supportsExtended = false)
        val handshake = NfcProtocol.HandshakePacket(
            sessionId = sessionId,
            totalChunks = totalChunks,
            totalSize = data.size,
            fileName = fileName,
            checksum = checksum,
            capability = capability
        )
        val response = handshake.toBytes() + NfcProtocol.SW_SUCCESS
        // Log.d(TAG, "HANDSHAKE: 成功，返回长度 ${response.size}，数据=${handshake.toBytes().joinToString("") { "%02X".format(it) }}")
        return response
    }

    private fun handleDataChunk(p1: Byte, p2: Byte): ByteArray {
        val data = pendingData ?: run {
            // Log.e(TAG, "DATA_CHUNK: 无数据")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x01)
        }
        val sessionId = currentSessionId ?: run {
            // Log.e(TAG, "DATA_CHUNK: 会话 ID 为空")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x02)
        }

        val requestedIndex = ((p1.toInt() and 0xFF) shl 8) or (p2.toInt() and 0xFF)
        // Log.d(TAG, "DATA_CHUNK: 请求分片索引 $requestedIndex")

        if (requestedIndex !in 0 until totalChunks) {
            // Log.e(TAG, "DATA_CHUNK: 索引 $requestedIndex 无效，总片数 $totalChunks")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x03)
        }

        val start = requestedIndex * NfcProtocol.CHUNK_SIZE
        val end = minOf(start + NfcProtocol.CHUNK_SIZE, data.size)
        val chunkData = data.copyOfRange(start, end)

        sentChunks.add(requestedIndex)
        currentChunkIndex = (sentChunks.maxOrNull() ?: 0) + 1

        serviceScope.launch(Dispatchers.Main) {
            progressCallback?.invoke(sentChunks.size, totalChunks)
        }

        val chunkPacket = NfcProtocol.ChunkPacket(sessionId, requestedIndex, chunkData)
        val response = chunkPacket.toBytes() + NfcProtocol.SW_SUCCESS
        // Log.d(TAG, "DATA_CHUNK: 返回分片 $requestedIndex，大小 ${chunkData.size} 字节，数据=${chunkPacket.toBytes().joinToString("") { "%02X".format(it) }}")
        return response
    }

    private fun handleBulkChunk(commandApdu: ByteArray): ByteArray {
        val data = pendingData ?: run {
            // Log.e(TAG, "BULK_CHUNK: 无数据")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x01)
        }
        val sessionId = currentSessionId ?: run {
            // Log.e(TAG, "BULK_CHUNK: 会话 ID 为空")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x02)
        }

        // 获取数据长度 Lc (第5个字节)
        val lc = commandApdu[4].toInt() and 0xFF
        // 提取数据部分
        val bulkReq = NfcProtocol.BulkRequest.fromBytes(commandApdu.copyOfRange(5, 5 + lc))
            ?: run {
                // Log.e(TAG, "BULK_CHUNK: 请求解析失败")
                return NfcProtocol.SW_ERROR + byteArrayOf(0x05)
            }

        if (!bulkReq.sessionId.contentEquals(sessionId)) {
            // Log.e(TAG, "BULK_CHUNK: 会话 ID 不匹配")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x06)
        }

        val start = bulkReq.startIndex
        val count = bulkReq.count
        if (start < 0 || start >= totalChunks || count <= 0) {
            // Log.e(TAG, "BULK_CHUNK: 参数无效")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x07)
        }

        // 使用发送方最大响应长度动态计算可返回的分片数
        val maxResponseSize = senderMaxResponseSize
        // 每个分片在响应中的大小：index(4) + len(4) + data.size
        // 加上响应头：sessionId(16) + count(4)
        var currentRespSize = 16 + 4
        val chunks = mutableListOf<Pair<Int, ByteArray>>()
        for (i in 0 until count) {
            val index = start + i
            if (index >= totalChunks) break
            val chunkStart = index * NfcProtocol.CHUNK_SIZE
            val chunkEnd = minOf(chunkStart + NfcProtocol.CHUNK_SIZE, data.size)
            val chunkData = data.copyOfRange(chunkStart, chunkEnd)
            val itemSize = 4 + 4 + chunkData.size
            if (currentRespSize + itemSize > maxResponseSize) {
                // Log.d(TAG, "BULK_CHUNK: 达到发送方响应限制 ${maxResponseSize}B，返回 ${chunks.size} 个分片")
                break
            }
            chunks.add(index to chunkData)
            sentChunks.add(index)
            currentRespSize += itemSize
        }

        currentChunkIndex = (sentChunks.maxOrNull() ?: 0) + 1
        serviceScope.launch(Dispatchers.Main) {
            progressCallback?.invoke(sentChunks.size, totalChunks)
        }

        val bulkResp = NfcProtocol.BulkResponse(sessionId, chunks)
        val response = bulkResp.toBytes() + NfcProtocol.SW_SUCCESS
        // Log.d(TAG, "BULK_CHUNK: 返回 ${chunks.size} 个分片")
        return response
    }

    private fun handleRetry(commandApdu: ByteArray): ByteArray {
        val data = pendingData ?: run {
            // Log.e(TAG, "RETRY: 无数据")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x01)
        }
        val sessionId = currentSessionId ?: run {
            // Log.e(TAG, "RETRY: 会话 ID 为空")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x02)
        }

        // 获取数据长度 Lc
        val lc = commandApdu[4].toInt() and 0xFF
        // 提取数据部分
        val retryReq = NfcProtocol.RetryRequest.fromBytes(commandApdu.copyOfRange(5, 5 + lc))
            ?: run {
                // Log.e(TAG, "RETRY: 请求解析失败")
                return NfcProtocol.SW_ERROR + byteArrayOf(0x05)
            }

        if (!retryReq.sessionId.contentEquals(sessionId)) {
            // Log.e(TAG, "RETRY: 会话 ID 不匹配")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x06)
        }

        val missing = retryReq.missingIndices
        if (missing.isEmpty()) {
            // Log.e(TAG, "RETRY: 缺失索引列表为空")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x07)
        }

        val index = missing[0]
        val start = index * NfcProtocol.CHUNK_SIZE
        val end = minOf(start + NfcProtocol.CHUNK_SIZE, data.size)
        val chunkData = data.copyOfRange(start, end)

        val chunkPacket = NfcProtocol.ChunkPacket(sessionId, index, chunkData)
        val response = chunkPacket.toBytes() + NfcProtocol.SW_SUCCESS
        // Log.d(TAG, "RETRY: 返回缺失分片 $index")
        return response
    }

    private fun handleVerify(): ByteArray {
        val data = pendingData ?: run {
            // Log.e(TAG, "VERIFY: 无数据")
            return NfcProtocol.SW_ERROR
        }
        val sessionId = currentSessionId ?: run {
            // Log.e(TAG, "VERIFY: 会话 ID 为空")
            return NfcProtocol.SW_ERROR
        }

        if (sentChunks.size < totalChunks) {
            // Log.w(TAG, "VERIFY: 分片未完整，已发送 ${sentChunks.size}/$totalChunks")
            return NfcProtocol.SW_ERROR + byteArrayOf(0x04)
        }

        val checksum = NfcProtocol.calculateChecksum(data)
        val finalPacket = NfcProtocol.FinalPacket(sessionId, checksum)

        isTransferring = false
        serviceScope.launch(Dispatchers.Main) { completeCallback?.invoke() }

        val response = finalPacket.toBytes() + NfcProtocol.SW_SUCCESS
        // Log.d(TAG, "VERIFY: 校验完成，返回成功，数据=${finalPacket.toBytes().joinToString("") { "%02X".format(it) }}")
        return response
    }

    private fun handleStatus(): ByteArray {
        val status = if (isTransferring) 0x01 else 0x00
        val response = byteArrayOf(status.toByte()) +
                ((currentChunkIndex shr 8) and 0xFF).toByte() +
                (currentChunkIndex and 0xFF).toByte() +
                ((totalChunks shr 8) and 0xFF).toByte() +
                (totalChunks and 0xFF).toByte() +
                NfcProtocol.SW_SUCCESS
        // Log.d(TAG, "STATUS: 状态=$status, 进度 $currentChunkIndex/$totalChunks")
        return response
    }

    override fun onDeactivated(reason: Int) {
        // Log.d(TAG, "onDeactivated: 服务停用，原因 $reason")
    }
}