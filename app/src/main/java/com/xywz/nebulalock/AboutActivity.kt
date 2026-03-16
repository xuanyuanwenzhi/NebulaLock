package com.xywz.nebulalock

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import kotlinx.coroutines.launch

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)

// 请替换为你的实际链接和邮箱
private const val GITHUB_URL = "https://github.com/xuanyuanwenzhi/NebulaLock"
private const val AFDIAN_URL = "https://ifdian.net/a/xuanyuanwenzhi"
private const val CONTACT_EMAIL = "skyward_sword@163.com"

class AboutActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NebulaLockTheme {
                AboutScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen() {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun openLink(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            scope.launch {
                snackbarHostState.showSnackbar("打开链接失败")
            }
        }
    }

    fun copyEmail(email: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("contact_email", email)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "邮箱已复制", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        containerColor = PageBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("关于作者", color = TitleColor) },
                navigationIcon = {
                    IconButton(onClick = { (context as? AboutActivity)?.finish() }) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "返回", tint = TitleColor)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CardBg)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PageBg)
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // GitHub 卡片（使用 Code 图标代替）
            InfoCard(
                icon = Icons.Outlined.Code,
                title = "GitHub 开源",
                description = "本软件代码已开源，欢迎 Star 和贡献。",
                url = GITHUB_URL,
                buttonText = "打开 GitHub",
                onButtonClick = { openLink(GITHUB_URL) }
            )

            // 爱发电卡片
            InfoCard(
                icon = Icons.Outlined.Favorite,
                title = "赞助作者",
                description = "如果这个软件对你有帮助，可以通过爱发电支持后续维护。",
                url = AFDIAN_URL,
                buttonText = "前往支持",
                onButtonClick = { openLink(AFDIAN_URL) }
            )

            // 联系作者卡片
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Mail, contentDescription = null, tint = Accent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("联系作者", color = TitleColor, style = MaterialTheme.typography.titleMedium)
                    }
                    Text("欢迎通过邮箱反馈问题或建议：", color = BodyColor, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = CONTACT_EMAIL,
                        color = Accent,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.clickable { copyEmail(CONTACT_EMAIL) }
                    )
                    Button(
                        onClick = { copyEmail(CONTACT_EMAIL) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent)
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("复制邮箱")
                    }
                }
            }
        }
    }
}

@Composable
fun InfoCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    url: String,
    buttonText: String,
    onButtonClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = Accent)
                Spacer(modifier = Modifier.width(8.dp))
                Text(title, color = TitleColor, style = MaterialTheme.typography.titleMedium)
            }
            Text(description, color = BodyColor, style = MaterialTheme.typography.bodyMedium)
            Text(url, color = Accent, style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = onButtonClick,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Text(buttonText, color = Color.White)
            }
        }
    }
}