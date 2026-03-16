package com.xywz.nebulalock

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import java.security.SecureRandom
import java.util.*
import kotlin.math.pow
import androidx.compose.foundation.layout.ExperimentalLayoutApi

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)
private val SuccessColor = Color(0xFF4CAF50)
private val ErrorColor = Color(0xFFE57373)

enum class CharCategory(val displayName: String, val chars: String) {
    DIGITS("数字", "0123456789"),
    LOWERCASE("小写字母", "abcdefghijklmnopqrstuvwxyz"),
    UPPERCASE("大写字母", "ABCDEFGHIJKLMNOPQRSTUVWXYZ"),
    SYMBOLS("符号", "!@#$%^&*()_+-=[]{}|;:,.<>?/`~")
}

data class CrackRate(val name: String, val guessesPerSecond: Double)

private val crackRates = listOf(
    CrackRate("普通 CPU (10亿/秒)", 1e9),
    CrackRate("高端 GPU (1000亿/秒)", 1e11),
    CrackRate("专用 ASIC (10万亿/秒)", 1e13)
)

class RandomGeneratorActivity : BaseActivity() {

    private val secureRandom = SecureRandom()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NebulaLockTheme {
                RandomGeneratorScreen()
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    fun RandomGeneratorScreen() {
        val context = LocalContext.current
        val scrollState = rememberScrollState()

        // 状态
        var length by remember { mutableStateOf(16) }
        var generatedPassword by remember { mutableStateOf("") }
        var generatedUuid by remember { mutableStateOf(UUID.randomUUID().toString()) }
        var selectedCategories by remember { mutableStateOf(mutableSetOf<CharCategory>()) }
        var expandedCategories by remember { mutableStateOf(mutableSetOf<CharCategory>()) }
        // 每个类别的详细字符选择映射
        var categoryCharSelection by remember {
            mutableStateOf(
                CharCategory.entries.associateWith { category ->
                    category.chars.associateWith { true }.toMutableMap()
                }.toMutableMap()
            )
        }
        var selectedRateIndex by remember { mutableStateOf(0) }

        // 计算可用字符集
        val availableChars = remember(selectedCategories, categoryCharSelection) {
            buildString {
                for (category in selectedCategories) {
                    val charMap = categoryCharSelection[category] ?: continue
                    for ((char, selected) in charMap) {
                        if (selected) append(char)
                    }
                }
            }
        }

        // 计算组合数
        val combinations = remember(availableChars.length, length) {
            if (availableChars.isEmpty()) 0.0 else availableChars.length.toDouble().pow(length)
        }

        // 计算破解时间
        val crackTimeString = remember(combinations, selectedRateIndex) {
            if (combinations == 0.0) "无法估算"
            else {
                val rate = crackRates[selectedRateIndex].guessesPerSecond
                val seconds = combinations / rate
                formatDuration(seconds)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PageBg)
                .statusBarsPadding()
                .verticalScroll(scrollState)
                .padding(16.dp)
        ) {
            // 标题 + 返回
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
                    "随机数生成器",
                    color = TitleColor,
                    style = MaterialTheme.typography.headlineMedium
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // 字符集选择区域
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "字符集",
                        color = TitleColor,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    CharCategory.entries.forEach { category ->
                        CategoryRow(
                            category = category,
                            isSelected = selectedCategories.contains(category),
                            isExpanded = expandedCategories.contains(category),
                            charSelection = categoryCharSelection[category] ?: emptyMap(),
                            onToggleCategory = {
                                if (selectedCategories.contains(category)) {
                                    selectedCategories = selectedCategories.toMutableSet().apply { remove(category) }
                                } else {
                                    selectedCategories = selectedCategories.toMutableSet().apply { add(category) }
                                }
                            },
                            onToggleExpand = {
                                if (expandedCategories.contains(category)) {
                                    expandedCategories = expandedCategories.toMutableSet().apply { remove(category) }
                                } else {
                                    expandedCategories = expandedCategories.toMutableSet().apply { add(category) }
                                }
                            },
                            onCharSelectionChange = { char, selected ->
                                val newMap = categoryCharSelection[category]?.toMutableMap() ?: return@CategoryRow
                                newMap[char] = selected
                                categoryCharSelection = categoryCharSelection.toMutableMap().apply {
                                    put(category, newMap)
                                }
                            },
                            onSelectAll = {
                                val newMap = categoryCharSelection[category]?.toMutableMap() ?: return@CategoryRow
                                newMap.replaceAll { _, _ -> true }
                                categoryCharSelection = categoryCharSelection.toMutableMap().apply {
                                    put(category, newMap)
                                }
                            },
                            onDeselectAll = {
                                val newMap = categoryCharSelection[category]?.toMutableMap() ?: return@CategoryRow
                                newMap.replaceAll { _, _ -> false }
                                categoryCharSelection = categoryCharSelection.toMutableMap().apply {
                                    put(category, newMap)
                                }
                            }
                        )
                        if (category != CharCategory.entries.last()) {
                            Divider(color = BodyColor.copy(alpha = 0.2f), modifier = Modifier.padding(vertical = 8.dp))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 长度滑动条
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "长度: $length",
                        color = TitleColor,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = length.toFloat(),
                        onValueChange = { length = it.toInt() },
                        valueRange = 1f..64f,
                        steps = 63,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 破解时间估算
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "暴力破解估算",
                        color = TitleColor,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "组合数: ${if (combinations == 0.0) "无" else String.format("%.2e", combinations)}",
                        color = BodyColor,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("破解速率: ", color = BodyColor)
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                // 显示速率选择对话框
                                showRateSelectionDialog(
                                    context = context,
                                    currentIndex = selectedRateIndex,
                                    onSelected = { index -> selectedRateIndex = index }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Accent)
                        ) {
                            Text(crackRates[selectedRateIndex].name)
                        }
                    }
                    Text(
                        "破解时间: $crackTimeString",
                        color = if (crackTimeString == "无法估算") ErrorColor else SuccessColor,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 生成按钮 & 结果
            Button(
                onClick = {
                    generatedPassword = generateRandomString(availableChars, length)
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = availableChars.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Icon(Icons.Outlined.Shuffle, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("生成随机密码")
            }

            if (generatedPassword.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                ResultCard(
                    label = "生成的密码",
                    value = generatedPassword,
                    onCopy = {
                        copyToClipboard(context, generatedPassword, "密码已复制")
                    }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // UUID 生成器区域
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "UUID 生成器 (v4)",
                        color = TitleColor,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = generatedUuid,
                            color = BodyColor,
                            modifier = Modifier.weight(1f),
                            fontFamily = FontFamily.Monospace
                        )
                        IconButton(
                            onClick = { generatedUuid = UUID.randomUUID().toString() }
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = Accent)
                        }
                        IconButton(
                            onClick = { copyToClipboard(context, generatedUuid, "UUID已复制") }
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "复制", tint = Accent)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    fun CategoryRow(
        category: CharCategory,
        isSelected: Boolean,
        isExpanded: Boolean,
        charSelection: Map<Char, Boolean>,
        onToggleCategory: () -> Unit,
        onToggleExpand: () -> Unit,
        onCharSelectionChange: (Char, Boolean) -> Unit,
        onSelectAll: () -> Unit,
        onDeselectAll: () -> Unit
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleCategory() },
                    colors = CheckboxDefaults.colors(checkedColor = Accent)
                )
                Text(
                    text = category.displayName,
                    color = TitleColor,
                    modifier = Modifier.weight(1f)
                )
                if (isSelected) {
                    IconButton(onClick = onToggleExpand) {
                        Icon(
                            if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (isExpanded) "折叠" else "展开",
                            tint = BodyColor
                        )
                    }
                }
            }
            if (isSelected && isExpanded) {
                // 全选/取消按钮
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = onSelectAll) {
                        Text("全选", color = Accent)
                    }
                    TextButton(onClick = onDeselectAll) {
                        Text("取消全选", color = Accent)
                    }
                }
                // 字符网格（使用 FlowRow 替代 LazyVerticalGrid，避免滚动嵌套问题）
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val chars = category.chars.toList()
                    chars.forEach { char ->
                        val isCharSelected = charSelection[char] ?: false
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (isCharSelected) Accent.copy(alpha = 0.2f) else Color.Transparent,
                            border = if (isCharSelected) null else BorderStroke(1.dp, BodyColor.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .size(40.dp)
                                .clickable { onCharSelectionChange(char, !isCharSelected) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = char.toString(),
                                    color = if (isCharSelected) Accent else BodyColor,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    @Composable
    fun ResultCard(label: String, value: String, onCopy: () -> Unit) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(16.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, color = BodyColor, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = value,
                        color = TitleColor,
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        softWrap = true
                    )
                }
                IconButton(onClick = onCopy) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "复制", tint = Accent)
                }
            }
        }
    }

    private fun generateRandomString(chars: String, length: Int): String {
        if (chars.isEmpty()) return ""
        return (1..length)
            .map { chars[secureRandom.nextInt(chars.length)] }
            .joinToString("")
    }

    private fun copyToClipboard(context: Context, text: String, toastMessage: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("NebulaLock", text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    private fun formatDuration(seconds: Double): String {
        return when {
            seconds < 0 -> "无效"
            seconds < 1 -> "小于1秒"
            seconds < 60 -> String.format("%.1f 秒", seconds)
            seconds < 3600 -> String.format("%.1f 分钟", seconds / 60)
            seconds < 86400 -> String.format("%.1f 小时", seconds / 3600)
            seconds < 31536000 -> String.format("%.1f 天", seconds / 86400)
            seconds < 1e12 -> String.format("%.1f 年", seconds / 31536000)
            else -> "> 1万年"
        }
    }

    private fun showRateSelectionDialog(
        context: Context,
        currentIndex: Int,
        onSelected: (Int) -> Unit
    ) {
        android.app.AlertDialog.Builder(context)
            .setTitle("选择破解速率")
            .setSingleChoiceItems(
                crackRates.map { it.name }.toTypedArray(),
                currentIndex
            ) { dialog, which ->
                onSelected(which)
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }
}