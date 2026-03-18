package com.xywz.nebulalock

import android.os.Bundle
import com.journeyapps.barcodescanner.CaptureActivity

class ScanActivity : CaptureActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 不需要任何额外代码，扫描框大小在布局中定义
    }
}