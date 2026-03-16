package com.xywz.nebulalock

import android.os.Bundle
import androidx.activity.compose.setContent
import com.xywz.nebulalock.ui.security.SecurityScreen
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import com.xywz.nebulalock.BaseActivity

class SecurityActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            NebulaLockTheme {
                SecurityScreen()
            }
        }
    }
}