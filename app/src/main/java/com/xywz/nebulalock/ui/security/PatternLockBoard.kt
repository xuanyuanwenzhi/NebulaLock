package com.xywz.nebulalock.ui.security

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.hypot

private val DotIdle = Color(0xFF1E2742)
private val DotSelected = Color(0xFF7C8CFF)
private val DotBorder = Color(0xFF4D5A80)
private val LineColor = DotSelected.copy(alpha = 0.6f)
private val DotRadius = 20f
private val DotCenterRadius = 8f

private const val STAR_HOLLOW = "✧"
private const val STAR_SOLID = "✦"

@Composable
fun PatternLockBoard(
    selected: List<Int>,
    onPatternChanged: (List<Int>) -> Unit,
    onPatternComplete: (List<Int>) -> Unit,
    modifier: Modifier = Modifier
) {
    var size by remember { mutableStateOf(0f) }
    var currentFingerPos by remember { mutableStateOf<Offset?>(null) }

    val glowProgress = remember { mutableStateMapOf<Int, Float>() }
    val scope = rememberCoroutineScope()

    // 为最新添加的点启动闪烁动画
    LaunchedEffect(selected) {
        val lastPoint = selected.lastOrNull()
        if (lastPoint != null) {
            scope.launch {
                // 渐亮
                animate(0f, 1f, animationSpec = tween(200)) { value, _ ->
                    glowProgress[lastPoint] = value
                }
                // 渐暗
                animate(1f, 0f, animationSpec = tween(600)) { value, _ ->
                    glowProgress[lastPoint] = value
                }
                // 最终设为0，确保彻底变回原色
                glowProgress[lastPoint] = 0f
            }
        }
    }

    val points = remember(size) {
        if (size == 0f) emptyList()
        else {
            val step = size / 4
            listOf(
                Offset(step, step),
                Offset(step * 2, step),
                Offset(step * 3, step),
                Offset(step, step * 2),
                Offset(step * 2, step * 2),
                Offset(step * 3, step * 2),
                Offset(step, step * 3),
                Offset(step * 2, step * 3),
                Offset(step * 3, step * 3)
            )
        }
    }

    Canvas(
        modifier = modifier
            .size(300.dp)
            .pointerInput(points) {
                if (points.isEmpty()) return@pointerInput

                val step = points[1].x - points[0].x
                val slop = step * 0.5f

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val mutablePath = selected.toMutableList()

                    val startIdx = findNearestPoint(down.position, points, slop)
                    if (startIdx != -1) {
                        val pointNum = startIdx + 1
                        if (pointNum !in mutablePath) {
                            mutablePath.add(pointNum)
                            onPatternChanged(mutablePath)
                        }
                        currentFingerPos = points[startIdx]
                    } else {
                        currentFingerPos = down.position
                    }

                    down.consume()

                    var isActive = true
                    while (isActive) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { change ->
                            if (change.pressed) {
                                val pos = change.position
                                val nearestIdx = findNearestPoint(pos, points, slop)

                                if (nearestIdx != -1) {
                                    val pointNum = nearestIdx + 1
                                    if (pointNum !in mutablePath) {
                                        mutablePath.add(pointNum)
                                        onPatternChanged(mutablePath)
                                    }
                                    currentFingerPos = points[nearestIdx]
                                } else {
                                    currentFingerPos = pos
                                }
                                change.consume()
                            } else {
                                isActive = false
                            }
                        }
                        if (event.changes.all { !it.pressed }) {
                            isActive = false
                        }
                    }

                    currentFingerPos = null
                    onPatternComplete(mutablePath)
                }
            }
    ) {
        size = this.size.minDimension
        val canvasPoints = points

        // 绘制已固定的连线
        if (selected.size >= 2) {
            for (i in 0 until selected.size - 1) {
                val startIdx = selected[i] - 1
                val endIdx = selected[i + 1] - 1
                if (startIdx in canvasPoints.indices && endIdx in canvasPoints.indices) {
                    drawLine(
                        color = LineColor,
                        start = canvasPoints[startIdx],
                        end = canvasPoints[endIdx],
                        strokeWidth = 8f
                    )
                }
            }
        }

        // 绘制手指与最后一个点之间的临时连线
        if (selected.isNotEmpty() && currentFingerPos != null) {
            val lastIdx = selected.last() - 1
            if (lastIdx in canvasPoints.indices) {
                drawLine(
                    color = LineColor,
                    start = canvasPoints[lastIdx],
                    end = currentFingerPos!!,
                    strokeWidth = 8f
                )
            }
        }

        // 绘制九个星星符号
        canvasPoints.forEachIndexed { index, pos ->
            val pointNum = index + 1
            val isSelected = pointNum in selected
            val progress = glowProgress[pointNum] ?: 0f

            val baseColor = if (isSelected) DotSelected else DotIdle
            val starColor = baseColor.copy(
                red = (baseColor.red + (1f - baseColor.red) * progress * 0.8f).coerceIn(0f, 1f),
                green = (baseColor.green + (1f - baseColor.green) * progress * 0.8f).coerceIn(0f, 1f),
                blue = (baseColor.blue + (1f - baseColor.blue) * progress * 0.8f).coerceIn(0f, 1f)
            )

            val char = if (isSelected) STAR_SOLID else STAR_HOLLOW

            drawIntoCanvas { canvas ->
                val paint = Paint().asFrameworkPaint()
                paint.apply {
                    color = android.graphics.Color.parseColor(starColor.toHexString())
                    textSize = 60f  // 字体翻倍
                    textAlign = android.graphics.Paint.Align.CENTER
                    isAntiAlias = true
                    typeface = android.graphics.Typeface.DEFAULT
                }
                val textBounds = android.graphics.Rect()
                paint.getTextBounds(char, 0, char.length, textBounds)
                val x = pos.x
                val y = pos.y - textBounds.exactCenterY()
                canvas.nativeCanvas.drawText(char, x, y, paint)
            }
        }
    }
}

private fun findNearestPoint(touch: Offset, points: List<Offset>, slop: Float): Int {
    var minDist = Float.MAX_VALUE
    var bestIdx = -1
    points.forEachIndexed { idx, pos ->
        val dist = hypot(touch.x - pos.x, touch.y - pos.y)
        if (dist < minDist) {
            minDist = dist
            bestIdx = idx
        }
    }
    return if (minDist <= slop) bestIdx else -1
}

private fun Color.toHexString(): String {
    return String.format("#%02X%02X%02X%02X",
        (alpha * 255).toInt(),
        (red * 255).toInt(),
        (green * 255).toInt(),
        (blue * 255).toInt()
    )
}