package com.beamlocal.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.tactileClickable
import kotlin.math.abs
import kotlin.math.hypot

@Composable
fun DotMatrixRadar(
    isScanning: Boolean,
    peerCount: Int,
    alias: String,
    modifier: Modifier = Modifier,
    peers: List<PeerDevice> = emptyList(),
    connectingPeerId: String? = null,
    isHostingDirect: Boolean = false,
    isBleScanning: Boolean = false,
    onPeerClick: (PeerDevice) -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val count = if (peers.isNotEmpty()) peers.size else peerCount
    val activeRadar = isScanning || isHostingDirect || isBleScanning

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
    val ringProgress by transition.animateFloat(
        initialValue = 0.15f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring"
    )

    val boxHeight = if (peers.isNotEmpty()) 222.dp else 188.dp
    val borderAccent = when {
        isHostingDirect -> Color(0xFF2563EB).copy(alpha = 0.7f)
        count > 0 -> colors.primary.copy(alpha = 0.65f)
        else -> colors.outline
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(boxHeight)
            .clip(CraftShapes.Card)
            .background(colors.surface, CraftShapes.Card)
            .border(1.2.dp, borderAccent, CraftShapes.Card)
    ) {
        val waveTint = if (isHostingDirect) Color(0xFF2563EB) else colors.primary

        Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            val cols = 15
            val rows = 8
            val stepX = size.width / (cols - 1)
            val stepY = size.height / (rows - 1)
            val cx = size.width / 2f
            val cy = size.height / 2f
            val maxDist = hypot(cx, cy).coerceAtLeast(1f)
            val waveDist = waveProgress * maxDist
            val band = maxDist * 0.24f

            if (activeRadar) {
                val ringRadius = (size.minDimension * 0.56f) * ringProgress
                val ringAlpha = ((1f - ringProgress) * 0.35f).coerceIn(0f, 0.35f)
                drawCircle(
                    color = waveTint.copy(alpha = ringAlpha),
                    radius = ringRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.6.dp.toPx())
                )
            }

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val x = c * stepX
                    val y = r * stepY
                    val d = hypot(x - cx, y - cy)
                    val delta = abs(d - waveDist)
                    val intensity = if (activeRadar && delta < band) {
                        1f - (delta / band)
                    } else 0f

                    val radius = (1.5f + intensity * 2.3f).dp.toPx()
                    val dotColor = if (intensity > 0.22f) {
                        waveTint.copy(alpha = 0.24f + intensity * 0.70f)
                    } else {
                        colors.outline.copy(alpha = 0.55f)
                    }
                    drawCircle(color = dotColor, radius = radius, center = Offset(x, y))
                }
            }
        }

        if (peers.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(colors.background.copy(alpha = 0.94f), CraftShapes.Card)
                    .border(1.dp, if (activeRadar) waveTint.copy(alpha = 0.55f) else colors.outline, CraftShapes.Card)
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(waveTint.copy(alpha = 0.12f), CircleShape)
                        .border(1.dp, waveTint.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = CraftIcons.Phone,
                        contentDescription = null,
                        tint = waveTint,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    text = alias.uppercase(),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        isHostingDirect -> "BROADCASTING OFFLINE DIRECT..."
                        isBleScanning && isScanning -> "SCANNING WI-FI + OFFLINE DIRECT..."
                        isBleScanning -> "SCANNING OFFLINE DIRECT (BLE)..."
                        isScanning -> "SCANNING LOCAL WI-FI..."
                        else -> "TAP RECEIVE OFFLINE OR JOIN WI-FI"
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.8.sp,
                    color = if (activeRadar) waveTint else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .background(colors.background.copy(alpha = 0.92f), CraftShapes.Pill)
                        .border(1.dp, colors.outline, CraftShapes.Pill)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(waveTint, CircleShape)
                    )
                    Text(
                        text = "${peers.size} NEARBY · TAP A PHONE TO SHARE",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = colors.onSurface
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    peers.forEachIndexed { idx, peer ->
                        RadarPhoneAvatarNode(
                            peer = peer,
                            index = idx,
                            isConnecting = connectingPeerId == peer.deviceId,
                            onClick = { onPeerClick(peer) }
                        )
                    }
                }

                Text(
                    text = "YOU: $alias",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RadarPhoneAvatarNode(
    peer: PeerDevice,
    index: Int,
    isConnecting: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var appeared by remember(peer.deviceId) { mutableStateOf(false) }
    LaunchedEffect(peer.deviceId) { appeared = true }

    val popScale by animateFloatAsState(
        targetValue = if (appeared) 1f else 0.55f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "peerPop"
    )

    val bobTransition = rememberInfiniteTransition(label = "peerBob_$index")
    val bobOffsetY by bobTransition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1650 + (index % 3) * 240, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bobY"
    )
    val pulseScale by bobTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseScale"
    )
    val pulseAlpha by bobTransition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseAlpha"
    )

    val isBleOnly = peer.isDirectHotspot && peer.ip.isBlank()
    val readyAccent = when {
        peer.isTrusted && peer.ip.isNotBlank() -> Color(0xFF16A34A)
        isBleOnly -> Color(0xFF2563EB)
        else -> colors.primary
    }
    val accent by animateColorAsState(
        targetValue = if (peer.isReady) readyAccent else colors.onSurfaceVariant,
        animationSpec = tween(220),
        label = "nodeAccent"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .widthIn(min = 98.dp, max = 128.dp)
            .graphicsLayer {
                scaleX = popScale
                scaleY = popScale
                translationY = bobOffsetY.dp.toPx()
            }
            .tactileClickable(pressedScale = 0.91f, onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier.size(68.dp),
            contentAlignment = Alignment.Center
        ) {
            if (peer.isReady) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                            alpha = pulseAlpha
                        }
                        .background(accent, CircleShape)
                )
            }
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .background(colors.background, CircleShape)
                    .border(2.dp, accent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CraftIcons.Phone,
                    contentDescription = peer.alias,
                    tint = accent,
                    modifier = Modifier.size(26.dp)
                )
            }

            if (peer.isTrusted && peer.isReady && peer.ip.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(20.dp)
                        .background(Color(0xFF16A34A), CircleShape)
                        .border(1.5.dp, colors.surface, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = CraftIcons.Check,
                        contentDescription = "Connected",
                        tint = Color.White,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        Text(
            text = peer.alias,
            fontWeight = FontWeight.Bold,
            fontSize = 11.5.sp,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .background(colors.background.copy(alpha = 0.94f), CraftShapes.Pill)
                .border(1.dp, accent.copy(alpha = 0.55f), CraftShapes.Pill)
                .padding(horizontal = 9.dp, vertical = 3.dp)
        )

        Spacer(Modifier.height(3.dp))

        Text(
            text = when {
                isConnecting && isBleOnly -> "JOINING..."
                isConnecting -> "ASKING..."
                !peer.isReady -> "STANDBY"
                isBleOnly -> "DIRECT · JOIN"
                peer.isTrusted -> "TAP TO SEND"
                else -> "TAP TO CONNECT"
            },
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 8.5.sp,
            color = accent
        )
    }
}