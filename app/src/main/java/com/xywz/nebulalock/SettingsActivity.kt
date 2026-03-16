package com.xywz.nebulalock

import android.os.Bundle
import androidx.activity.compose.setContent
import com.xywz.nebulalock.ui.settings.SettingsScreen
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import com.xywz.nebulalock.BaseActivity

class SettingsActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            NebulaLockTheme {
                SettingsScreen()
            }
        }
    }
}