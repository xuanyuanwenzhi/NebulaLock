package com.xywz.nebulalock

import android.content.Intent
import android.os.Bundle
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.xywz.nebulalock.storage.AppLockPrefs   // 👈 新增导入
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

class SplashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1. 创建根布局（FrameLayout）：黑色背景 + 叠加星空+图片+文字
        val rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // 2. 添加动态星空背景（层级最底层）
        val starsView = StarsView(this)
        rootLayout.addView(starsView, 0)

        // 3. 添加星星图片（star_yellow.png）
        val starImage = ImageView(this).apply {
            setImageResource(R.drawable.star_yellow)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = FrameLayout.LayoutParams(200.dp2px(), 200.dp2px()).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = 120.dp2px()
            }
        }
        rootLayout.addView(starImage)

        // 4. 添加文字：星榫（star_name）
        val textStar = TextView(this).apply {
            text = getString(R.string.star_name)
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = (120 + 200 + 16).dp2px()
            }
        }
        rootLayout.addView(textStar)

        // 5. 添加文字：NebulaLock（nebulalock_name）
        val textNebula = TextView(this).apply {
            text = getString(R.string.nebulalock_name)
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = (120 + 200 + 16 + 30).dp2px()
            }
        }
        rootLayout.addView(textNebula)

        // 6. 添加文字：星图万千，唯榫能扣（chinese_tagline）
        val textChinese = TextView(this).apply {
            text = getString(R.string.chinese_tagline)
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = (120 + 200 + 16 + 30 + 30).dp2px()
            }
        }
        rootLayout.addView(textChinese)

        // 7. 添加文字：A thousand stars...（english_tagline）
        val textEnglish = TextView(this).apply {
            text = getString(R.string.english_tagline)
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = (120 + 200 + 16 + 30 + 30 + 25).dp2px()
            }
        }
        rootLayout.addView(textEnglish)

        setContentView(rootLayout)

        // 8. 延时 2 秒后根据软件锁状态跳转
        lifecycleScope.launch {
            delay(2000)
            val intent = if (AppLockPrefs.isAppLockEnabled(this@SplashActivity) &&
                AppLockPrefs.hasPattern(this@SplashActivity)) {
                Intent(this@SplashActivity, UnlockActivity::class.java)
            } else {
                Intent(this@SplashActivity, MainActivity::class.java)
            }
            startActivity(intent)
            finish()
        }
    }

    // 自定义星空背景 View（保持不变）
    class StarsView(context: android.content.Context) : View(context) {
        private val paint = Paint().apply {
            color = Color.WHITE
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        private val maxStars = 100
        private val stars = mutableListOf<Star>()

        data class Star(
            val x: Float,
            val y: Float,
            val size: Float,
            var alpha: Int,
            val isTwinkle: Boolean
        )

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            stars.clear()
            repeat(maxStars) {
                val isTwinkle = Random.nextFloat() < 0.3f
                stars.add(
                    Star(
                        x = Random.nextFloat() * width,
                        y = Random.nextFloat() * height,
                        size = Random.nextFloat() * 2 + 1,
                        alpha = if (isTwinkle) Random.nextInt(150, 255) else 255,
                        isTwinkle = isTwinkle
                    )
                )
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            stars.forEachIndexed { index, star ->
                paint.alpha = star.alpha
                canvas.drawCircle(star.x, star.y, star.size, paint)

                if (star.isTwinkle) {
                    star.alpha += if (star.alpha < 255) 1 else -1
                    if (star.alpha < 100) star.alpha = 100
                    if (star.alpha > 255) star.alpha = 255
                }

                val newStar = star.copy(
                    x = star.x + Random.nextFloat() * 0.3f - 0.15f,
                    y = star.y + Random.nextFloat() * 0.3f - 0.15f
                )
                stars[index] = newStar
            }
            postInvalidateDelayed(20)
        }
    }

    private fun Int.dp2px(): Int {
        val density = resources.displayMetrics.density
        return (this * density + 0.5f).toInt()
    }
}