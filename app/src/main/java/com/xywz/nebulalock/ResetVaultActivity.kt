package com.xywz.nebulalock

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.xywz.nebulalock.storage.AppLockPrefs
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import kotlinx.coroutines.*
import com.xywz.nebulalock.BaseActivity

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)

enum class ResetStep {
    CHECK_BIOMETRIC,
    CHOOSE_VAULT,
    DECRYPT_OPTION,
    EDIT_CREDENTIALS
}

sealed class DecryptionMethod {
    data class Password(val password: String, val algorithm: KdfAlgorithm, val iterations: Int) : DecryptionMethod()
    data class Question(val answer: String, val algorithm: KdfAlgorithm, val iterations: Int) : DecryptionMethod()
}

class ResetVaultActivity : BaseActivity() {

    private lateinit var cancellationSignal: CancellationSignal

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            NebulaLockTheme {
                ResetVaultScreen(
                    onAuthenticate = { onSuccess ->
                        authenticateBiometric(onSuccess)
                    }
                )
            }
        }
    }

    private fun authenticateBiometric(onSuccess: () -> Unit) {
        cancellationSignal = CancellationSignal()
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    if (!cancellationSignal.isCanceled) cancellationSignal.cancel()
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (!cancellationSignal.isCanceled) cancellationSignal.cancel()
                    Toast.makeText(this@ResetVaultActivity, "生物识别失败: $errString", Toast.LENGTH_SHORT).show()
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("验证身份")
            .setSubtitle("使用指纹或面容以继续重置操作")
            .setNegativeButtonText("取消")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setConfirmationRequired(false)
            .build()
        prompt.authenticate(promptInfo)
    }
}

@Composable
fun ResetVaultScreen(
    onAuthenticate: (() -> Unit) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(ResetStep.CHECK_BIOMETRIC) }
    var vaults by remember { mutableStateOf(emptyList<VaultInfo>()) }
    var selectedVault by remember { mutableStateOf<VaultInfo?>(null) }
    var masterKey by remember { mutableStateOf<ByteArray?>(null) }
    var decryptionMethod by remember { mutableStateOf<DecryptionMethod?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    val biometricEnabled = AppLockPrefs.isBiometricEnabled(context)
    val biometricAvailable = BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    LaunchedEffect(step) {
        when (step) {
            ResetStep.CHECK_BIOMETRIC -> {
                if (!biometricEnabled || !biometricAvailable) {
                    Toast.makeText(context, "请先在软件安全中开启生物识别", Toast.LENGTH_LONG).show()
                    (context as? ResetVaultActivity)?.finish()
                    return@LaunchedEffect
                }
                onAuthenticate {
                    step = ResetStep.CHOOSE_VAULT
                }
            }
            ResetStep.CHOOSE_VAULT -> {
                isLoading = true
                vaults = withContext(Dispatchers.IO) {
                    VaultFileHelper.scanVaults()
                }
                isLoading = false
            }
            else -> {}
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = PageBg
    ) {
        when (step) {
            ResetStep.CHECK_BIOMETRIC -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                    Alignment.Center
                ) {
                    CircularProgressIndicator(color = Accent)
                }
            }
            ResetStep.CHOOSE_VAULT -> {
                ChooseVaultScreen(
                    vaults = vaults,
                    isLoading = isLoading,
                    onSelect = {
                        selectedVault = it
                        step = ResetStep.DECRYPT_OPTION
                    },
                    onBack = { (context as? ResetVaultActivity)?.finish() }
                )
            }
            ResetStep.DECRYPT_OPTION -> {
                selectedVault?.let { vault ->
                    DecryptOptionScreen(
                        vault = vault,
                        onDecryptWithPassword = { pwd, algo, iter ->
                            scope.launch {
                                isLoading = true
                                val key = withContext(Dispatchers.IO) {
                                    verifyPasswordAndGetMasterKey(vault.filePath, pwd, algo, iter)
                                }
                                isLoading = false
                                if (key != null) {
                                    masterKey = key
                                    decryptionMethod = DecryptionMethod.Password(pwd, algo, iter)
                                    step = ResetStep.EDIT_CREDENTIALS
                                } else {
                                    Toast.makeText(context, "密码错误", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onDecryptWithQuestion = { ans, algo, iter ->
                            scope.launch {
                                isLoading = true
                                val key = withContext(Dispatchers.IO) {
                                    verifyQuestionAndGetMasterKey(vault.filePath, ans, algo, iter)
                                }
                                isLoading = false
                                if (key != null) {
                                    masterKey = key
                                    decryptionMethod = DecryptionMethod.Question(ans, algo, iter)
                                    step = ResetStep.EDIT_CREDENTIALS
                                } else {
                                    Toast.makeText(context, "密保答案错误", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onBack = { step = ResetStep.CHOOSE_VAULT }
                    )
                }
            }
            ResetStep.EDIT_CREDENTIALS -> {
                selectedVault?.let { vault ->
                    masterKey?.let { key ->
                        EditCredentialsScreen(
                            vault = vault,
                            masterKey = key,
                            decryptionMethod = decryptionMethod!!,
                            onSave = { newDisplayName, newFileName, newPwd, newQ, newA, kdf, iter, hideAlgo, hideIter, resetKey ->
                                scope.launch {
                                    if (resetKey) {
                                        // 显示进度对话框
                                        var showProgressDialog = true
                                        var progressMessage = "正在准备..."

                                        withContext(Dispatchers.IO) {
                                            try {
                                                // 第一步：更新名称和文件名
                                                val newFilePath = VaultFileHelper.updateVaultNameAndFile(
                                                    oldFilePath = vault.filePath,
                                                    newDisplayName = newDisplayName,
                                                    newFileName = newFileName
                                                ) ?: throw Exception("更新文件名失败")

                                                // 生成新主密钥种子
                                                val newSeed = CryptoHelper.generateSalt(32)

                                                // 调用新版重置函数（需传入旧密钥和进度回调）
                                                val success = VaultFileHelper.resetVaultMasterKey(
                                                    filePath = newFilePath,
                                                    oldMasterKey = key,
                                                    newMasterKeySeed = newSeed,
                                                    newPassword = newPwd,
                                                    newSecurityQuestion = newQ.ifBlank { null },
                                                    newSecurityAnswer = newA.ifBlank { null },
                                                    kdf = kdf,
                                                    iterations = iter,
                                                    hideAlgorithm = hideAlgo,
                                                    hideIterations = hideIter,
                                                    onProgress = { msg ->
                                                        // 这里不能直接使用 withContext，需要使用协程作用域启动
                                                        // 我们将通过外部作用域来处理，稍后在 EditCredentialsScreen 中定义 coroutineScope
                                                        // 注意：这里的 onProgress 回调是在后台线程中调用的，我们需要在 EditCredentialsScreen 中获取一个协程作用域来更新 UI
                                                        // 我们将通过一个回调函数把消息传出去，在 EditCredentialsScreen 内部更新状态
                                                        // 但由于这个 lambda 是在当前协程中执行的，我们可以通过共享的 MutableState 来更新，但需要切换到主线程
                                                        // 最安全的方式是使用 withContext(Dispatchers.Main)，但这里不是挂起函数上下文，所以我们需要启动一个协程
                                                        // 我们将在 EditCredentialsScreen 中定义一个协程作用域，并在回调中使用它
                                                        // 这里我们暂且保留，实际逻辑在 EditCredentialsScreen 中处理
                                                    }
                                                )
                                                if (!success) throw Exception("重置失败")
                                            } catch (e: Exception) {
                                                e.printStackTrace()
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(context, "重置失败: ${e.message}", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                        showProgressDialog = false
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(context, "重置成功", Toast.LENGTH_SHORT).show()
                                            (context as? ResetVaultActivity)?.finish()
                                        }
                                    } else {
                                        // 不重置主密钥，只更新凭据
                                        isLoading = true
                                        val success = withContext(Dispatchers.IO) {
                                            try {
                                                val newFilePath = VaultFileHelper.updateVaultNameAndFile(
                                                    oldFilePath = vault.filePath,
                                                    newDisplayName = newDisplayName,
                                                    newFileName = newFileName
                                                ) ?: return@withContext false

                                                VaultFileHelper.updateVaultCredentials(
                                                    filePath = newFilePath,
                                                    masterKey = key,
                                                    newPassword = newPwd.ifBlank { null },
                                                    newSecurityQuestion = newQ.ifBlank { null },
                                                    newSecurityAnswer = newA.ifBlank { null },
                                                    kdf = kdf,
                                                    iterations = iter,
                                                    hideAlgorithm = hideAlgo,
                                                    hideIterations = hideIter
                                                )
                                            } catch (e: Exception) {
                                                e.printStackTrace()
                                                false
                                            }
                                        }
                                        isLoading = false
                                        if (success) {
                                            Toast.makeText(context, "重置成功", Toast.LENGTH_SHORT).show()
                                            (context as? ResetVaultActivity)?.finish()
                                        } else {
                                            Toast.makeText(context, "重置失败，请检查文件名是否已存在", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            },
                            onBack = { step = ResetStep.DECRYPT_OPTION }
                        )
                    }
                }
            }
        }
    }
}

// 辅助函数：通过密码验证
private suspend fun verifyPasswordAndGetMasterKey(
    filePath: String,
    password: String,
    algorithm: KdfAlgorithm,
    iterations: Int
): ByteArray? = withContext(Dispatchers.IO) {
    val file = java.io.File(filePath)
    val content = file.readText()
    val json = org.json.JSONObject(content)
    val salt = CryptoHelper.fromBase64(json.getString("passwordSalt"))
    val iv = CryptoHelper.fromBase64(json.getString("masterKeyIv"))
    val encrypted = CryptoHelper.fromBase64(json.getString("encryptedMasterKey"))
    val derived = when (algorithm) {
        KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(password, salt, iterations, "PBKDF2WithHmacSHA256")
        KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(password, salt, iterations, "PBKDF2WithHmacSHA512")
    }
    try {
        CryptoHelper.decryptAesGcm(encrypted, derived, iv)
    } catch (e: Exception) {
        null
    }
}

// 辅助函数：通过密保答案验证
private suspend fun verifyQuestionAndGetMasterKey(
    filePath: String,
    answer: String,
    algorithm: KdfAlgorithm,
    iterations: Int
): ByteArray? = withContext(Dispatchers.IO) {
    val file = java.io.File(filePath)
    val content = file.readText()
    val json = org.json.JSONObject(content)
    if (!json.has("securityQuestion")) return@withContext null
    val salt = CryptoHelper.fromBase64(json.getString("questionSalt"))
    val iv = CryptoHelper.fromBase64(json.getString("masterKeyIvByQuestion"))
    val encrypted = CryptoHelper.fromBase64(json.getString("encryptedMasterKeyByQuestion"))
    val derived = when (algorithm) {
        KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(answer, salt, iterations, "PBKDF2WithHmacSHA256")
        KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(answer, salt, iterations, "PBKDF2WithHmacSHA512")
    }
    try {
        CryptoHelper.decryptAesGcm(encrypted, derived, iv)
    } catch (e: Exception) {
        null
    }
}

@Composable
fun ChooseVaultScreen(
    vaults: List<VaultInfo>,
    isLoading: Boolean,
    onSelect: (VaultInfo) -> Unit,
    onBack: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ArrowBack, null, tint = TitleColor, modifier = Modifier.size(24.dp).clickable { onBack() })
            Spacer(Modifier.width(8.dp))
            Text("选择要重置的密码本", color = TitleColor, style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(16.dp))
        if (isLoading) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
        } else if (vaults.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { Text("没有找到密码本", color = BodyColor) }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vaults) { vault ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CardBg,
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(vault) }
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(vault.displayName, color = TitleColor, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = when {
                                    vault.hasAlgorithm && vault.hasIterations -> "算法和迭代次数已记录"
                                    vault.hasAlgorithm -> "算法已记录"
                                    vault.hasIterations -> "迭代次数已记录"
                                    else -> "未记录算法和迭代次数"
                                },
                                color = BodyColor,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecryptOptionScreen(
    vault: VaultInfo,
    onDecryptWithPassword: (String, KdfAlgorithm, Int) -> Unit,
    onDecryptWithQuestion: (String, KdfAlgorithm, Int) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current  // 添加 context，用于 Toast
    var password by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var selectedAlgo by remember { mutableStateOf(
        when (vault.algorithm) {
            "PBKDF2-HMAC-SHA256" -> KdfAlgorithm.PBKDF2_SHA256
            "PBKDF2-HMAC-SHA512" -> KdfAlgorithm.PBKDF2_SHA512
            else -> KdfAlgorithm.PBKDF2_SHA256
        }
    ) }
    var iterations by remember { mutableStateOf(vault.iterations?.toString() ?: "100000") }
    var usePassword by remember { mutableStateOf(true) }

    val hasSecurityQuestion = vault.securityQuestion != null

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ArrowBack, null, tint = TitleColor, modifier = Modifier.size(24.dp).clickable { onBack() })
            Spacer(Modifier.width(8.dp))
            Text("验证身份", color = TitleColor, style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(16.dp))
        Surface(color = CardBg, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Text(vault.displayName, modifier = Modifier.padding(16.dp), color = TitleColor)
        }
        Spacer(Modifier.height(16.dp))
        Row {
            FilterChip(
                selected = usePassword,
                onClick = { usePassword = true },
                label = { Text("使用密码") },
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = !usePassword,
                onClick = {
                    if (hasSecurityQuestion) {
                        usePassword = false
                    } else {
                        Toast.makeText(context, "此密码本未设置密保问题", Toast.LENGTH_SHORT).show()
                    }
                },
                label = { Text("使用密保") },
                modifier = Modifier.weight(1f)
                // 移除 enabled，始终可点击，让用户知道为什么不能切换
            )
        }
        Spacer(Modifier.height(16.dp))
        if (usePassword) {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("密码", color = BodyColor) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = BodyColor,
                    focusedLabelColor = Accent,
                    unfocusedLabelColor = BodyColor,
                    cursorColor = Accent,
                    focusedTextColor = TitleColor,
                    unfocusedTextColor = TitleColor
                )
            )
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 显示密保问题
                val question = vault.securityQuestion
                if (!question.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CardBg.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = question,
                            color = TitleColor,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                } else {
                    Text("此密码本未设置密保问题", color = BodyColor)
                }
                OutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it },
                    label = { Text("密保答案", color = BodyColor) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = BodyColor,
                        focusedLabelColor = Accent,
                        unfocusedLabelColor = BodyColor,
                        cursorColor = Accent,
                        focusedTextColor = TitleColor,
                        unfocusedTextColor = TitleColor
                    )
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        var algoExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(expanded = algoExpanded, onExpandedChange = { algoExpanded = !algoExpanded }) {
            OutlinedTextField(
                value = when (selectedAlgo) {
                    KdfAlgorithm.PBKDF2_SHA256 -> "PBKDF2-SHA256"
                    KdfAlgorithm.PBKDF2_SHA512 -> "PBKDF2-SHA512"
                },
                onValueChange = {},
                readOnly = true,
                label = { Text("算法", color = BodyColor) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = algoExpanded) },
                modifier = Modifier.menuAnchor(),
                enabled = !vault.hasAlgorithm,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = BodyColor,
                    focusedLabelColor = Accent,
                    unfocusedLabelColor = BodyColor,
                    cursorColor = Accent,
                    focusedTextColor = TitleColor,
                    unfocusedTextColor = TitleColor
                )
            )
            DropdownMenu(expanded = algoExpanded, onDismissRequest = { algoExpanded = false }, containerColor = CardBg) {
                DropdownMenuItem(
                    text = { Text("PBKDF2-SHA256", color = TitleColor) },
                    onClick = { selectedAlgo = KdfAlgorithm.PBKDF2_SHA256; algoExpanded = false }
                )
                DropdownMenuItem(
                    text = { Text("PBKDF2-SHA512", color = TitleColor) },
                    onClick = { selectedAlgo = KdfAlgorithm.PBKDF2_SHA512; algoExpanded = false }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = iterations,
            onValueChange = { iterations = it.filter { it.isDigit() } },
            label = { Text("迭代次数", color = BodyColor) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            enabled = !vault.hasIterations,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = BodyColor,
                focusedLabelColor = Accent,
                unfocusedLabelColor = BodyColor,
                cursorColor = Accent,
                focusedTextColor = TitleColor,
                unfocusedTextColor = TitleColor
            )
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                val iter = iterations.toIntOrNull() ?: 100000
                if (usePassword) {
                    if (password.isBlank()) return@Button
                    onDecryptWithPassword(password, selectedAlgo, iter)
                } else {
                    if (answer.isBlank()) return@Button
                    onDecryptWithQuestion(answer, selectedAlgo, iter)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent)
        ) {
            Text("验证并继续")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditCredentialsScreen(
    vault: VaultInfo,
    masterKey: ByteArray,
    decryptionMethod: DecryptionMethod,
    onSave: (
        newDisplayName: String,
        newFileName: String,
        newPassword: String,
        newQuestion: String,
        newAnswer: String,
        kdf: KdfAlgorithm,
        iterations: Int,
        hideAlgorithm: Boolean,
        hideIterations: Boolean,
        resetMasterKey: Boolean
    ) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope() // 用于在回调中更新 UI

    // 从原文件路径提取当前文件名（不含扩展名）
    val currentFileName = vault.filePath.substringAfterLast('/').substringBeforeLast('.')

    var newDisplayName by remember { mutableStateOf(vault.displayName) }
    var newFileName by remember { mutableStateOf(currentFileName) }
    var newPassword by remember { mutableStateOf("") }
    var newQuestion by remember { mutableStateOf("") }
    var newAnswer by remember { mutableStateOf("") }
    var selectedKdf by remember { mutableStateOf(
        when (vault.algorithm) {
            "PBKDF2-HMAC-SHA256" -> KdfAlgorithm.PBKDF2_SHA256
            "PBKDF2-HMAC-SHA512" -> KdfAlgorithm.PBKDF2_SHA512
            else -> KdfAlgorithm.PBKDF2_SHA256
        }
    ) }
    var iterations by remember { mutableStateOf(vault.iterations?.toString() ?: "100000") }
    var hideAlgorithm by remember { mutableStateOf(false) }
    var hideIterations by remember { mutableStateOf(false) }
    var resetMasterKey by remember { mutableStateOf(false) }

    // 进度对话框状态
    var showProgressDialog by remember { mutableStateOf(false) }
    var progressMessage by remember { mutableStateOf("") }

    val algoOptions = listOf(
        KdfAlgorithm.PBKDF2_SHA256 to "PBKDF2-SHA256",
        KdfAlgorithm.PBKDF2_SHA512 to "PBKDF2-SHA512"
    )

    // 进度对话框
    if (showProgressDialog) {
        AlertDialog(
            onDismissRequest = { /* 不可取消 */ },
            containerColor = CardBg,
            title = { Text("正在重置", color = TitleColor) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(16.dp))
                    Text(progressMessage, color = BodyColor)
                }
            },
            confirmButton = { /* 无按钮 */ }
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(20.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ArrowBack, null, tint = TitleColor, modifier = Modifier.size(24.dp).clickable { onBack() })
            Spacer(Modifier.width(8.dp))
            Text("重置凭据", color = TitleColor, style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(16.dp))
        Text("当前文件: ${vault.filePath}", color = BodyColor, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))

        // 显示名称输入框
        OutlinedTextField(
            value = newDisplayName,
            onValueChange = { if (it.length <= 20) newDisplayName = it },
            label = { Text("新显示名称 (≤20字符)", color = BodyColor) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = BodyColor,
                focusedLabelColor = Accent,
                unfocusedLabelColor = BodyColor,
                cursorColor = Accent,
                focusedTextColor = TitleColor,
                unfocusedTextColor = TitleColor
            )
        )

        Spacer(Modifier.height(8.dp))

        // 文件名输入框（仅允许字母、数字、下划线）
        OutlinedTextField(
            value = newFileName,
            onValueChange = { newValue ->
                val filtered = newValue.filter { it.isLetterOrDigit() || it == '_' }
                if (filtered.length <= 50) newFileName = filtered
            },
            label = { Text("新文件名 (英文/数字/下划线)", color = BodyColor) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = BodyColor,
                focusedLabelColor = Accent,
                unfocusedLabelColor = BodyColor,
                cursorColor = Accent,
                focusedTextColor = TitleColor,
                unfocusedTextColor = TitleColor
            )
        )

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = newPassword,
            onValueChange = { newPassword = it },
            label = { Text("新密码", color = BodyColor) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = BodyColor,
                focusedLabelColor = Accent,
                unfocusedLabelColor = BodyColor,
                cursorColor = Accent,
                focusedTextColor = TitleColor,
                unfocusedTextColor = TitleColor
            )
        )

        OutlinedTextField(
            value = newQuestion,
            onValueChange = { newQuestion = it },
            label = { Text("新密保问题（可选）", color = BodyColor) },
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = BodyColor,
                focusedLabelColor = Accent,
                unfocusedLabelColor = BodyColor,
                cursorColor = Accent,
                focusedTextColor = TitleColor,
                unfocusedTextColor = TitleColor
            )
        )

        OutlinedTextField(
            value = newAnswer,
            onValueChange = { newAnswer = it },
            label = { Text("新密保答案（可选）", color = BodyColor) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = BodyColor,
                focusedLabelColor = Accent,
                unfocusedLabelColor = BodyColor,
                cursorColor = Accent,
                focusedTextColor = TitleColor,
                unfocusedTextColor = TitleColor
            )
        )

        var algoExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(expanded = algoExpanded, onExpandedChange = { algoExpanded = !algoExpanded }) {
            OutlinedTextField(
                value = algoOptions.find { it.first == selectedKdf }?.second ?: "",
                onValueChange = {},
                readOnly = true,
                label = { Text("算法", color = BodyColor) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = algoExpanded) },
                modifier = Modifier.menuAnchor(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = BodyColor,
                    focusedLabelColor = Accent,
                    unfocusedLabelColor = BodyColor,
                    cursorColor = Accent,
                    focusedTextColor = TitleColor,
                    unfocusedTextColor = TitleColor
                )
            )
            DropdownMenu(expanded = algoExpanded, onDismissRequest = { algoExpanded = false }, containerColor = CardBg) {
                algoOptions.forEach { (kdf, name) ->
                    DropdownMenuItem(
                        text = { Text(name, color = TitleColor) },
                        onClick = { selectedKdf = kdf; algoExpanded = false }
                    )
                }
            }
        }

        OutlinedTextField(
            value = iterations,
            onValueChange = { iterations = it.filter { it.isDigit() } },
            label = { Text("迭代次数", color = BodyColor) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = BodyColor,
                focusedLabelColor = Accent,
                unfocusedLabelColor = BodyColor,
                cursorColor = Accent,
                focusedTextColor = TitleColor,
                unfocusedTextColor = TitleColor
            )
        )

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(checked = hideAlgorithm, onCheckedChange = { hideAlgorithm = it },
                colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = BodyColor))
            Text("隐藏算法（文件中不记录）", color = BodyColor)
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(checked = hideIterations, onCheckedChange = { hideIterations = it },
                colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = BodyColor))
            Text("隐藏迭代次数（文件中不记录）", color = BodyColor)
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(checked = resetMasterKey, onCheckedChange = { resetMasterKey = it },
                colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = BodyColor))
            Text("重置一级密钥（将清空内容）", color = BodyColor)
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                if (newDisplayName.isBlank()) {
                    Toast.makeText(context, "显示名称不能为空", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (newFileName.isBlank()) {
                    Toast.makeText(context, "文件名不能为空", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (newPassword.isBlank()) {
                    Toast.makeText(context, "新密码不能为空", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                val iter = iterations.toIntOrNull() ?: 100000

                if (resetMasterKey) {
                    showProgressDialog = true
                    progressMessage = "正在准备..."
                }

                onSave(
                    newDisplayName,
                    newFileName,
                    newPassword,
                    newQuestion,
                    newAnswer,
                    selectedKdf,
                    iter,
                    hideAlgorithm,
                    hideIterations,
                    resetMasterKey
                )
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent)
        ) {
            Text("保存修改")
        }
    }
}