package com.xywz.nebulalock

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.zxing.integration.android.IntentIntegrator
import com.google.zxing.integration.android.IntentResult
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import kotlinx.coroutines.delay
import java.util.UUID

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)
private val SuccessColor = Color(0xFF4CAF50)
private val ErrorColor = Color(0xFFE57373)

data class TwoFactorAccount(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val secret: String, // Base32 密钥
    val algorithm: String = "SHA1",
    val digits: Int = 6,
    val period: Int = 30
)

class TwoFactorActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NebulaLockTheme {
                TwoFactorScreen()
            }
        }
    }
}

@Composable
fun TwoFactorScreen() {
    val context = LocalContext.current
    var accounts by remember { mutableStateOf(TotpManager.loadAccounts(context)) }
    var tempSecret by remember { mutableStateOf("") }
    var tempCode by remember { mutableStateOf<String?>(null) }
    var currentTime by remember { mutableStateOf(System.currentTimeMillis()) }
    var showAddDialog by remember { mutableStateOf(false) }

    // 每秒刷新时间
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            currentTime = System.currentTimeMillis()
        }
    }

    // 临时密钥变化时更新验证码
    LaunchedEffect(tempSecret, currentTime) {
        if (tempSecret.isNotBlank()) {
            tempCode = TotpManager.generateTotp(tempSecret, currentTime)
        } else {
            tempCode = null
        }
    }

    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    // 扫码结果回调
    val scanQrLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val intentResult = IntentIntegrator.parseActivityResult(result.resultCode, result.data)
        if (intentResult != null && intentResult.contents != null) {
            val scanned = intentResult.contents
            val parsed = TotpManager.parseUri(scanned)
            if (parsed != null) {
                val (name, secret) = parsed
                val newAccount = TwoFactorAccount(name = name!!, secret = secret!!)
                accounts = accounts + newAccount
                TotpManager.saveAccounts(context, accounts)
                Toast.makeText(context, "已添加账户: $name", Toast.LENGTH_SHORT).show()
            } else {
                tempSecret = scanned.replace(" ", "").uppercase()
                Toast.makeText(context, "已填入临时密钥", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 权限请求回调
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            // 权限已授予，启动自定义扫码 Activity
            val integrator = IntentIntegrator(context as TwoFactorActivity).apply {
                captureActivity = ScanActivity::class.java
                setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                setPrompt("将二维码放入框内")
                setCameraId(0)
                setBeepEnabled(false)
                setBarcodeImageEnabled(false)
            }
            scanQrLauncher.launch(integrator.createScanIntent())
        } else {
            Toast.makeText(context, "需要相机权限才能扫码", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .statusBarsPadding()
            .padding(16.dp)
    ) {
        // 标题栏
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(
                Icons.Outlined.ArrowBack,
                contentDescription = "返回",
                tint = TitleColor,
                modifier = Modifier
                    .size(24.dp)
                    .clickable { (context as? TwoFactorActivity)?.finish() }
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text("2FA 生成器", color = TitleColor, style = MaterialTheme.typography.headlineMedium)
        }

        Spacer(Modifier.height(16.dp))

        // 临时计算卡片
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("临时计算", color = TitleColor, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))

                // 密钥输入行
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = tempSecret,
                        onValueChange = { tempSecret = it.replace(" ", "").uppercase() },
                        label = { Text("Base32 密钥", color = BodyColor) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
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
                    // 粘贴按钮
                    IconButton(
                        onClick = {
                            val clip = clipboard.primaryClip
                            if (clip != null && clip.itemCount > 0) {
                                val pasted = clip.getItemAt(0).text.toString()
                                tempSecret = pasted.replace(" ", "").uppercase()
                            } else {
                                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.ContentPaste, contentDescription = "粘贴", tint = Accent)
                    }
                    // 扫码按钮
                    IconButton(
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                // 权限已授予，启动自定义扫码 Activity
                                val integrator = IntentIntegrator(context as TwoFactorActivity).apply {
                                    captureActivity = ScanActivity::class.java
                                    setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                                    setPrompt("将二维码放入框内")
                                    setCameraId(0)
                                    setBeepEnabled(false)
                                    setBarcodeImageEnabled(false)
                                }
                                scanQrLauncher.launch(integrator.createScanIntent())
                            } else {
                                // 请求权限
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "扫码", tint = Accent)
                    }
                }

                // 验证码显示
                if (tempCode != null) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = CardBg.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "当前验证码:",
                                color = BodyColor,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = tempCode!!,
                                color = Accent,
                                style = MaterialTheme.typography.headlineSmall,
                                fontFamily = FontFamily.Monospace
                            )
                            IconButton(
                                onClick = {
                                    val clip = ClipData.newPlainText("2FA Code", tempCode)
                                    clipboard.setPrimaryClip(clip)
                                    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "复制", tint = Accent)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 账户列表
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("已保存的账户", color = TitleColor, style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = { showAddDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                modifier = Modifier.height(36.dp)
            ) {
                Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("添加")
            }
        }

        Spacer(Modifier.height(8.dp))

        if (accounts.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("暂无账户，点击添加", color = BodyColor)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(accounts, key = { it.id }) { account ->
                    AccountItem(
                        account = account,
                        currentTime = currentTime,
                        onDelete = {
                            accounts = accounts.filter { it.id != account.id }
                            TotpManager.saveAccounts(context, accounts)
                        }
                    )
                }
            }
        }
    }

    // 添加账户对话框
    if (showAddDialog) {
        AddAccountDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, secret ->
                val newAccount = TwoFactorAccount(name = name, secret = secret)
                accounts = accounts + newAccount
                TotpManager.saveAccounts(context, accounts)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun AccountItem(account: TwoFactorAccount, currentTime: Long, onDelete: () -> Unit) {
    val code = remember(account, currentTime) {
        TotpManager.generateTotp(account.secret, currentTime, account.algorithm, account.digits, account.period)
    }
    val remainingSeconds = remember(account, currentTime) {
        val step = currentTime / 1000 / account.period
        val nextStep = (step + 1) * account.period * 1000L
        ((nextStep - currentTime) / 1000).toInt().coerceIn(0, account.period)
    }
    val context = LocalContext.current
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = CardBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(account.name, color = TitleColor, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (code != null) code else "无效密钥",
                    color = if (code != null) Accent else ErrorColor,
                    style = MaterialTheme.typography.headlineSmall,
                    fontFamily = FontFamily.Monospace
                )
            }
            // 倒计时
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { remainingSeconds / account.period.toFloat() },
                    modifier = Modifier.size(40.dp),
                    color = Accent,
                    trackColor = BodyColor.copy(alpha = 0.2f)
                )
                Text(
                    "$remainingSeconds",
                    color = BodyColor,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            // 复制按钮
            IconButton(
                onClick = {
                    code?.let {
                        val clip = ClipData.newPlainText("2FA Code", it)
                        clipboard.setPrimaryClip(clip)
                        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                    }
                }
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "复制", tint = Accent)
            }
            // 删除按钮
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = "删除", tint = ErrorColor)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddAccountDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text("添加账户", color = TitleColor) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("账户名称", color = BodyColor) },
                    singleLine = true,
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
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it.replace(" ", "").uppercase() },
                    label = { Text("密钥 (Base32)", color = BodyColor) },
                    singleLine = true,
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
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isNotBlank() && secret.isNotBlank()) {
                        onAdd(name, secret)
                    } else {
                        Toast.makeText(context, "请填写完整", Toast.LENGTH_SHORT).show()
                    }
                },
                enabled = name.isNotBlank() && secret.isNotBlank()
            ) {
                Text("添加", color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = BodyColor)
            }
        }
    )
}