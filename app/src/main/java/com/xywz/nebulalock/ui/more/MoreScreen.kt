package com.xywz.nebulalock.ui.more

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xywz.nebulalock.AboutActivity

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val ButtonColor = Color(0xFF7C8CFF)

@Composable
fun MoreScreen(
    onOpenSettings: () -> Unit,
    onOpenSecurity: () -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 软件安全卡片
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardBg
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "软件安全",
                    style = MaterialTheme.typography.titleLarge,
                    color = TitleColor
                )

                Text(
                    text = "这里可以设置软件锁、生物识别和九宫格密码。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BodyColor
                )

                Button(
                    onClick = onOpenSecurity,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ButtonColor,
                        contentColor = Color.White
                    )
                ) {
                    Text("进入软件安全")
                }
            }
        }

        // 设置入口卡片
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardBg
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "设置入口",
                    style = MaterialTheme.typography.titleLarge,
                    color = TitleColor
                )

                Text(
                    text = "这里放普通设置项。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BodyColor
                )

                Button(
                    onClick = onOpenSettings,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ButtonColor,
                        contentColor = Color.White
                    )
                ) {
                    Text("进入设置")
                }
            }
        }

        // 新增：关于作者卡片
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardBg
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "关于作者",
                    style = MaterialTheme.typography.titleLarge,
                    color = TitleColor
                )

                Text(
                    text = "查看项目开源地址、赞助方式或联系作者。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BodyColor
                )

                Button(
                    onClick = {
                        context.startActivity(Intent(context, AboutActivity::class.java))
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ButtonColor,
                        contentColor = Color.White
                    )
                ) {
                    Text("关于作者")
                }
            }
        }
    }
}