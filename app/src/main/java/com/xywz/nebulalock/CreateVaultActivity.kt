package com.xywz.nebulalock

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import kotlinx.coroutines.*
import com.xywz.nebulalock.BaseActivity

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)

// 字体缩放比例（缩小30% = 0.7倍）
private val FontScale = 0.7f

class CreateVaultActivity : BaseActivity() {

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val microphoneGranted = permissions[Manifest.permission.RECORD_AUDIO] ?: false
        if (!microphoneGranted) {
            Toast.makeText(this, "麦克风权限被拒绝，将无法使用传感器生成高质量密钥", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                AlertDialog.Builder(this)
                    .setTitle("需要存储权限")
                    .setMessage("为了在根目录创建 NebulaLock 文件夹保存密码本，请授予“所有文件访问”权限。")
                    .setPositiveButton("去授权") { _, _ ->
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                        intent.data = Uri.parse("package:$packageName")
                        startActivity(intent)
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }

        val permissionsToRequest = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.RECORD_AUDIO)
        }
        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
        }

        setContent {
            NebulaLockTheme {
                CreateVaultScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateVaultScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var displayName by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var securityQuestion by remember { mutableStateOf("") }
    var securityAnswer by remember { mutableStateOf("") }
    var selectedKdf by remember { mutableStateOf(KdfAlgorithm.PBKDF2_SHA256) }
    var iterations by remember { mutableStateOf("100000") }
    var hideAlgorithm by remember { mutableStateOf(false) }
    var hideIterations by remember { mutableStateOf(false) }
    var isCollecting by remember { mutableStateOf(false) }
    var sensorDataHash by remember { mutableStateOf<ByteArray?>(null) }
    var collectionProgress by remember { mutableStateOf(0f) }
    var useSystemRandom by remember { mutableStateOf(false) }

    val kdfOptions = listOf(
        KdfAlgorithm.PBKDF2_SHA256 to "PBKDF2-SHA256",
        KdfAlgorithm.PBKDF2_SHA512 to "PBKDF2-SHA512"
    )

    // 当系统随机数开关变化时，自动生成随机种子
    LaunchedEffect(useSystemRandom) {
        if (useSystemRandom) {
            sensorDataHash = CryptoHelper.generateSalt(32) // 32字节 = 256位
        } else {
            sensorDataHash = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "创建密码本",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = MaterialTheme.typography.headlineMedium.fontSize * FontScale
            ),
            color = TitleColor
        )

        OutlinedTextField(
            value = displayName,
            onValueChange = { if (it.length <= 20) displayName = it },
            label = {
                Text(
                    "显示名称 (≤20字符)",
                    color = BodyColor,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                    )
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
            ),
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
            value = fileName,
            onValueChange = { newValue ->
                val filtered = newValue.filter { it.isLetterOrDigit() || it == '_' }
                if (filtered.length <= 50) fileName = filtered
            },
            label = {
                Text(
                    "文件名 (英文/数字/下划线)",
                    color = BodyColor,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                    )
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
            ),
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

        // 系统随机数开关
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "使用系统随机数（无需传感器）",
                color = BodyColor,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                )
            )
            Switch(
                checked = useSystemRandom,
                onCheckedChange = { useSystemRandom = it }
            )
        }

        // 传感器采集区域（仅在非系统随机模式下显示）
        if (!useSystemRandom) {
            Button(
                onClick = {
                    if (isCollecting) return@Button
                    scope.launch {
                        isCollecting = true
                        collectionProgress = 0f
                        val job = launch {
                            for (i in 1..30) {
                                delay(100)
                                collectionProgress = i / 30f
                            }
                        }
                        val hash = withContext(Dispatchers.IO) {
                            SensorHelper.collectSensorData(context, durationMs = 3000)
                        }
                        job.cancel()
                        if (hash == null) {
                            Toast.makeText(context, "传感器数据采集失败，请检查麦克风权限或设备是否支持", Toast.LENGTH_SHORT).show()
                            isCollecting = false
                            return@launch
                        }
                        sensorDataHash = hash
                        isCollecting = false
                        collectionProgress = 1f
                    }
                },
                enabled = !isCollecting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = Color.White
                )
            ) {
                Text(
                    if (isCollecting) "采集中..." else "采集传感器数据（3秒）",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                    )
                )
            }

            if (isCollecting) {
                LinearProgressIndicator(
                    progress = { collectionProgress },
                    modifier = Modifier.fillMaxWidth(),
                    color = Accent,
                    trackColor = BodyColor.copy(alpha = 0.3f)
                )
            }

            if (sensorDataHash != null) {
                Text(
                    "✅ 传感器数据已采集",
                    color = Accent,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = MaterialTheme.typography.bodyMedium.fontSize * FontScale
                    )
                )
            }
        } else {
            // 系统随机模式下显示已准备
            if (sensorDataHash != null) {
                Text(
                    "✅ 系统随机数已准备",
                    color = Accent,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = MaterialTheme.typography.bodyMedium.fontSize * FontScale
                    )
                )
            }
        }

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = {
                Text(
                    "二级密钥密码",
                    color = BodyColor,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                    )
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
            ),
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
            value = securityQuestion,
            onValueChange = { securityQuestion = it },
            label = {
                Text(
                    "密保问题（可选）",
                    color = BodyColor,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                    )
                )
            },
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
            ),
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
            value = securityAnswer,
            onValueChange = { securityAnswer = it },
            label = {
                Text(
                    "密保答案（可选）",
                    color = BodyColor,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                    )
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
            ),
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

        var expanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded }
        ) {
            OutlinedTextField(
                value = kdfOptions.find { it.first == selectedKdf }?.second ?: "",
                onValueChange = {},
                readOnly = true,
                label = {
                    Text(
                        "密钥派生算法",
                        color = BodyColor,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                        )
                    )
                },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.menuAnchor(
                    type = MenuAnchorType.PrimaryNotEditable,
                    enabled = true
                ),
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                ),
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
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = CardBg
            ) {
                kdfOptions.forEach { (kdf, name) ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                name,
                                color = TitleColor,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                                )
                            )
                        },
                        onClick = {
                            selectedKdf = kdf
                            expanded = false
                        }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "隐藏派生算法（文件中不记录）",
                color = BodyColor,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                )
            )
            Switch(
                checked = hideAlgorithm,
                onCheckedChange = { hideAlgorithm = it }
            )
        }

        OutlinedTextField(
            value = iterations,
            onValueChange = { iterations = it.filter { char -> char.isDigit() } },
            label = {
                Text(
                    "迭代次数 (默认100000)",
                    color = BodyColor,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                    )
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
            ),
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "隐藏迭代次数（文件中不记录）",
                color = BodyColor,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                )
            )
            Switch(
                checked = hideIterations,
                onCheckedChange = { hideIterations = it }
            )
        }

        Button(
            onClick = {
                if (displayName.isBlank()) {
                    Toast.makeText(context, "请输入显示名称", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (fileName.isBlank()) {
                    Toast.makeText(context, "请输入文件名", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (sensorDataHash == null) {
                    Toast.makeText(context, "请先采集传感器数据或启用系统随机数", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (password.isBlank()) {
                    Toast.makeText(context, "必须设置二级密钥密码", Toast.LENGTH_SHORT).show()
                    return@Button
                }

                val finalQuestion = if (securityQuestion.isNotBlank() && securityAnswer.isNotBlank()) securityQuestion else null
                val finalAnswer = if (finalQuestion != null) securityAnswer else null

                val iter = iterations.toIntOrNull() ?: 100000

                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        try {
                            val filePath = VaultFileHelper.createVault(
                                context = context,
                                displayName = displayName,
                                fileName = fileName,
                                masterKeySeed = sensorDataHash!!,
                                password = password,
                                securityQuestion = finalQuestion,
                                securityAnswer = finalAnswer,
                                kdf = selectedKdf,
                                iterations = iter,
                                hideAlgorithm = hideAlgorithm,
                                hideIterations = hideIterations
                            )
                            filePath
                        } catch (e: Exception) {
                            e.printStackTrace()
                            null
                        }
                    }
                    if (result != null) {
                        Toast.makeText(context, "密码本创建成功！路径：$result", Toast.LENGTH_LONG).show()
                        (context as? CreateVaultActivity)?.finish()
                    } else {
                        Toast.makeText(context, "创建失败，请检查存储权限或重试", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = sensorDataHash != null,
            colors = ButtonDefaults.buttonColors(
                containerColor = Accent,
                contentColor = Color.White
            )
        ) {
            Text(
                "创建密码本",
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * FontScale
                )
            )
        }
    }
}

enum class KdfAlgorithm {
    PBKDF2_SHA256,
    PBKDF2_SHA512
}