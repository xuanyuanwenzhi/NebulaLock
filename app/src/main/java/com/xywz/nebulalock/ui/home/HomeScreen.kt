package com.xywz.nebulalock.ui.home

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import com.xywz.nebulalock.DecryptVaultActivity
import com.xywz.nebulalock.R
import com.xywz.nebulalock.VaultFileHelper
import com.xywz.nebulalock.VaultInfo
import kotlinx.coroutines.*
import androidx.compose.foundation.ExperimentalFoundationApi

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)

// 排序选项枚举
enum class SortOption {
    NAME_ASC,
    NAME_DESC,
    MODIFIED_NEWEST,
    MODIFIED_OLDEST
}

fun sortVaults(vaults: List<VaultInfo>, option: SortOption): List<VaultInfo> {
    return when (option) {
        SortOption.NAME_ASC -> vaults.sortedBy { it.displayName }
        SortOption.NAME_DESC -> vaults.sortedByDescending { it.displayName }
        SortOption.MODIFIED_NEWEST -> vaults.sortedByDescending { it.lastModified }
        SortOption.MODIFIED_OLDEST -> vaults.sortedBy { it.lastModified }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    refreshTrigger: Int,
    searchQuery: String,
    onRefreshRequest: () -> Unit,
    isFabExpanded: Boolean,
    onFabExpandedChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var vaults by remember { mutableStateOf(emptyList<VaultInfo>()) }
    var isLoading by remember { mutableStateOf(false) }
    var sortOption by remember { mutableStateOf(SortOption.NAME_ASC) }
    var showDestroyConfirm by remember { mutableStateOf(false) }

    // 用于删除操作的生物识别状态
    var pendingDeleteVault by remember { mutableStateOf<VaultInfo?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    fun loadVaults() {
        isLoading = true
        vaults = VaultFileHelper.scanVaults()
        isLoading = false
    }

    LaunchedEffect(refreshTrigger) {
        loadVaults()
    }

    // 处理销毁确认（批量销毁，原有功能）
    if (showDestroyConfirm) {
        AlertDialog(
            onDismissRequest = { showDestroyConfirm = false },
            title = { Text("确认销毁", color = TitleColor) },
            text = { Text("此操作将永久删除所有密码本文件（先随机覆盖两次），且无法恢复。是否继续？", color = BodyColor) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDestroyConfirm = false
                        CoroutineScope(Dispatchers.IO).launch {
                            val count = VaultFileHelper.destroyAllVaults()
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "已销毁 $count 个密码本", Toast.LENGTH_LONG).show()
                                onRefreshRequest()
                            }
                        }
                    }
                ) {
                    Text("确认", color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDestroyConfirm = false }) {
                    Text("取消", color = BodyColor)
                }
            },
            containerColor = CardBg
        )
    }

    // 单个删除确认对话框
    if (showDeleteConfirm && pendingDeleteVault != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除密码本", color = TitleColor) },
            text = { Text("确定要删除“${pendingDeleteVault!!.displayName}”吗？此操作不可恢复。", color = BodyColor) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        val vault = pendingDeleteVault!!
                        pendingDeleteVault = null
                        CoroutineScope(Dispatchers.IO).launch {
                            val success = VaultFileHelper.deleteVaultFile(vault.filePath)
                            withContext(Dispatchers.Main) {
                                if (success) {
                                    Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                                    onRefreshRequest()
                                } else {
                                    Toast.makeText(context, "删除失败", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                ) {
                    Text("确认", color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("取消", color = BodyColor)
                }
            },
            containerColor = CardBg
        )
    }

    val filteredAndSortedVaults = remember(vaults, searchQuery, sortOption) {
        val filtered = if (searchQuery.isBlank()) vaults
        else vaults.filter { it.displayName.contains(searchQuery, ignoreCase = true) }
        sortVaults(filtered, sortOption)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Accent
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ActionRow(
                        sortOption = sortOption,
                        onSortChange = { sortOption = it },
                        onRefresh = onRefreshRequest,
                        onDestroyTriggered = {
                            val biometricAvailable = BiometricManager.from(context)
                                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
                            if (!biometricAvailable) {
                                Toast.makeText(context, "设备不支持生物识别或未录入", Toast.LENGTH_SHORT).show()
                                return@ActionRow
                            }
                            val executor = ContextCompat.getMainExecutor(context)
                            val biometricPrompt = BiometricPrompt(
                                context as FragmentActivity,
                                executor,
                                object : BiometricPrompt.AuthenticationCallback() {
                                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                        super.onAuthenticationSucceeded(result)
                                        showDestroyConfirm = true
                                    }
                                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                        Toast.makeText(context, "验证失败: $errString", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                                .setTitle("验证身份")
                                .setSubtitle("请验证指纹以继续销毁操作")
                                .setNegativeButtonText("取消")
                                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                                .build()
                            biometricPrompt.authenticate(promptInfo)
                        }
                    )
                }

                if (filteredAndSortedVaults.isEmpty()) {
                    item {
                        EmptyStateMessage(hasVaults = vaults.isNotEmpty())
                    }
                } else {
                    items(filteredAndSortedVaults) { vault ->
                        VaultCard(
                            vault = vault,
                            onClick = {
                                val intent = Intent(context, DecryptVaultActivity::class.java)
                                intent.putExtra("file_path", vault.filePath)
                                context.startActivity(intent)
                            },
                            onShare = {
                                shareVaultFile(context, vault)
                            },
                            onDelete = {
                                // 先进行生物识别验证
                                val biometricAvailable = BiometricManager.from(context)
                                    .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
                                if (!biometricAvailable) {
                                    Toast.makeText(context, "设备不支持生物识别或未录入", Toast.LENGTH_SHORT).show()
                                    return@VaultCard
                                }
                                val executor = ContextCompat.getMainExecutor(context)
                                val biometricPrompt = BiometricPrompt(
                                    context as FragmentActivity,
                                    executor,
                                    object : BiometricPrompt.AuthenticationCallback() {
                                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                            super.onAuthenticationSucceeded(result)
                                            pendingDeleteVault = vault
                                            showDeleteConfirm = true
                                        }
                                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                            Toast.makeText(context, "验证失败: $errString", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                                val promptInfo = BiometricPrompt.PromptInfo.Builder()
                                    .setTitle("验证身份")
                                    .setSubtitle("请验证指纹以删除密码本")
                                    .setNegativeButtonText("取消")
                                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                                    .build()
                                biometricPrompt.authenticate(promptInfo)
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * 分享密码本文件
 */
private fun shareVaultFile(context: android.content.Context, vault: VaultInfo) {
    try {
        val file = java.io.File(vault.filePath)
        if (!file.exists()) {
            Toast.makeText(context, "文件不存在", Toast.LENGTH_SHORT).show()
            return
        }
        // 使用 FileProvider 获取 content URI
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",  // 必须与 manifest 中 authorities 一致
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "分享密码本"))
    } catch (e: Exception) {
        Toast.makeText(context, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionRow(
    sortOption: SortOption,
    onSortChange: (SortOption) -> Unit,
    onRefresh: () -> Unit,
    onDestroyTriggered: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var clickCount by remember { mutableStateOf(0) }
    var timerJob by remember { mutableStateOf<Job?>(null) }

    fun handleRefreshClick() {
        onRefresh()
        clickCount++
        if (timerJob == null) {
            timerJob = scope.launch {
                delay(3000)
                clickCount = 0
                timerJob = null
            }
        }
        if (clickCount >= 12) {
            timerJob?.cancel()
            timerJob = null
            clickCount = 0
            onDestroyTriggered()
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CardBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // 左侧：排序
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { expanded = true }
            ) {
                Icon(
                    imageVector = Icons.Outlined.Sort,
                    contentDescription = "排序",
                    tint = Accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = when (sortOption) {
                        SortOption.NAME_ASC -> "名称升序"
                        SortOption.NAME_DESC -> "名称降序"
                        SortOption.MODIFIED_NEWEST -> "最新修改"
                        SortOption.MODIFIED_OLDEST -> "最早修改"
                    },
                    color = TitleColor,
                    style = MaterialTheme.typography.bodyLarge
                )

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    containerColor = CardBg
                ) {
                    DropdownMenuItem(
                        text = { Text("名称升序", color = TitleColor) },
                        onClick = {
                            onSortChange(SortOption.NAME_ASC)
                            expanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("名称降序", color = TitleColor) },
                        onClick = {
                            onSortChange(SortOption.NAME_DESC)
                            expanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("修改时间（最新）", color = TitleColor) },
                        onClick = {
                            onSortChange(SortOption.MODIFIED_NEWEST)
                            expanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("修改时间（最早）", color = TitleColor) },
                        onClick = {
                            onSortChange(SortOption.MODIFIED_OLDEST)
                            expanded = false
                        }
                    )
                }
            }

            // 右侧：刷新按钮（不显示计数）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { handleRefreshClick() }
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "刷新",
                    tint = Accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "刷新",
                    color = TitleColor,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
    }
}

@Composable
private fun EmptyStateMessage(hasVaults: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (hasVaults) "未找到匹配的密码本" else "暂无密码本",
            style = MaterialTheme.typography.bodyLarge,
            color = BodyColor
        )
        if (hasVaults) {
            Text(
                text = "试试其他关键词",
                style = MaterialTheme.typography.bodyMedium,
                color = BodyColor
            )
        } else {
            Text(
                text = "点击右下角 + 展开菜单，选择添加",
                style = MaterialTheme.typography.bodyMedium,
                color = BodyColor
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultCard(
    vault: VaultInfo,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CardBg,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = { menuExpanded = true }
            )
    ) {
        Box(modifier = Modifier.padding(16.dp)) {
            Column {
                Text(
                    text = vault.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = TitleColor
                )
                Text(
                    text = when {
                        vault.hasAlgorithm && vault.hasIterations -> "算法和迭代次数已记录"
                        vault.hasAlgorithm -> "算法已记录"
                        vault.hasIterations -> "迭代次数已记录"
                        else -> "未记录算法和迭代次数"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = BodyColor,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = CardBg
            ) {
                DropdownMenuItem(
                    text = { Text("分享", color = TitleColor) },
                    leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null, tint = Accent) },
                    onClick = {
                        menuExpanded = false
                        onShare()
                    }
                )
                DropdownMenuItem(
                    text = { Text("删除", color = TitleColor) },
                    leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = Accent) },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}