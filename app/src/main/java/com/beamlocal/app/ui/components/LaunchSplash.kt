package com.beamlocal.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beamlocal.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LaunchSplash(onFinished: () -> Unit) {
    val ringSweep = remember { Animatable(0f) }
    val arrowProgress = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            ringSweep.animateTo(270f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        }
        launch {
            delay(180)
            arrowProgress.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        }
        launch {
            delay(360)
            textAlpha.animateTo(1f, animationSpec = tween(380))
        }
        delay(1350)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF111210))
            .clickable(onClick = onFinished)
            .padding(28.dp)
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Canvas(modifier = Modifier.size(116.dp)) {
                val stroke = 5.5.dp.toPx()
                val pad = 16.dp.toPx()
                val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                val topLeft = Offset(pad, pad)

                // Subtle outer reference ring
                drawCircle(
                    color = Color(0xFF2A2C27),
                    radius = size.minDimension / 2f - 4.dp.toPx(),
                    style = Stroke(width = 1.dp.toPx())
                )

                // Animated Warm Paper orbital gravity ring
                drawArc(
                    color = Color(0xFFF4F2EC),
                    startAngle = 0f,
                    sweepAngle = ringSweep.value,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )

                // Animated two-way opposing share arrows (matching the new app icon)
                val p = arrowProgress.value
                if (p > 0.01f) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val halfShaft = size.width * 0.17f
                    val yOffset = 9.dp.toPx()
                    val headProgress = ((p - 0.45f) / 0.55f).coerceIn(0f, 1f)
                    val wing = 7.5.dp.toPx() * headProgress

                    // Top outgoing arrow (->) in Signal Orange
                    val topY = cy - yOffset
                    val topStartX = cx - halfShaft
                    val topEndX = topStartX + (halfShaft * 2f) * p
                    drawLine(
                        color = Color(0xFFFF4F00),
                        start = Offset(topStartX, topY),
                        end = Offset(topEndX, topY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    if (headProgress > 0f) {
                        drawLine(
                            color = Color(0xFFFF4F00),
                            start = Offset(topEndX - wing, topY - wing),
                            end = Offset(topEndX, topY),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color(0xFFFF4F00),
                            start = Offset(topEndX - wing, topY + wing),
                            end = Offset(topEndX, topY),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }

                    // Bottom incoming arrow (<-) in Warm Paper
                    val botY = cy + yOffset
                    val botStartX = cx + halfShaft
                    val botEndX = botStartX - (halfShaft * 2f) * p
                    drawLine(
                        color = Color(0xFFF4F2EC),
                        start = Offset(botStartX, botY),
                        end = Offset(botEndX, botY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    if (headProgress > 0f) {
                        drawLine(
                            color = Color(0xFFF4F2EC),
                            start = Offset(botEndX + wing, botY - wing),
                            end = Offset(botEndX, botY),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color(0xFFF4F2EC),
                            start = Offset(botEndX + wing, botY + wing),
                            end = Offset(botEndX, botY),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }

                    // Top-right Signal Orange orbit dot
                    drawCircle(
                        color = Color(0xFFFF4F00),
                        radius = 4.5.dp.toPx() * p,
                        center = Offset(size.width * 0.72f, size.height * 0.28f)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = "GRAVITON DROP",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                letterSpacing = 3.sp,
                color = Color(0xFFF4F2EC),
                modifier = Modifier.alpha(textAlpha.value)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "FAST OFFLINE TRANSFER",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 2.sp,
                color = Color(0xFF9C998F),
                modifier = Modifier.alpha(textAlpha.value)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
                .alpha(textAlpha.value),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "by",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = Color(0xFF9C998F)
            )
            Image(
                painter = painterResource(id = R.drawable.graviton_labs_logo),
                contentDescription = "Graviton Labs",
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
            )
            Text(
                text = "GRAVITON LABS",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                letterSpacing = 1.5.sp,
                color = Color(0xFFF4F2EC)
            )
        }
    }
}