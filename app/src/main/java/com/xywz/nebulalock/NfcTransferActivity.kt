package com.xywz.nebulalock

import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.provider.Settings
// import android.util.Log
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)
private val SuccessColor = Color(0xFF4CAF50)
private val ErrorColor = Color(0xFFE57373)

enum class TransferMode { SEND, RECEIVE }
enum class TransferState {
    IDLE, PREPARING, WAITING_CARD, TRANSFERRING, VERIFYING, COMPLETE, ERROR
}

class NfcTransferActivity : BaseActivity() {

    private var nfcAdapter: NfcAdapter? = null

    private var mode by mutableStateOf(TransferMode.SEND)
    private var state by mutableStateOf(TransferState.IDLE)
    private var message by mutableStateOf("准备就绪")
    private var progress by mutableStateOf(0f)
    // 发送端文件URI和名称
    private var selectedFileUri: Uri? by mutableStateOf(null)
    private var selectedFileName: String by mutableStateOf("")
    private var vaults by mutableStateOf(emptyList<VaultInfo>())
    private var errorDetail by mutableStateOf<String?>(null)

    private var currentSessionId: ByteArray? = null
    private var pendingSendData: ByteArray? = null
    private var pendingSendFileName: String? = null
    private var totalChunks by mutableStateOf(0)
    private var currentChunk by mutableStateOf(0)

    private var receivedHandshake: NfcProtocol.HandshakePacket? by mutableStateOf(null)
    private val receivedChunks = mutableMapOf<Int, ByteArray>()
    private var receivedData by mutableStateOf(byteArrayOf())

    private val activityScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var readerJob: Job? = null

    // 新增：预估剩余时间相关变量
    private var transferStartTime by mutableStateOf(0L)
    private var estimatedTimeRemaining by mutableStateOf("估算中...")

    private val TAG = "NfcTransferActivity"

    // 文件选择器
    private val filePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            selectedFileUri = it
            selectedFileName = getFileNameFromUri(it) ?: "unknown"
            // Log.d(TAG, "已选择文件: $selectedFileName")
        }
    }

    private val nfcSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        checkNfcState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Log.d(TAG, "onCreate")

        initNfc()
        loadVaults()

        setContent {
            NebulaLockTheme {
                NfcTransferScreen()
            }
        }
    }

    private fun initNfc() {
        // Log.d(TAG, "initNfc")
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        if (nfcAdapter == null) {
            // Log.e(TAG, "设备不支持 NFC")
            showError("设备不支持 NFC")
            return
        }
        checkNfcState()
    }

    private fun checkNfcState() {
        // Log.d(TAG, "checkNfcState: enabled=${nfcAdapter?.isEnabled}")
        if (nfcAdapter?.isEnabled != true) {
            message = "NFC 未开启，请点击开启"
            state = TransferState.ERROR
        }
    }

    override fun onResume() {
        super.onResume()
        // Log.d(TAG, "onResume")
        checkNfcState()
        if (mode == TransferMode.RECEIVE) enableReaderMode()
    }

    override fun onPause() {
        super.onPause()
        // Log.d(TAG, "onPause")
        disableReaderMode()
        readerJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Log.d(TAG, "onDestroy")
        activityScope.cancel()
        NfcTransferService.clearTransferData()
    }

    // ==================== 发送方逻辑 ====================

    private fun prepareSend(uri: Uri, fileName: String) {
        // Log.d(TAG, "prepareSend: $fileName")
        state = TransferState.PREPARING
        message = "正在读取文件..."

        activityScope.launch(Dispatchers.IO) {
            try {
                val inputStream = contentResolver.openInputStream(uri)
                val data = inputStream?.readBytes() ?: throw Exception("无法读取文件")
                inputStream.close()

                val sessionId = UUID.randomUUID().toString().toByteArray(Charsets.UTF_8).copyOf(16)
                val chunks = (data.size + NfcProtocol.CHUNK_SIZE - 1) / NfcProtocol.CHUNK_SIZE
                // Log.d(TAG, "准备发送: fileName=$fileName, size=${data.size}, chunks=$chunks, sessionId=${sessionId.joinToString("") { "%02X".format(it) }}")

                withContext(Dispatchers.Main) {
                    pendingSendData = data
                    pendingSendFileName = fileName
                    currentSessionId = sessionId
                    totalChunks = chunks
                    currentChunk = 0

                    // 重置开始时间和预估时间
                    transferStartTime = 0L
                    estimatedTimeRemaining = "估算中..."

                    NfcTransferService.senderMaxResponseSize = 1024
                    NfcTransferService.setTransferData(data, fileName, sessionId)
                    NfcTransferService.setCallbacks(
                        onProgress = { current, total ->
                            // 记录开始时间（收到第一个分片时）
                            if (transferStartTime == 0L && current == 1) {
                                transferStartTime = System.currentTimeMillis()
                            }
                            // 计算剩余时间
                            if (transferStartTime > 0) {
                                val elapsed = System.currentTimeMillis() - transferStartTime
                                val sentBytes = current * NfcProtocol.CHUNK_SIZE
                                val totalBytes = data.size
                                if (elapsed > 0 && sentBytes > 0) {
                                    val speed = sentBytes.toDouble() / elapsed // 字节/毫秒
                                    val remainingBytes = totalBytes - sentBytes
                                    val remainingMs = (remainingBytes / speed).toLong()
                                    estimatedTimeRemaining = formatTime(remainingMs)
                                }
                            }
                            currentChunk = current
                            progress = current.toFloat() / total
                            message = "已发送 $current/$total 片 · 剩余 $estimatedTimeRemaining"
                        },
                        onComplete = {
                            state = TransferState.COMPLETE
                            message = "发送完成！"
                            progress = 1f
                        }
                    )

                    state = TransferState.WAITING_CARD
                    message = "准备发送: $fileName ($chunks 片)\n请将手机靠近接收方"
                }
            } catch (e: Exception) {
                // Log.e(TAG, "读取文件失败: ${e.message}")
                withContext(Dispatchers.Main) {
                    showError("读取文件失败: ${e.message}")
                    state = TransferState.IDLE
                }
            }
        }
    }

    // ==================== 接收方逻辑 ====================

    private fun enableReaderMode() {
        nfcAdapter ?: return
        // Log.d(TAG, "enableReaderMode")

        val flags = NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK

        nfcAdapter?.enableReaderMode(this, { tag ->
            // Log.d(TAG, "ReaderMode: 发现标签")
            handleDiscoveredTag(tag)
        }, flags, null)

        if (state == TransferState.IDLE) {
            state = TransferState.WAITING_CARD
            message = "等待发送方靠近..."
        }
    }

    private fun disableReaderMode() {
        // Log.d(TAG, "disableReaderMode")
        nfcAdapter?.disableReaderMode(this)
    }

    private fun handleDiscoveredTag(tag: Tag) {
        // Log.d(TAG, "handleDiscoveredTag: tagId=${tag.id.joinToString("") { "%02X".format(it) }}")
        readerJob?.cancel()
        readerJob = activityScope.launch(Dispatchers.IO) {
            try {
                val isoDep = IsoDep.get(tag) ?: run {
                    // Log.e(TAG, "不支持的标签类型")
                    withContext(Dispatchers.Main) { showError("不支持的标签类型") }
                    return@launch
                }

                isoDep.use { card ->
                    // Log.d(TAG, "连接 IsoDep...")
                    card.connect()
                    card.timeout = 5000
                    // Log.d(TAG, "IsoDep 已连接")

                    // 获取本地最大接收长度
                    val localMaxReceive = card.maxTransceiveLength
                    // Log.d(TAG, "本地最大接收长度: $localMaxReceive 字节")

                    // 1. 选择 AID
                    val selectApdu = NfcProtocol.createApdu(
                        ins = NfcProtocol.INS_SELECT,
                        p1 = 0x04,
                        p2 = 0x00,
                        data = NfcProtocol.AID
                    )
                    // Log.d(TAG, "发送 SELECT APDU: ${selectApdu.joinToString("") { "%02X".format(it) }}")
                    val selectResp = card.transceive(selectApdu)
                    // Log.d(TAG, "SELECT 响应: ${selectResp.joinToString("") { "%02X".format(it) }}")
                    val (selectData, selectSw) = NfcProtocol.parseResponse(selectResp)
                    val swHex = selectSw.joinToString("") { "%02X".format(it) }
                    // Log.d(TAG, "SELECT 解析: 数据长度=${selectData?.size}, 状态码=$swHex")

                    if (!selectSw.contentEquals(NfcProtocol.SW_SUCCESS)) {
                        withContext(Dispatchers.Main) {
                            showError("无法连接到发送方 (SW=$swHex)")
                        }
                        return@use
                    }

                    // 2. 握手
                    withContext(Dispatchers.Main) {
                        state = TransferState.TRANSFERRING
                        message = "正在握手..."
                    }
                    val handshakeApdu = NfcProtocol.createApdu(NfcProtocol.INS_HANDSHAKE)
                    // Log.d(TAG, "发送 HANDSHAKE APDU: ${handshakeApdu.joinToString("") { "%02X".format(it) }}")
                    val handshakeResp = card.transceive(handshakeApdu)
                    // Log.d(TAG, "HANDSHAKE 响应: ${handshakeResp.joinToString("") { "%02X".format(it) }}")
                    val (handshakeData, handshakeSw) = NfcProtocol.parseResponse(handshakeResp)
                    val handshakeSwHex = handshakeSw.joinToString("") { "%02X".format(it) }
                    // Log.d(TAG, "HANDSHAKE 解析: 数据长度=${handshakeData?.size}, 状态码=$handshakeSwHex")

                    if (!handshakeSw.contentEquals(NfcProtocol.SW_SUCCESS) || handshakeData == null) {
                        withContext(Dispatchers.Main) { showError("握手失败 (SW=$handshakeSwHex)") }
                        return@use
                    }
                    val handshake = NfcProtocol.HandshakePacket.fromBytes(handshakeData)
                        ?: run {
                            // Log.e(TAG, "握手数据解析失败")
                            withContext(Dispatchers.Main) { showError("握手数据错误") }
                            return@use
                        }

                    receivedHandshake = handshake
                    receivedChunks.clear()

                    // 获取发送方能力
                    val senderCap = handshake.capability
                    val senderMaxResponse = senderCap?.maxResponseSize ?: 1024
                    // Log.d(TAG, "发送方最大响应长度: $senderMaxResponse 字节")

                    // 双方能接受的最大响应长度取最小值
                    val effectiveMaxResponse = minOf(localMaxReceive, senderMaxResponse)
                    // Log.d(TAG, "有效最大响应长度: $effectiveMaxResponse 字节")

                    // 计算每批最多能请求多少个分片
                    val maxChunksPerBatch = (effectiveMaxResponse - 20) / (NfcProtocol.CHUNK_SIZE + 8)
                    // Log.d(TAG, "每批最多可请求 $maxChunksPerBatch 个分片")

                    // Log.d(TAG, "握手成功: fileName=${handshake.fileName}, totalChunks=${handshake.totalChunks}, totalSize=${handshake.totalSize}, checksum=${handshake.checksum.joinToString("") { "%02X".format(it) }}")

                    withContext(Dispatchers.Main) {
                        totalChunks = handshake.totalChunks
                        message = "接收: ${handshake.fileName} (${handshake.totalChunks} 片)"
                        // 重置开始时间和预估时间
                        transferStartTime = 0L
                        estimatedTimeRemaining = "估算中..."
                    }

                    // 记录传输开始时间（从第一个批量请求前开始）
                    transferStartTime = System.currentTimeMillis()

                    // 3. 批量接收分片（自适应）
                    var index = 0
                    while (index < handshake.totalChunks) {
                        val remaining = handshake.totalChunks - index
                        val batchSize = minOf(maxChunksPerBatch, remaining)

                        val bulkReq = NfcProtocol.BulkRequest(handshake.sessionId, index, batchSize)
                        val bulkApdu = NfcProtocol.createApdu(NfcProtocol.INS_BULK_CHUNK, data = bulkReq.toBytes())
                        // Log.d(TAG, "发送 BULK_CHUNK 请求: start=$index, count=$batchSize")
                        val bulkResp = card.transceive(bulkApdu)
                        // Log.d(TAG, "BULK_CHUNK 响应: ${bulkResp.joinToString("") { "%02X".format(it) }}")
                        val (bulkData, bulkSw) = NfcProtocol.parseResponse(bulkResp)
                        val bulkSwHex = bulkSw.joinToString("") { "%02X".format(it) }

                        if (!bulkSw.contentEquals(NfcProtocol.SW_SUCCESS) || bulkData == null) {
                            // Log.e(TAG, "批量请求失败, SW=$bulkSwHex")
                            withContext(Dispatchers.Main) { showError("批量请求失败 (SW=$bulkSwHex)") }
                            return@use
                        }

                        val bulkResponse = NfcProtocol.BulkResponse.fromBytes(bulkData)
                            ?: run {
                                // Log.e(TAG, "批量响应解析失败")
                                withContext(Dispatchers.Main) { showError("批量响应数据错误") }
                                return@use
                            }

                        if (!bulkResponse.sessionId.contentEquals(handshake.sessionId)) {
                            // Log.e(TAG, "会话 ID 不匹配")
                            withContext(Dispatchers.Main) { showError("会话 ID 不匹配") }
                            return@use
                        }

                        for ((chunkIdx, chunkData) in bulkResponse.chunks) {
                            receivedChunks[chunkIdx] = chunkData
                            // Log.d(TAG, "分片 $chunkIdx 接收成功，大小 ${chunkData.size}")
                        }

                        // 按实际收到的分片数推进索引
                        index += bulkResponse.chunks.size

                        // 计算剩余时间
                        val elapsed = System.currentTimeMillis() - transferStartTime
                        val receivedBytes = receivedChunks.size * NfcProtocol.CHUNK_SIZE
                        if (elapsed > 0 && receivedBytes > 0) {
                            val speed = receivedBytes.toDouble() / elapsed
                            val remainingBytes = handshake.totalSize - receivedBytes
                            val remainingMs = (remainingBytes / speed).toLong()
                            estimatedTimeRemaining = formatTime(remainingMs)
                        }

                        withContext(Dispatchers.Main) {
                            currentChunk = receivedChunks.size
                            progress = receivedChunks.size.toFloat() / handshake.totalChunks
                            message = "已接收 ${receivedChunks.size}/${handshake.totalChunks} 片 · 剩余 $estimatedTimeRemaining"
                        }
                    }

                    // 4. 校验
                    withContext(Dispatchers.Main) {
                        state = TransferState.VERIFYING
                        message = "正在校验..."
                    }
                    val verifyApdu = NfcProtocol.createApdu(NfcProtocol.INS_VERIFY)
                    // Log.d(TAG, "发送 VERIFY APDU: ${verifyApdu.joinToString("") { "%02X".format(it) }}")
                    val verifyResp = card.transceive(verifyApdu)
                    // Log.d(TAG, "VERIFY 响应: ${verifyResp.joinToString("") { "%02X".format(it) }}")
                    val (verifyData, verifySw) = NfcProtocol.parseResponse(verifyResp)
                    val verifySwHex = verifySw.joinToString("") { "%02X".format(it) }
                    // Log.d(TAG, "VERIFY 解析: 数据长度=${verifyData?.size}, 状态码=$verifySwHex")
                    if (!verifySw.contentEquals(NfcProtocol.SW_SUCCESS) || verifyData == null) {
                        withContext(Dispatchers.Main) { showError("校验失败 (SW=$verifySwHex)") }
                        return@use
                    }
                    val finalPacket = NfcProtocol.FinalPacket.fromBytes(verifyData)
                        ?: run {
                            // Log.e(TAG, "校验数据解析失败")
                            withContext(Dispatchers.Main) { showError("校验数据错误") }
                            return@use
                        }
                    if (!finalPacket.sessionId.contentEquals(handshake.sessionId)) {
                        // Log.e(TAG, "校验会话 ID 不匹配")
                        withContext(Dispatchers.Main) { showError("会话 ID 不匹配") }
                        return@use
                    }

                    // 5. 组装数据并验证校验和
                    val assembledData = ByteArray(handshake.totalSize)
                    var offset = 0
                    for (i in 0 until handshake.totalChunks) {
                        val chunk = receivedChunks[i] ?: continue
                        System.arraycopy(chunk, 0, assembledData, offset, chunk.size)
                        offset += chunk.size
                    }
                    val calcChecksum = NfcProtocol.calculateChecksum(assembledData)
                    if (!calcChecksum.contentEquals(handshake.checksum)) {
                        // Log.e(TAG, "数据校验和错误, 计算值=${calcChecksum.joinToString("") { "%02X".format(it) }}, 期望值=${handshake.checksum.joinToString("") { "%02X".format(it) }}")
                        withContext(Dispatchers.Main) { showError("数据校验和错误") }
                        return@use
                    }

                    receivedData = assembledData
                    // Log.d(TAG, "传输完成，总大小 ${assembledData.size}")
                    withContext(Dispatchers.Main) {
                        state = TransferState.COMPLETE
                        message = "接收完成！点击保存"
                        progress = 1f
                    }
                }
            } catch (e: Exception) {
                // Log.e(TAG, "传输异常", e)
                withContext(Dispatchers.Main) {
                    showError("传输异常: ${e.message}")
                }
            }
        }
    }

    // ==================== 文件操作 ====================

    private fun saveReceivedFile() {
        val handshake = receivedHandshake ?: return
        if (receivedData.isEmpty()) {
            Toast.makeText(this, "没有可保存的文件", Toast.LENGTH_SHORT).show()
            return
        }

        activityScope.launch(Dispatchers.IO) {
            try {
                val folder = VaultFileHelper.getRootFolder()
                if (folder == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@NfcTransferActivity, "无法获取存储目录", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                // 不再强制加 .nl 后缀，保留原文件名
                val safeName = handshake.fileName.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5.-]"), "_")
                val file = File(folder, safeName)
                // Log.d(TAG, "保存文件到: ${file.absolutePath}")

                FileOutputStream(file).use { it.write(receivedData) }

                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@NfcTransferActivity,
                        "已保存到 ${file.name}",
                        Toast.LENGTH_LONG
                    ).show()
                    resetReceiveState()
                    loadVaults()
                }
            } catch (e: Exception) {
                // Log.e(TAG, "保存文件失败", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@NfcTransferActivity, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun getFileNameFromUri(uri: Uri): String? {
        val cursor = contentResolver.query(uri, null, null, null, null)
        return cursor?.use {
            val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (nameIndex != -1 && it.moveToFirst()) it.getString(nameIndex) else uri.lastPathSegment
        }
    }

    private fun resetReceiveState() {
        // Log.d(TAG, "resetReceiveState")
        receivedHandshake = null
        receivedChunks.clear()
        receivedData = byteArrayOf()
        state = TransferState.IDLE
        progress = 0f
        message = "准备就绪"
        errorDetail = null
        transferStartTime = 0L
        estimatedTimeRemaining = "估算中..."
    }

    private fun resetSendState() {
        // Log.d(TAG, "resetSendState")
        NfcTransferService.clearTransferData()
        pendingSendData = null
        pendingSendFileName = null
        currentSessionId = null
        totalChunks = 0
        currentChunk = 0
        selectedFileUri = null
        selectedFileName = ""
        state = TransferState.IDLE
        progress = 0f
        message = "准备就绪"
        errorDetail = null
        transferStartTime = 0L
        estimatedTimeRemaining = "估算中..."
    }

    private fun loadVaults() {
        activityScope.launch(Dispatchers.IO) {
            val list = VaultFileHelper.scanVaults()
            withContext(Dispatchers.Main) {
                vaults = list
            }
        }
    }

    private fun showError(msg: String) {
        // Log.e(TAG, "showError: $msg")
        state = TransferState.ERROR
        message = msg
        errorDetail = msg
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun openNfcSettings() {
        val intent = Intent(Settings.ACTION_NFC_SETTINGS)
        nfcSettingsLauncher.launch(intent)
    }

    // ==================== 辅助函数：格式化时间 ====================
    private fun formatTime(ms: Long): String {
        return when {
            ms < 0 -> "未知"
            ms < 1000 -> "<1秒"
            ms < 60_000 -> "${ms / 1000}秒"
            else -> {
                val minutes = ms / 60_000
                val seconds = (ms % 60_000) / 1000
                "${minutes}分${seconds}秒"
            }
        }
    }

    // ==================== Compose UI ====================

    @Composable
    fun NfcTransferScreen() {
        val context = LocalContext.current

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PageBg)
                .statusBarsPadding()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Outlined.ArrowBack,
                    contentDescription = "返回",
                    tint = TitleColor,
                    modifier = Modifier
                        .size(24.dp)
                        .clickable { finish() }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    "NFC 安全传输",
                    color = TitleColor,
                    style = MaterialTheme.typography.headlineMedium
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                FilterChip(
                    selected = mode == TransferMode.SEND,
                    onClick = {
                        if (state != TransferState.TRANSFERRING) {
                            mode = TransferMode.SEND
                            resetSendState()
                            disableReaderMode()
                        }
                    },
                    label = { Text("发送") },
                    leadingIcon = if (mode == TransferMode.SEND) {
                        { Icon(Icons.Outlined.Upload, null, modifier = Modifier.size(18.dp)) }
                    } else null
                )
                Spacer(modifier = Modifier.width(16.dp))
                FilterChip(
                    selected = mode == TransferMode.RECEIVE,
                    onClick = {
                        if (state != TransferState.TRANSFERRING) {
                            mode = TransferMode.RECEIVE
                            resetReceiveState()
                            enableReaderMode()
                        }
                    },
                    label = { Text("接收") },
                    leadingIcon = if (mode == TransferMode.RECEIVE) {
                        { Icon(Icons.Outlined.Download, null, modifier = Modifier.size(18.dp)) }
                    } else null
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            StatusCard()

            Spacer(modifier = Modifier.height(16.dp))

            when (mode) {
                TransferMode.SEND -> SendContent()
                TransferMode.RECEIVE -> ReceiveContent()
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = when (mode) {
                    TransferMode.SEND -> "发送方：选择文件后，将两部手机背靠背靠近。接收方需先点击'接收'模式。"
                    TransferMode.RECEIVE -> "接收方：点击'接收'后，将手机靠近发送方设备。支持 Android 12-15。"
                },
                color = BodyColor,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    @Composable
    fun StatusCard() {
        val statusColor = when (state) {
            TransferState.IDLE -> BodyColor
            TransferState.PREPARING -> Accent
            TransferState.WAITING_CARD -> Color(0xFFFFA726)
            TransferState.TRANSFERRING -> Accent
            TransferState.VERIFYING -> Color(0xFFAB47BC)
            TransferState.COMPLETE -> SuccessColor
            TransferState.ERROR -> ErrorColor
        }

        val icon = when (state) {
            TransferState.IDLE -> Icons.Outlined.Info
            TransferState.PREPARING -> Icons.Outlined.Settings
            TransferState.WAITING_CARD -> Icons.Outlined.Nfc
            TransferState.TRANSFERRING -> Icons.Outlined.Sync
            TransferState.VERIFYING -> Icons.Outlined.Security
            TransferState.COMPLETE -> Icons.Outlined.CheckCircle
            TransferState.ERROR -> Icons.Outlined.ErrorOutline
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = when (state) {
                            TransferState.IDLE -> "就绪"
                            TransferState.PREPARING -> "准备中"
                            TransferState.WAITING_CARD -> if (mode == TransferMode.SEND) "等待接收方" else "等待发送方"
                            TransferState.TRANSFERRING -> "传输中"
                            TransferState.VERIFYING -> "校验中"
                            TransferState.COMPLETE -> "完成"
                            TransferState.ERROR -> "错误"
                        },
                        color = statusColor,
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = message,
                    color = TitleColor,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )

                if (state == TransferState.TRANSFERRING || state == TransferState.VERIFYING) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = Accent,
                        trackColor = CardBg
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        color = BodyColor,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (state == TransferState.ERROR && errorDetail != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorDetail!!,
                        color = ErrorColor,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (state == TransferState.ERROR && nfcAdapter?.isEnabled != true) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { openNfcSettings() },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent)
                    ) {
                        Icon(Icons.Outlined.Settings, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("开启 NFC")
                    }
                }
            }
        }
    }

    @Composable
    fun SendContent() {
        Column {
            // 文件选择按钮
            Button(
                onClick = { filePickerLauncher.launch("*/*") },
                modifier = Modifier.fillMaxWidth(),
                enabled = state != TransferState.TRANSFERRING,
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Icon(Icons.Outlined.FolderOpen, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("选择文件")
            }

            if (selectedFileUri != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CardBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.Description,
                            null,
                            tint = TitleColor,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                selectedFileName,
                                color = TitleColor,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            val size = pendingSendData?.size ?: 0
                            Text(
                                "${size / 1024} KB",
                                color = BodyColor,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = { selectedFileUri?.let { prepareSend(it, selectedFileName) } },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state == TransferState.IDLE || state == TransferState.WAITING_CARD,
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessColor)
                ) {
                    Text("开始发送")
                }
            }

            if (state == TransferState.COMPLETE) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = { resetSendState() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessColor)
                ) {
                    Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("发送其他文件")
                }
            }
        }
    }

    @Composable
    fun ReceiveContent() {
        Column {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (state) {
                        TransferState.IDLE, TransferState.WAITING_CARD -> {
                            Icon(
                                Icons.Outlined.Nfc,
                                null,
                                modifier = Modifier.size(64.dp),
                                tint = Accent
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "等待发送方靠近...",
                                color = TitleColor,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "请将发送方手机靠近此设备的 NFC 感应区",
                                color = BodyColor,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }

                        TransferState.TRANSFERRING -> {
                            receivedHandshake?.let { handshake ->
                                Icon(
                                    Icons.Outlined.Downloading,
                                    null,
                                    modifier = Modifier.size(48.dp),
                                    tint = Accent
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    handshake.fileName,
                                    color = TitleColor,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "大小: ${handshake.totalSize / 1024} KB | 分片: ${handshake.totalChunks}",
                                    color = BodyColor,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        TransferState.COMPLETE -> {
                            Icon(
                                Icons.Outlined.CheckCircle,
                                null,
                                modifier = Modifier.size(64.dp),
                                tint = SuccessColor
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "接收完成！",
                                color = SuccessColor,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { saveReceivedFile() },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = SuccessColor)
                            ) {
                                Icon(Icons.Outlined.Save, null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("保存到本地")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { resetReceiveState() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("接收其他文件")
                            }
                        }

                        TransferState.ERROR -> {
                            Icon(
                                Icons.Outlined.ErrorOutline,
                                null,
                                modifier = Modifier.size(64.dp),
                                tint = ErrorColor
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "接收失败",
                                color = ErrorColor,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { resetReceiveState() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("重试")
                            }
                        }

                        else -> {}
                    }
                }
            }
        }
    }
}