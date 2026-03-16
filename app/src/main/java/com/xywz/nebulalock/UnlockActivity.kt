package com.xywz.nebulalock

import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.xywz.nebulalock.storage.AppLockPrefs
import com.xywz.nebulalock.ui.security.PatternLockBoard
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import com.xywz.nebulalock.BaseActivity

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)

class UnlockActivity : BaseActivity() {

    private lateinit var cancellationSignal: CancellationSignal

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!AppLockPrefs.isAppLockEnabled(this) || !AppLockPrefs.hasPattern(this)) {
            openMain()
            return
        }

        val biometricEnabled = AppLockPrefs.isBiometricEnabled(this)
        val biometricAvailable = BiometricManager.from(this)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS

        setContent {
            NebulaLockTheme {
                UnlockScreen(
                    biometricEnabled = biometricEnabled,
                    biometricAvailable = biometricAvailable,
                    onUnlockSuccess = { openMain() },
                    showBiometricPrompt = { showBiometricPrompt { openMain() } }
                )
            }
        }

        if (biometricEnabled && biometricAvailable) {
            window.decorView.post {
                showBiometricPrompt { openMain() }
            }
        }
    }

    private fun showBiometricPrompt(onSuccess: () -> Unit) {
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
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("解锁星榫")
            .setSubtitle("使用指纹或面容继续")
            .setNegativeButtonText("取消")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setConfirmationRequired(false)
            .build()

        prompt.authenticate(promptInfo)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::cancellationSignal.isInitialized && !cancellationSignal.isCanceled) {
            cancellationSignal.cancel()
        }
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}

@Composable
private fun UnlockScreen(
    biometricEnabled: Boolean,
    biometricAvailable: Boolean,
    onUnlockSuccess: () -> Unit,
    showBiometricPrompt: () -> Unit
) {
    val context = LocalContext.current
    var inputPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var message by remember { mutableStateOf("请输入九宫格密码解锁") }
    val showBiometricButton = biometricEnabled && biometricAvailable

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "验证身份",
            style = MaterialTheme.typography.headlineMedium,
            color = TitleColor
        )

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardBg
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = BodyColor
                )

                PatternLockBoard(
                    selected = inputPattern,
                    onPatternChanged = { newPattern ->
                        inputPattern = newPattern
                    },
                    onPatternComplete = { finalPattern ->
                        // 松手后立即验证
                        if (finalPattern.size >= 4) {
                            if (AppLockPrefs.verifyPattern(context, finalPattern)) {
                                onUnlockSuccess()
                            } else {
                                message = "密码错误，请重试"
                                inputPattern = emptyList()
                            }
                        } else {
                            message = "至少连接4个点"
                            inputPattern = emptyList()
                        }
                    }
                )

                // 保留手动解锁按钮（备选）
                Button(
                    onClick = {
                        if (AppLockPrefs.verifyPattern(context, inputPattern)) {
                            onUnlockSuccess()
                        } else {
                            inputPattern = emptyList()
                            message = "密码错误，请重试"
                        }
                    },
                    enabled = inputPattern.size >= 4,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                ) {
                    Text("解锁")
                }

                if (showBiometricButton) {
                    Button(onClick = showBiometricPrompt) {
                        Text("使用生物识别")
                    }
                }
            }
        }
    }
}