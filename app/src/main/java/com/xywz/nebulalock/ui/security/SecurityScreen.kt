package com.xywz.nebulalock.ui.security

import android.app.Activity
import android.content.Intent
import androidx.biometric.BiometricManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xywz.nebulalock.storage.AppLockPrefs
import com.xywz.nebulalock.storage.SettingsPrefs

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)

private enum class PatternStage {
    NONE,
    FIRST_INPUT,
    CONFIRM_INPUT
}

@Composable
fun SecurityScreen() {
    val context = LocalContext.current

    var appLockEnabled by remember { mutableStateOf(AppLockPrefs.isAppLockEnabled(context)) }
    var biometricEnabled by remember { mutableStateOf(AppLockPrefs.isBiometricEnabled(context)) }
    var hasPattern by remember { mutableStateOf(AppLockPrefs.hasPattern(context)) }

    var showPatternSetup by remember { mutableStateOf(false) }

    val biometricAvailable = remember {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
    }

    if (showPatternSetup) {
        PatternSetupScreen(
            onComplete = { success ->
                showPatternSetup = false
                if (success) {
                    hasPattern = AppLockPrefs.hasPattern(context)
                    appLockEnabled = AppLockPrefs.isAppLockEnabled(context)
                    biometricEnabled = AppLockPrefs.isBiometricEnabled(context)
                }
            }
        )
    } else {
        SecurityMainContent(
            appLockEnabled = appLockEnabled,
            onAppLockEnabledChange = { enabled ->
                if (hasPattern) {
                    appLockEnabled = enabled
                    AppLockPrefs.setAppLockEnabled(context, enabled)
                    if (!enabled) {
                        biometricEnabled = false
                        AppLockPrefs.setBiometricEnabled(context, false)
                    }
                }
            },
            biometricEnabled = biometricEnabled,
            onBiometricEnabledChange = { enabled ->
                if (appLockEnabled && hasPattern && biometricAvailable) {
                    biometricEnabled = enabled
                    AppLockPrefs.setBiometricEnabled(context, enabled)
                }
            },
            hasPattern = hasPattern,
            onSetupPattern = { showPatternSetup = true },
            onClearPattern = {
                AppLockPrefs.clearAll(context)
                appLockEnabled = false
                biometricEnabled = false
                hasPattern = false
            },
            biometricAvailable = biometricAvailable
        )
    }
}

@Composable
private fun SecurityMainContent(
    appLockEnabled: Boolean,
    onAppLockEnabledChange: (Boolean) -> Unit,
    biometricEnabled: Boolean,
    onBiometricEnabledChange: (Boolean) -> Unit,
    hasPattern: Boolean,
    onSetupPattern: () -> Unit,
    onClearPattern: () -> Unit,
    biometricAvailable: Boolean
) {
    val context = LocalContext.current
    var message by remember { mutableStateOf("先设置九宫格密码，再开启软件锁。") }
    var screenSecureEnabled by remember { mutableStateOf(SettingsPrefs.isScreenSecureEnabled(context)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "软件安全",
            style = MaterialTheme.typography.headlineMedium,
            color = TitleColor
        )

        // 软件锁卡片
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardBg
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "软件锁",
                    style = MaterialTheme.typography.titleLarge,
                    color = TitleColor
                )

                Text(
                    text = if (hasPattern) "已经设置九宫格密码，可直接开启软件锁。" else "还没有设置九宫格密码。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BodyColor
                )

                Switch(
                    checked = appLockEnabled,
                    onCheckedChange = onAppLockEnabledChange
                )

                Button(
                    onClick = onSetupPattern,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                ) {
                    Text(if (hasPattern) "修改九宫格密码" else "设置九宫格密码")
                }

                if (hasPattern) {
                    Button(
                        onClick = onClearPattern
                    ) {
                        Text("清除密码")
                    }
                }
            }
        }

        // 生物识别卡片
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardBg
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "生物识别（指纹 / 面容）",
                    style = MaterialTheme.typography.titleLarge,
                    color = TitleColor
                )

                Text(
                    text = if (biometricAvailable)
                        "设备支持生物识别，可以用于快速解锁。"
                    else
                        "当前设备未检测到可用的生物识别。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BodyColor
                )

                Switch(
                    checked = biometricEnabled,
                    onCheckedChange = onBiometricEnabledChange,
                    enabled = appLockEnabled && hasPattern && biometricAvailable
                )
            }
        }

        // 防截屏卡片
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardBg
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "防截屏模式",
                    style = MaterialTheme.typography.titleLarge,
                    color = TitleColor
                )

                Text(
                    text = if (screenSecureEnabled)
                        "已开启：禁止截图，后台预览模糊"
                    else
                        "未开启：允许截图，后台正常显示",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BodyColor
                )

                Switch(
                    checked = screenSecureEnabled,
                    onCheckedChange = { enabled ->
                        // 更新存储状态
                        SettingsPrefs.setScreenSecureEnabled(context, enabled)
                        // 重启当前 Activity 使设置立即生效
                        val intent = Intent(context, context::class.java)
                        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        (context as? Activity)?.finish()
                    }
                )
            }
        }

        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = BodyColor
        )
    }
}

@Composable
private fun PatternSetupScreen(
    onComplete: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var stage by remember { mutableStateOf(PatternStage.FIRST_INPUT) }
    var firstPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var currentPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var message by remember { mutableStateOf("请设置九宫格密码（至少4个点）") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Text(
                text = when (stage) {
                    PatternStage.FIRST_INPUT -> "设置密码 - 第一步"
                    PatternStage.CONFIRM_INPUT -> "设置密码 - 确认"
                    PatternStage.NONE -> ""
                },
                style = MaterialTheme.typography.headlineMedium,
                color = TitleColor
            )

            PatternLockBoard(
                selected = currentPattern,
                onPatternChanged = { newPattern ->
                    currentPattern = newPattern
                },
                onPatternComplete = {}
            )

            Text(
                text = message,
                color = BodyColor,
                style = MaterialTheme.typography.bodyMedium
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        when (stage) {
                            PatternStage.FIRST_INPUT -> {
                                if (currentPattern.size < 4) {
                                    message = "至少连接 4 个点。"
                                } else {
                                    firstPattern = currentPattern
                                    currentPattern = emptyList()
                                    stage = PatternStage.CONFIRM_INPUT
                                    message = "请再次输入相同的九宫格密码。"
                                }
                            }
                            PatternStage.CONFIRM_INPUT -> {
                                if (currentPattern == firstPattern && currentPattern.size >= 4) {
                                    AppLockPrefs.savePattern(context, currentPattern)
                                    AppLockPrefs.setAppLockEnabled(context, true)
                                    onComplete(true)
                                } else {
                                    currentPattern = emptyList()
                                    message = "两次输入不一致，请重新输入。"
                                }
                            }
                            PatternStage.NONE -> {}
                        }
                    },
                    enabled = currentPattern.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                ) {
                    Text(if (stage == PatternStage.FIRST_INPUT) "下一步" else "完成")
                }

                Button(
                    onClick = {
                        onComplete(false)
                    }
                ) {
                    Text("取消")
                }
            }
        }
    }
}