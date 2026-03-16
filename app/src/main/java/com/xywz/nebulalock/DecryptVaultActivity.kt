package com.xywz.nebulalock

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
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
import androidx.core.content.ContextCompat
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import kotlinx.coroutines.*
import com.xywz.nebulalock.BaseActivity

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)

class DecryptVaultActivity : BaseActivity() {

    private lateinit var vaultInfo: VaultInfo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val filePath = intent.getStringExtra("file_path") ?: run {
            Toast.makeText(this, "未找到文件信息", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val file = java.io.File(filePath)
        vaultInfo = VaultFileHelper.parseVaultFile(file) ?: run {
            Toast.makeText(this, "文件解析失败", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            NebulaLockTheme {
                DecryptVaultScreen(vaultInfo)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecryptVaultScreen(vaultInfo: VaultInfo) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var password by remember { mutableStateOf("") }
    var selectedAlgorithm by remember { mutableStateOf(
        when (vaultInfo.algorithm) {
            "PBKDF2-HMAC-SHA256" -> KdfAlgorithm.PBKDF2_SHA256
            "PBKDF2-HMAC-SHA512" -> KdfAlgorithm.PBKDF2_SHA512
            else -> KdfAlgorithm.PBKDF2_SHA256
        }
    ) }
    var iterations by remember { mutableStateOf(vaultInfo.iterations?.toString() ?: "100000") }
    var isDecrypting by remember { mutableStateOf(false) }

    val algorithmOptions = listOf(
        KdfAlgorithm.PBKDF2_SHA256 to "PBKDF2-SHA256",
        KdfAlgorithm.PBKDF2_SHA512 to "PBKDF2-SHA512"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .statusBarsPadding()  // 避免状态栏遮挡
            .padding(20.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "解密密码本",
            style = MaterialTheme.typography.headlineMedium,
            color = TitleColor
        )

        Surface(
            shape = MaterialTheme.shapes.medium,
            color = CardBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = vaultInfo.displayName,
                style = MaterialTheme.typography.titleLarge,
                color = TitleColor,
                modifier = Modifier.padding(16.dp)
            )
        }

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("二级密钥密码", color = BodyColor) },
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

        var algorithmExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = algorithmExpanded,
            onExpandedChange = { algorithmExpanded = !algorithmExpanded }
        ) {
            OutlinedTextField(
                value = algorithmOptions.find { it.first == selectedAlgorithm }?.second ?: "",
                onValueChange = {},
                readOnly = true,
                label = { Text("密钥派生算法", color = BodyColor) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = algorithmExpanded) },
                modifier = Modifier.menuAnchor(
                    type = MenuAnchorType.PrimaryNotEditable,
                    enabled = !vaultInfo.hasAlgorithm
                ),
                enabled = !vaultInfo.hasAlgorithm,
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
                expanded = algorithmExpanded,
                onDismissRequest = { algorithmExpanded = false },
                containerColor = CardBg
            ) {
                algorithmOptions.forEach { (algo, name) ->
                    DropdownMenuItem(
                        text = { Text(name, color = TitleColor) },
                        onClick = {
                            selectedAlgorithm = algo
                            algorithmExpanded = false
                        }
                    )
                }
            }
        }

        OutlinedTextField(
            value = iterations,
            onValueChange = { iterations = it.filter { char -> char.isDigit() } },
            label = { Text("迭代次数", color = BodyColor) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            enabled = !vaultInfo.hasIterations,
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

        Button(
            onClick = {
                if (password.isBlank()) {
                    Toast.makeText(context, "请输入密码", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                val iter = iterations.toIntOrNull() ?: 100000
                scope.launch {
                    isDecrypting = true
                    val masterKey = withContext(Dispatchers.IO) {
                        try {
                            verifyPasswordAndGetMasterKey(vaultInfo.filePath, password, selectedAlgorithm, iter)
                        } catch (e: Exception) {
                            e.printStackTrace()
                            null
                        }
                    }
                    isDecrypting = false
                    if (masterKey != null) {
                        Toast.makeText(context, "解密成功", Toast.LENGTH_SHORT).show()
                        // 跳转到内容页面
                        val intent = Intent(context, VaultContentActivity::class.java).apply {
                            putExtra("file_path", vaultInfo.filePath)
                            putExtra("master_key", CryptoHelper.toBase64(masterKey))
                        }
                        context.startActivity(intent)
                        (context as? DecryptVaultActivity)?.finish()
                    } else {
                        Toast.makeText(context, "密码错误或解密失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isDecrypting,
            colors = ButtonDefaults.buttonColors(
                containerColor = Accent,
                contentColor = Color.White
            )
        ) {
            Text(if (isDecrypting) "解密中..." else "解密")
        }
    }
}

private fun verifyPasswordAndGetMasterKey(
    filePath: String,
    password: String,
    algorithm: KdfAlgorithm,
    iterations: Int
): ByteArray? {
    val file = java.io.File(filePath)
    val content = file.readText()
    val json = org.json.JSONObject(content)

    val salt = CryptoHelper.fromBase64(json.getString("passwordSalt"))
    val masterKeyIv = CryptoHelper.fromBase64(json.getString("masterKeyIv"))
    val encryptedMasterKey = CryptoHelper.fromBase64(json.getString("encryptedMasterKey"))

    val derivedKey = when (algorithm) {
        KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(password, salt, iterations, "PBKDF2WithHmacSHA256")
        KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(password, salt, iterations, "PBKDF2WithHmacSHA512")
    }

    return try {
        CryptoHelper.decryptAesGcm(encryptedMasterKey, derivedKey, masterKeyIv)
    } catch (e: Exception) {
        null
    }
}