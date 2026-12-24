package moe.chenxy.fiilpods.ui.fiilplus

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text

/**
 * 原版 FIIL+ (F048 / FIIL GS Links) 黑金视觉规范：
 * - 页面底色：#2E2E2E（哑光深灰）
 * - 卡片底色：#121212（黑曜石）
 * - 次级胶囊底色：#171717 / #0B0B0B
 * - 主强调色 / 文字 / 电量环 / 分割线：#DEBB72（香槟金）
 * - 录音主按键：#E03E36（绯红圆点）
 */
object FiilColors {
    val Bg = Color(0xFF2E2E2E)
    val Card = Color(0xFF121212)
    val SurfaceDark = Color(0xFF171717)
    val SurfaceDeep = Color(0xFF0B0B0B)
    val Gold = Color(0xFFDEBB72)
    val GoldBright = Color(0xFFF0D28C)
    val GoldDim = Color(0xFF8C774B)
    val GoldTrack = Color(0xFF3A3426)
    val CardBorder = Color(0xFF2B261C)
    val Red = Color(0xFFE03E36)
    val RedGlow = Color(0x44E03E36)
    val Green = Color(0xFF4CAF50)
    val TextWhite = Color(0xFFF3F3F3)
    val TextMuted = Color(0xFF9A968E)
    val DarkOnGold = Color(0xFF1C1A16)
}

@Composable
fun FiilCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FiilColors.Card)
            .border(BorderStroke(0.5.dp, FiilColors.CardBorder), RoundedCornerShape(10.dp))
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun FiilGoldDivider(
    modifier: Modifier = Modifier,
    alpha: Float = 0.65f,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(FiilColors.Gold.copy(alpha = alpha)),
    )
}

@Composable
fun FiilGoldSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val trackColor = if (checked) FiilColors.Gold else Color(0xFF3A3A3A)
    val thumbColor = if (checked) FiilColors.DarkOnGold else Color(0xFF9E9E9E)
    Box(
        modifier = Modifier
            .width(46.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.4f))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

@Composable
fun FiilSegmentedPill(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(FiilColors.SurfaceDark)
            .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(17.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active) FiilColors.Gold else Color.Transparent)
                    .clickable { onSelect(idx) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) FiilColors.DarkOnGold else FiilColors.Gold,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 复刻原版 F048HomeFragment 中的 SuperCircleView 香槟金环形电量表。
 */
@Composable
fun SuperCircleBatteryRing(
    percent: Int?,
    symbol: String,
    title: String,
    subtitle1: String,
    subtitle2: String? = null,
    modifier: Modifier = Modifier,
) {
    val targetSweep = ((percent ?: 0).coerceIn(0, 100) / 100f) * 360f
    val animatedSweep by animateFloatAsState(
        targetValue = targetSweep,
        animationSpec = tween(durationMillis = 550),
        label = "battery_sweep",
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(96.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(92.dp)) {
                val strokeWidth = 5.5.dp.toPx()
                val inset = strokeWidth / 2f + 2.dp.toPx()
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                val topLeft = Offset(inset, inset)

                // 底轨
                drawArc(
                    color = FiilColors.GoldTrack,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
                // 香槟金进度弧
                if (animatedSweep > 0.5f) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                FiilColors.GoldDim,
                                FiilColors.Gold,
                                FiilColors.GoldBright,
                                FiilColors.Gold,
                            ),
                        ),
                        startAngle = -90f,
                        sweepAngle = animatedSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = symbol,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (percent != null) FiilColors.Gold else FiilColors.GoldDim,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = percent?.let { "$it%" } ?: "--%",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = FiilColors.Gold,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = FiilColors.Gold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle1,
            fontSize = 10.sp,
            color = FiilColors.Gold.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        if (!subtitle2.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle2,
                fontSize = 10.sp,
                color = FiilColors.Gold.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}

/**
 * 复刻原版 F048StyleFragment 中的香槟金 EQ 频响曲线图（LineChartView）。
 */
@Composable
fun EqFrequencyCurveCanvas(
    bands: List<Int>,
    modifier: Modifier = Modifier,
) {
    val safeBands = if (bands.size == 5) bands else listOf(0, 0, 0, 0, 0)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(132.dp),
    ) {
        val padX = 18.dp.toPx()
        val padY = 16.dp.toPx()
        val w = size.width - padX * 2
        val h = size.height - padY * 2
        val midY = padY + h / 2f

        // 水平参考网格线（+6 / 0 / -6 dB）
        listOf(padY, midY, padY + h).forEachIndexed { idx, y ->
            drawLine(
                color = FiilColors.Gold.copy(alpha = if (idx == 1) 0.28f else 0.12f),
                start = Offset(padX, y),
                end = Offset(size.width - padX, y),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val points = safeBands.mapIndexed { idx, db ->
            val x = padX + (w * idx / 4f)
            val norm = (db.coerceIn(-6, 6)) / 6f
            val y = midY - norm * (h * 0.44f)
            Offset(x, y)
        }

        // 平滑贝塞尔曲线路径
        val strokePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.size - 1) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val ctrlX = (p0.x + p1.x) / 2f
                cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
            }
        }

        // 曲线下方金色渐变填充
        val fillPath = Path().apply {
            addPath(strokePath)
            lineTo(points.last().x, padY + h)
            lineTo(points.first().x, padY + h)
            close()
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    FiilColors.Gold.copy(alpha = 0.26f),
                    Color.Transparent,
                ),
                startY = padY,
                endY = padY + h,
            ),
        )

        // 主金色曲线
        drawPath(
            path = strokePath,
            color = FiilColors.Gold,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
        )

        // 节点圆点
        points.forEach { pt ->
            drawCircle(
                color = FiilColors.Card,
                radius = 5.dp.toPx(),
                center = pt,
            )
            drawCircle(
                color = FiilColors.Gold,
                radius = 3.5.dp.toPx(),
                center = pt,
            )
        }
    }
}
