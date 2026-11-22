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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object CraftColors {
    val PaperBg = Color(0xFFF4F2EC)
    val PaperSurface = Color(0xFFFAF8F4)
    val PaperPanel = Color(0xFFECE9E0)
    val PaperInk = Color(0xFF181816)
    val PaperMuted = Color(0xFF6E6B63)
    val PaperBorder = Color(0xFFD4D0C5)
    val SignalOrange = Color(0xFFFF4F00)

    val GraphiteBg = Color(0xFF111210)
    val GraphiteSurface = Color(0xFF191B18)
    val GraphitePanel = Color(0xFF222520)
    val GraphiteInk = Color(0xFFEAE7DF)
    val GraphiteMuted = Color(0xFF9C998F)
    val GraphiteBorder = Color(0xFF31352E)
    val AmberAccent = Color(0xFFF59E0B)
}

@Composable
fun BeamLocalTheme(
    darkGraphite: Boolean = false,
    content: @Composable () -> Unit
) {
    val animSpec = tween<Color>(durationMillis = 320)

    val primary by animateColorAsState(if (darkGraphite) CraftColors.AmberAccent else CraftColors.SignalOrange, animSpec, label = "primary")
    val onPrimary by animateColorAsState(if (darkGraphite) Color.Black else Color.White, animSpec, label = "onPrimary")
    val background by animateColorAsState(if (darkGraphite) CraftColors.GraphiteBg else CraftColors.PaperBg, animSpec, label = "bg")
    val onBackground by animateColorAsState(if (darkGraphite) CraftColors.GraphiteInk else CraftColors.PaperInk, animSpec, label = "onBg")
    val surface by animateColorAsState(if (darkGraphite) CraftColors.GraphiteSurface else CraftColors.PaperSurface, animSpec, label = "surface")
    val onSurface by animateColorAsState(if (darkGraphite) CraftColors.GraphiteInk else CraftColors.PaperInk, animSpec, label = "onSurface")
    val surfaceVariant by animateColorAsState(if (darkGraphite) CraftColors.GraphitePanel else CraftColors.PaperPanel, animSpec, label = "surfaceVar")
    val onSurfaceVariant by animateColorAsState(if (darkGraphite) CraftColors.GraphiteMuted else CraftColors.PaperMuted, animSpec, label = "onSurfaceVar")
    val outline by animateColorAsState(if (darkGraphite) CraftColors.GraphiteBorder else CraftColors.PaperBorder, animSpec, label = "outline")

    val colorScheme = if (darkGraphite) {
        darkColorScheme(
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
    } else {
        lightColorScheme(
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
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

@Composable
fun GravitonTitle(section: String) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Graviton",
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            color = colors.onBackground
        )
        Text(
            text = " / ",
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            color = colors.onBackground.copy(alpha = 0.65f)
        )
        Text(
            text = section,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            color = colors.onSurfaceVariant
        )
    }
}

fun View.tickHaptic() {
    runCatching { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
}

fun View.confirmHaptic() {
    runCatching {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        performHapticFeedback(code)
    }
}

@Composable
fun LiveStatusDot(
    isLive: Boolean,
    size: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val dotColor by animateColorAsState(
        targetValue = if (isLive) colors.primary else colors.outline,
        animationSpec = tween(260),
        label = "liveDotColor"
    )

    if (isLive) {
        val transition = rememberInfiniteTransition(label = "livePulse")
        val pulse by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulseVal"
        )

        Canvas(modifier = modifier.size(size + 6.dp)) {
            val coreRadius = (size.toPx() / 2f)
            val maxHaloRadius = this.size.minDimension / 2f
            val haloRadius = coreRadius + (maxHaloRadius - coreRadius) * pulse
            val haloAlpha = (1f - pulse) * 0.55f

            drawCircle(
                color = dotColor.copy(alpha = haloAlpha),
                radius = haloRadius
            )
            drawCircle(
                color = dotColor,
                radius = coreRadius
            )
        }
    } else {
        Canvas(modifier = modifier.size(size + 6.dp)) {
            drawCircle(
                color = dotColor,
                radius = size.toPx() / 2f
            )
        }
    }
}

@Composable
fun Modifier.tactileClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    haptic: Boolean = true,
    onClick: () -> Unit
): Modifier {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tactileScale"
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled
        ) {
            if (haptic) view.tickHaptic()
            onClick()
        }
}