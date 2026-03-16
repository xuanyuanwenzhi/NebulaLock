package com.xywz.nebulalock

import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.xywz.nebulalock.storage.SettingsPrefs

abstract class BaseActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyScreenSecureFlag()
    }

    override fun onResume() {
        super.onResume()
        applyScreenSecureFlag()
    }

    private fun applyScreenSecureFlag() {
        if (SettingsPrefs.isScreenSecureEnabled(this)) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}