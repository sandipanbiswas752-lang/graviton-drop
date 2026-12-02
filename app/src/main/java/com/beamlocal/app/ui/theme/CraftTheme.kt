package com.beamlocal.app.ui.theme

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object CraftShapes {
    val Card = RoundedCornerShape(18.dp)
    val InnerCard = RoundedCornerShape(14.dp)
    val Button = RoundedCornerShape(12.dp)
    val Input = RoundedCornerShape(12.dp)
    val Dialog = RoundedCornerShape(22.dp)
    val Chip = RoundedCornerShape(10.dp)
    val Thumb = RoundedCornerShape(10.dp)
    val Pill = CircleShape
}

private val WarmPaperPalette = lightColorScheme(
    primary = Color(0xFFFF4F00),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF181816),
    onSecondary = Color(0xFFFAF8F4),
    background = Color(0xFFF4F2EC),
    onBackground = Color(0xFF181816),
    surface = Color(0xFFFAF8F4),
    onSurface = Color(0xFF181816),
    surfaceVariant = Color(0xFFECE9E0),
    onSurfaceVariant = Color(0xFF6E6B63),
    outline = Color(0xFFD4D0C5)
)

private val MatteGraphitePalette = darkColorScheme(
    primary = Color(0xFFFF9500),
    onPrimary = Color(0xFF16130E),
    secondary = Color(0xFFF4F2EC),
    onSecondary = Color(0xFF141513),
    background = Color(0xFF111210),
    onBackground = Color(0xFFF4F2EC),
    surface = Color(0xFF1A1B18),
    onSurface = Color(0xFFF4F2EC),
    surfaceVariant = Color(0xFF252722),
    onSurfaceVariant = Color(0xFFA09D93),
    outline = Color(0xFF31332D)
)

private val GravitonShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun BeamLocalTheme(
    darkGraphite: Boolean = false,
    content: @Composable () -> Unit
) {
    val target = if (darkGraphite) MatteGraphitePalette else WarmPaperPalette
    val animSpec = tween<Color>(durationMillis = 280, easing = FastOutSlowInEasing)

    val primary by animateColorAsState(target.primary, animSpec, label = "primary")
    val onPrimary by animateColorAsState(target.onPrimary, animSpec, label = "onPrimary")
    val background by animateColorAsState(target.background, animSpec, label = "background")
    val onBackground by animateColorAsState(target.onBackground, animSpec, label = "onBackground")
    val surface by animateColorAsState(target.surface, animSpec, label = "surface")
    val onSurface by animateColorAsState(target.onSurface, animSpec, label = "onSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, animSpec, label = "surfaceVariant")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, animSpec, label = "onSurfaceVariant")
    val outline by animateColorAsState(target.outline, animSpec, label = "outline")

    val animatedScheme: ColorScheme = target.copy(
        primary = primary,
        onPrimary = onPrimary,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline
    )

    MaterialTheme(
        colorScheme = animatedScheme,
        shapes = GravitonShapes,
        content = content
    )
}

fun View.tickHaptic() {
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

fun View.confirmHaptic() {
    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        HapticFeedbackConstants.CONFIRM
    } else {
        HapticFeedbackConstants.CONTEXT_CLICK
    }
    performHapticFeedback(code)
}

fun Modifier.tactileClickable(
    pressedScale: Float = 0.96f,
    haptic: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tactileScale"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled
        ) {
            if (haptic) view.tickHaptic()
            onClick()
        }
}

@Composable
fun LiveStatusDot(
    isLive: Boolean,
    size: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "livePulse")
    val haloScale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 2.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(1450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "haloScale"
    )
    val haloAlpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "haloAlpha"
    )

    Box(
        modifier = modifier.size(size * 2.1f),
        contentAlignment = Alignment.Center
    ) {
        if (isLive) {
            Box(
                modifier = Modifier
                    .size(size)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }
                    .background(colors.primary, CircleShape)
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .background(
                    color = if (isLive) colors.primary else colors.outline,
                    shape = CircleShape
                )
        )
    }
}

@Composable
fun GravitonTitle(subtitle: String) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Graviton",
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            color = colors.onSurface
        )
        Text(
            text = " / ",
            fontFamily = FontFamily.Monospace,
            fontSize = 15.sp,
            color = colors.onSurfaceVariant
        )
        Text(
            text = subtitle,
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            color = colors.onSurfaceVariant
        )
    }
}