package com.beamlocal.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beamlocal.app.core.TransferProgress
import com.beamlocal.app.ui.theme.tactileClickable
import java.util.Locale

@Composable
fun TransferWheelOverlay(
    state: TransferProgress,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }

    LaunchedEffect(state.isActive) {
        if (!state.isActive) expanded = false
    }

    val infiniteTransition = rememberInfiniteTransition(label = "wheelSpin")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spinAngle"
    )

    val animatedProgress by animateFloatAsState(
        targetValue = state.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 130, easing = LinearEasing),
        label = "wheelProgress"
    )

    val accent by animateColorAsState(
        targetValue = if (state.isReceiving) Color(0xFF16A34A) else Color(0xFFDC2626),
        animationSpec = tween(220),
        label = "wheelAccent"
    )

    val pct = if (state.progress >= 0.995f) 100 else (animatedProgress * 100f).toInt().coerceIn(0, 100)
    val label = if (state.isReceiving) "RECEIVING" else "SENDING"

    AnimatedVisibility(
        visible = state.isActive,
        enter = fadeIn(tween(180)) + scaleIn(
            initialScale = 0.78f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
        ),
        exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.78f, animationSpec = tween(160)),
        modifier = modifier
    ) {
        Column(horizontalAlignment = Alignment.End) {
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(150)) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(120)) + shrinkVertically(shrinkTowards = Alignment.Bottom)
            ) {
                Column {
                    Surface(
                        color = colors.surface,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, accent),
                        shadowElevation = 6.dp,
                        modifier = Modifier.widthIn(min = 190.dp, max = 250.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$label ${state.currentIndex}/${state.totalFiles.coerceAtLeast(1)}",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    color = accent
                                )
                                Spacer(Modifier.weight(1f))
                                if (!state.isReceiving) {
                                    Text(
                                        text = "CANCEL",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        color = Color(0xFFDC2626),
                                        modifier = Modifier
                                            .border(1.dp, Color(0xFFDC2626), RoundedCornerShape(3.dp))
                                            .clickable {
                                                expanded = false
                                                onCancel()
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = state.fileName.ifBlank { state.statusText },
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.speedMbps > 0.01f) {
                                Text(
                                    text = String.format(Locale.US, "%.1f MB/s", state.speedMbps),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            Surface(
                color = colors.surface,
                shape = CircleShape,
                border = BorderStroke(1.5.dp, colors.outline),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .size(84.dp)
                    .tactileClickable(pressedScale = 0.93f) { expanded = !expanded }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.size(72.dp)) {
                        val strokePx = 5.dp.toPx()
                        val pad = strokePx / 2f + 2.dp.toPx()
                        val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                        val topLeft = Offset(pad, pad)

                        drawArc(
                            color = colors.outline.copy(alpha = 0.45f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx)
                        )

                        drawArc(
                            color = accent.copy(alpha = 0.35f),
                            startAngle = spinAngle,
                            sweepAngle = 95f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )

                        val sweep = (animatedProgress * 360f).coerceAtLeast(18f)
                        drawArc(
                            color = accent,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "$pct%",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = colors.onSurface
                        )
                        Text(
                            text = label,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 7.5.sp,
                            letterSpacing = 0.4.sp,
                            color = accent
                        )
                    }
                }
            }
        }
    }
}