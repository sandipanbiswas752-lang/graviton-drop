package com.beamlocal.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot

@Composable
fun DotMatrixRadar(
    isScanning: Boolean,
    peerCount: Int,
    alias: String,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val sharp = RoundedCornerShape(4.dp)

    val transition = rememberInfiniteTransition(label = "radarWave")
    val waveProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(168.dp)
            .background(colors.surface, sharp)
            .border(1.dp, colors.outline, sharp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            val cols = 15
            val rows = 7
            val stepX = size.width / (cols - 1)
            val stepY = size.height / (rows - 1)
            val cx = size.width / 2f
            val cy = size.height / 2f
            val maxDist = hypot(cx, cy).coerceAtLeast(1f)
            val waveDist = waveProgress * maxDist
            val band = maxDist * 0.22f

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val x = c * stepX
                    val y = r * stepY
                    val d = hypot(x - cx, y - cy)
                    val delta = abs(d - waveDist)
                    val intensity = if (isScanning && delta < band) {
                        1f - (delta / band)
                    } else 0f

                    val radius = (1.7f + intensity * 2.4f).dp.toPx()
                    val dotColor = if (intensity > 0.25f) {
                        colors.primary.copy(alpha = 0.28f + intensity * 0.72f)
                    } else {
                        colors.outline.copy(alpha = 0.65f)
                    }
                    drawCircle(color = dotColor, radius = radius, center = Offset(x, y))
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .background(colors.background.copy(alpha = 0.92f), sharp)
                .border(1.dp, if (peerCount > 0) colors.primary else colors.outline, sharp)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = alias.uppercase(),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = colors.onSurface
            )
            Text(
                text = when {
                    peerCount > 0 -> "$peerCount NEARBY DEVICE${if (peerCount > 1) "S" else ""} FOUND"
                    isScanning -> "SCANNING LOCAL WI-FI..."
                    else -> "RADAR STANDBY"
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = if (peerCount > 0) colors.primary else colors.onSurfaceVariant
            )
        }
    }
}