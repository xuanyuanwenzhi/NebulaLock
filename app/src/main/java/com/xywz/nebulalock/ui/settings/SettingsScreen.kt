package com.xywz.nebulalock.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen() {
    val checked = remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "设置",
            style = MaterialTheme.typography.titleLarge
        )

        Text(
            text = "夜间模式（其实用不了）",
            style = MaterialTheme.typography.bodyLarge
        )

        Switch(
            checked = checked.value,
            onCheckedChange = { checked.value = it }
        )

        Text(
            text = "其实这个页面啥也没弄，就是一个占位页面。",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}