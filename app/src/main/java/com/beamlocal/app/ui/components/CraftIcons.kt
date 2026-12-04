package com.beamlocal.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object CraftIcons {
    private fun strokeIcon(
        name: String,
        vw: Float = 24f,
        vh: Float = 24f,
        w: Dp = 24.dp,
        h: Dp = 24.dp,
        strokeWidth: Float = 1.9f,
        block: PathBuilder.() -> Unit
    ): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = w,
            defaultHeight = h,
            viewportWidth = vw,
            viewportHeight = vh
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block
            )
        }.build()
    }

    val WhatsApp: ImageVector by lazy {
        strokeIcon("WhatsApp", strokeWidth = 1.85f) {
            moveTo(20.5f, 11.7f)
            curveTo(20.5f, 16.4f, 16.7f, 20.2f, 12f, 20.2f)
            curveTo(10.5f, 20.2f, 9.1f, 19.8f, 7.9f, 19.1f)
            lineTo(3.5f, 20.5f)
            lineTo(4.9f, 16.2f)
            curveTo(4.1f, 14.9f, 3.6f, 13.4f, 3.6f, 11.7f)
            curveTo(3.6f, 7.0f, 7.4f, 3.2f, 12.0f, 3.2f)
            curveTo(16.7f, 3.2f, 20.5f, 7.0f, 20.5f, 11.7f)
            close()
            moveTo(9.4f, 8.6f)
            curveTo(9.1f, 8.6f, 8.7f, 9.0f, 8.7f, 9.8f)
            curveTo(8.7f, 11.0f, 9.6f, 12.6f, 11.0f, 13.8f)
            curveTo(12.3f, 15.0f, 13.7f, 15.4f, 14.7f, 15.4f)
            curveTo(15.4f, 15.4f, 15.8f, 14.9f, 15.9f, 14.4f)
            lineTo(14.6f, 13.5f)
            lineTo(13.8f, 14.0f)
            curveTo(13.1f, 13.7f, 11.9f, 12.6f, 11.2f, 11.6f)
            lineTo(11.7f, 10.7f)
            lineTo(10.8f, 9.1f)
            close()
        }
    }

    val Power: ImageVector by lazy {
        strokeIcon("Power", strokeWidth = 2.1f) {
            moveTo(12f, 2.8f); lineTo(12f, 11.5f)
            moveTo(16.95f, 6.2f)
            curveTo(19.1f, 7.75f, 20.5f, 10.25f, 20.5f, 13.1f)
            curveTo(20.5f, 17.8f, 16.7f, 21.5f, 12f, 21.5f)
            curveTo(7.3f, 21.5f, 3.5f, 17.8f, 3.5f, 13.1f)
            curveTo(3.5f, 10.25f, 4.9f, 7.75f, 7.05f, 6.2f)
        }
    }

    val ChevronDown: ImageVector by lazy {
        strokeIcon("ChevronDown", strokeWidth = 2.3f) {
            moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
        }
    }

    val Image: ImageVector by lazy {
        strokeIcon("Image") {
            moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close()
            moveTo(9f, 8.2f)
            curveTo(9.7f, 8.2f, 10.3f, 8.8f, 10.3f, 9.5f)
            curveTo(10.3f, 10.2f, 9.7f, 10.8f, 9f, 10.8f)
            curveTo(8.3f, 10.8f, 7.7f, 10.2f, 7.7f, 9.5f)
            curveTo(7.7f, 8.8f, 8.3f, 8.2f, 9f, 8.2f)
            close()
            moveTo(20f, 15.5f); lineTo(15.2f, 10.7f); lineTo(6.5f, 19.5f)
        }
    }

    val Share: ImageVector by lazy {
        strokeIcon("Share") {
            moveTo(18f, 3f)
            curveTo(19.66f, 3f, 21f, 4.34f, 21f, 6f)
            curveTo(21f, 7.66f, 19.66f, 9f, 18f, 9f)
            curveTo(16.34f, 9f, 15f, 7.66f, 15f, 6f)
            curveTo(15f, 4.34f, 16.34f, 3f, 18f, 3f); close()
            moveTo(6f, 9f)
            curveTo(7.66f, 9f, 9f, 10.34f, 9f, 12f)
            curveTo(9f, 13.66f, 7.66f, 15f, 6f, 15f)
            curveTo(4.34f, 15f, 3f, 13.66f, 3f, 12f)
            curveTo(3f, 10.34f, 4.34f, 9f, 6f, 9f); close()
            moveTo(18f, 15f)
            curveTo(19.66f, 15f, 21f, 16.34f, 21f, 18f)
            curveTo(21f, 19.66f, 19.66f, 21f, 18f, 21f)
            curveTo(16.34f, 21f, 15f, 19.66f, 15f, 18f)
            curveTo(15f, 16.34f, 16.34f, 15f, 18f, 15f); close()
            moveTo(8.68f, 10.66f); lineTo(15.32f, 7.34f)
            moveTo(8.68f, 13.34f); lineTo(15.32f, 16.66f)
        }
    }

    val Mail: ImageVector by lazy {
        strokeIcon("Mail") {
            moveTo(3f, 5.5f); lineTo(21f, 5.5f); lineTo(21f, 18.5f); lineTo(3f, 18.5f); close()
            moveTo(3.5f, 6.2f); lineTo(12f, 13f); lineTo(20.5f, 6.2f)
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings", strokeWidth = 1.75f) {
            moveTo(12f, 9f)
            curveTo(13.66f, 9f, 15f, 10.34f, 15f, 12f)
            curveTo(15f, 13.66f, 13.66f, 15f, 12f, 15f)
            curveTo(10.34f, 15f, 9f, 13.66f, 9f, 12f)
            curveTo(9f, 10.34f, 10.34f, 9f, 12f, 9f)
            close()

            moveTo(10.18f, 5.66f); lineTo(10.19f, 2.67f); lineTo(13.81f, 2.67f); lineTo(13.82f, 5.66f)
            lineTo(16.58f, 7.25f); lineTo(19.17f, 5.77f); lineTo(20.98f, 8.91f); lineTo(18.40f, 10.40f)
            lineTo(18.40f, 13.60f); lineTo(20.98f, 15.09f); lineTo(19.17f, 18.23f); lineTo(16.58f, 16.75f)
            lineTo(13.82f, 18.34f); lineTo(13.81f, 21.33f); lineTo(10.19f, 21.33f); lineTo(10.18f, 18.34f)
            lineTo(7.42f, 16.75f); lineTo(4.83f, 18.23f); lineTo(3.02f, 15.09f); lineTo(5.60f, 13.60f)
            lineTo(5.60f, 10.40f); lineTo(3.02f, 8.91f); lineTo(4.83f, 5.77f); lineTo(7.42f, 7.25f); close()
        }
    }

    val PhoneShare: ImageVector by lazy {
        strokeIcon("PhoneShare", vw = 28f, vh = 24f, w = 28.dp, h = 24.dp, strokeWidth = 1.8f) {
            moveTo(1.5f, 4f); lineTo(8.5f, 4f); lineTo(8.5f, 20f); lineTo(1.5f, 20f); close()
            moveTo(4.2f, 17.5f); lineTo(5.8f, 17.5f)
            moveTo(19.5f, 4f); lineTo(26.5f, 4f); lineTo(26.5f, 20f); lineTo(19.5f, 20f); close()
            moveTo(22.2f, 17.5f); lineTo(23.8f, 17.5f)
            moveTo(10.5f, 9.5f); lineTo(17.5f, 9.5f)
            moveTo(15.3f, 7.3f); lineTo(17.5f, 9.5f); lineTo(15.3f, 11.7f)
            moveTo(17.5f, 14.5f); lineTo(10.5f, 14.5f)
            moveTo(12.7f, 12.3f); lineTo(10.5f, 14.5f); lineTo(12.7f, 16.7f)
        }
    }

    val Sun: ImageVector by lazy {
        strokeIcon("Sun") {
            moveTo(12f, 8f)
            curveTo(14.21f, 8f, 16f, 9.79f, 16f, 12f)
            curveTo(16f, 14.21f, 14.21f, 16f, 12f, 16f)
            curveTo(9.79f, 16f, 8f, 14.21f, 8f, 12f)
            curveTo(8f, 9.79f, 9.79f, 8f, 12f, 8f); close()
            moveTo(12f, 2.5f); lineTo(12f, 4.8f); moveTo(12f, 19.2f); lineTo(12f, 21.5f)
            moveTo(2.5f, 12f); lineTo(4.8f, 12f); moveTo(19.2f, 12f); lineTo(21.5f, 12f)
            moveTo(5.3f, 5.3f); lineTo(6.9f, 6.9f); moveTo(17.1f, 17.1f); lineTo(18.7f, 18.7f)
            moveTo(18.7f, 5.3f); lineTo(17.1f, 6.9f); moveTo(6.9f, 17.1f); lineTo(5.3f, 18.7f)
        }
    }

    val Moon: ImageVector by lazy {
        strokeIcon("Moon") {
            moveTo(20.5f, 14.5f)
            curveTo(19.2f, 15.1f, 17.7f, 15.3f, 16.1f, 15.1f)
            curveTo(11.9f, 14.5f, 8.9f, 10.6f, 9.5f, 6.4f)
            curveTo(9.7f, 5.0f, 10.2f, 3.8f, 11.0f, 2.8f)
            curveTo(6.3f, 3.4f, 2.8f, 7.6f, 3.3f, 12.5f)
            curveTo(3.8f, 17.6f, 8.3f, 21.3f, 13.4f, 20.8f)
            curveTo(16.7f, 20.5f, 19.4f, 18.2f, 20.5f, 14.5f); close()
        }
    }

    val Home: ImageVector by lazy {
        strokeIcon("Home") {
            moveTo(3f, 10.5f); lineTo(12f, 3f); lineTo(21f, 10.5f)
            moveTo(5f, 9.5f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 9.5f)
            moveTo(9.5f, 20f); lineTo(9.5f, 14f); lineTo(14.5f, 14f); lineTo(14.5f, 20f)
        }
    }

    val Grid: ImageVector by lazy {
        strokeIcon("Grid") {
            moveTo(3f, 3f); lineTo(10f, 3f); lineTo(10f, 10f); lineTo(3f, 10f); close()
            moveTo(14f, 3f); lineTo(21f, 3f); lineTo(21f, 10f); lineTo(14f, 10f); close()
            moveTo(3f, 14f); lineTo(10f, 14f); lineTo(10f, 21f); lineTo(3f, 21f); close()
            moveTo(14f, 14f); lineTo(21f, 14f); lineTo(21f, 21f); lineTo(14f, 21f); close()
        }
    }

    val ListView: ImageVector by lazy {
        strokeIcon("ListView") {
            moveTo(8f, 6f); lineTo(21f, 6f); moveTo(8f, 12f); lineTo(21f, 12f); moveTo(8f, 18f); lineTo(21f, 18f)
            moveTo(3f, 6f); lineTo(4f, 6f); moveTo(3f, 12f); lineTo(4f, 12f); moveTo(3f, 18f); lineTo(4f, 18f)
        }
    }

    val Menu: ImageVector by lazy {
        strokeIcon("Menu") {
            moveTo(3f, 6f); lineTo(21f, 6f); moveTo(3f, 12f); lineTo(21f, 12f); moveTo(3f, 18f); lineTo(21f, 18f)
        }
    }

    val Radar: ImageVector by lazy {
        strokeIcon("Radar") {
            moveTo(12f, 3f)
            curveTo(16.97f, 3f, 21f, 7.03f, 21f, 12f)
            curveTo(21f, 16.97f, 16.97f, 21f, 12f, 21f)
            curveTo(7.03f, 21f, 3f, 16.97f, 3f, 12f)
            curveTo(3f, 7.03f, 7.03f, 3f, 12f, 3f); close()
            moveTo(12f, 7.5f)
            curveTo(14.49f, 7.5f, 16.5f, 9.51f, 16.5f, 12f)
            curveTo(16.5f, 14.49f, 14.49f, 16.5f, 12f, 16.5f)
            curveTo(9.51f, 16.5f, 7.5f, 14.49f, 7.5f, 12f)
            moveTo(12f, 12f); lineTo(18f, 6f)
        }
    }

    val Folder: ImageVector by lazy {
        strokeIcon("Folder") {
            moveTo(3f, 6f)
            curveTo(3f, 4.9f, 3.9f, 4f, 5f, 4f)
            lineTo(9.5f, 4f); lineTo(11.5f, 6.5f); lineTo(19f, 6.5f)
            curveTo(20.1f, 6.5f, 21f, 7.4f, 21f, 8.5f); lineTo(21f, 18f)
            curveTo(21f, 19.1f, 20.1f, 20f, 19f, 20f); lineTo(5f, 20f)
            curveTo(3.9f, 20f, 3f, 19.1f, 3f, 18f); close()
        }
    }

    val Laptop: ImageVector by lazy {
        strokeIcon("Laptop") {
            moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 16f); lineTo(4f, 16f); close()
            moveTo(2f, 19f); lineTo(22f, 19f)
        }
    }

    val Cast: ImageVector by lazy {
        strokeIcon("Cast") {
            moveTo(2f, 16.1f)
            curveTo(5.2f, 16.1f, 7.9f, 18.8f, 7.9f, 22f)
            moveTo(2f, 12.1f)
            curveTo(7.5f, 12.1f, 11.9f, 16.5f, 11.9f, 22f)
            moveTo(2f, 20f); lineTo(2.01f, 20f)
            moveTo(2f, 8f); lineTo(2f, 5f)
            curveTo(2f, 3.9f, 2.9f, 3f, 4f, 3f)
            lineTo(20f, 3f)
            curveTo(21.1f, 3f, 22f, 3.9f, 22f, 5f)
            lineTo(22f, 19f)
            curveTo(22f, 20.1f, 21.1f, 21f, 20f, 21f)
            lineTo(15f, 21f)
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            moveTo(21f, 12f)
            curveTo(21f, 16.97f, 16.97f, 21f, 12f, 21f)
            curveTo(7.03f, 21f, 3f, 16.97f, 3f, 12f)
            curveTo(3f, 7.03f, 7.03f, 3f, 12f, 3f)
            curveTo(14.8f, 3f, 17.3f, 4.3f, 19f, 6.3f)
            moveTo(19f, 2.8f); lineTo(19f, 6.5f); lineTo(15.3f, 6.5f)
        }
    }

    val Shield: ImageVector by lazy {
        strokeIcon("Shield") {
            moveTo(12f, 3f); lineTo(19f, 6f); lineTo(19f, 12f)
            curveTo(19f, 16.5f, 15.8f, 19.8f, 12f, 21f)
            curveTo(8.2f, 19.8f, 5f, 16.5f, 5f, 12f); lineTo(5f, 6f); close()
            moveTo(9f, 12f); lineTo(11.2f, 14.2f); lineTo(15.3f, 9.8f)
        }
    }

    val Phone: ImageVector by lazy {
        strokeIcon("Phone") {
            moveTo(7f, 2f); lineTo(17f, 2f); lineTo(17f, 22f); lineTo(7f, 22f); close()
            moveTo(11f, 18.5f); lineTo(13f, 18.5f)
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            moveTo(4f, 12.5f); lineTo(9.5f, 18f); lineTo(20f, 6f)
        }
    }

    val Paperclip: ImageVector by lazy {
        strokeIcon("Paperclip") {
            moveTo(21.44f, 11.05f); lineTo(12.25f, 20.24f)
            curveTo(9.8f, 22.69f, 5.82f, 22.69f, 3.37f, 20.24f)
            curveTo(0.92f, 17.79f, 0.92f, 13.81f, 3.37f, 11.36f); lineTo(12.56f, 2.17f)
            curveTo(14.19f, 0.54f, 16.84f, 0.54f, 18.47f, 2.17f)
            curveTo(20.1f, 3.8f, 20.1f, 6.45f, 18.47f, 8.08f); lineTo(9.28f, 17.27f)
            curveTo(8.46f, 18.09f, 7.14f, 18.09f, 6.32f, 17.27f)
            curveTo(5.5f, 16.45f, 5.5f, 15.13f, 6.32f, 14.31f); lineTo(14.8f, 5.83f)
        }
    }

    val Camera: ImageVector by lazy {
        strokeIcon("Camera") {
            moveTo(4f, 7f); lineTo(7.5f, 7f); lineTo(9.2f, 4.5f); lineTo(14.8f, 4.5f)
            lineTo(16.5f, 7f); lineTo(20f, 7f)
            curveTo(21.1f, 7f, 22f, 7.9f, 22f, 9f); lineTo(22f, 18f)
            curveTo(22f, 19.1f, 21.1f, 20f, 20f, 20f); lineTo(4f, 20f)
            curveTo(2.9f, 20f, 2f, 19.1f, 2f, 18f); lineTo(2f, 9f)
            curveTo(2f, 7.9f, 2.9f, 7f, 4f, 7f); close()
            moveTo(12f, 10f)
            curveTo(13.93f, 10f, 15.5f, 11.57f, 15.5f, 13.5f)
            curveTo(15.5f, 15.43f, 13.93f, 17f, 12f, 17f)
            curveTo(10.07f, 17f, 8.5f, 15.43f, 8.5f, 13.5f)
            curveTo(8.5f, 11.57f, 10.07f, 10f, 12f, 10f); close()
        }
    }

    val Mic: ImageVector by lazy {
        strokeIcon("Mic") {
            moveTo(12f, 2f)
            curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f); lineTo(9f, 12f)
            curveTo(9f, 13.66f, 10.34f, 15f, 12f, 15f)
            curveTo(13.66f, 15f, 15f, 13.66f, 15f, 12f); lineTo(15f, 5f)
            curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f); close()
            moveTo(5f, 11f)
            curveTo(5f, 14.87f, 8.13f, 18f, 12f, 18f)
            curveTo(15.87f, 18f, 19f, 14.87f, 19f, 11f)
            moveTo(12f, 18f); lineTo(12f, 22f); moveTo(8.5f, 22f); lineTo(15.5f, 22f)
        }
    }

    val Send: ImageVector by lazy {
        strokeIcon("Send") {
            moveTo(22f, 2f); lineTo(11f, 13f)
            moveTo(22f, 2f); lineTo(15f, 22f); lineTo(11f, 13f); lineTo(2f, 9f); lineTo(22f, 2f); close()
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            moveTo(11f, 4f)
            curveTo(14.87f, 4f, 18f, 7.13f, 18f, 11f)
            curveTo(18f, 14.87f, 14.87f, 18f, 11f, 18f)
            curveTo(7.13f, 18f, 4f, 14.87f, 4f, 11f)
            curveTo(4f, 7.13f, 7.13f, 4f, 11f, 4f); close()
            moveTo(21f, 21f); lineTo(16.2f, 16.2f)
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    val Timer: ImageVector by lazy {
        strokeIcon("Timer") {
            moveTo(12f, 5f)
            curveTo(16.42f, 5f, 20f, 8.58f, 20f, 13f)
            curveTo(20f, 17.42f, 16.42f, 21f, 12f, 21f)
            curveTo(7.58f, 21f, 4f, 17.42f, 4f, 13f)
            curveTo(4f, 8.58f, 7.58f, 5f, 12f, 5f); close()
            moveTo(12f, 9f); lineTo(12f, 13f); lineTo(15f, 15f)
            moveTo(9.5f, 2f); lineTo(14.5f, 2f)
        }
    }

    val Export: ImageVector by lazy {
        strokeIcon("Export") {
            moveTo(12f, 3f); lineTo(12f, 15f)
            moveTo(7.5f, 7.5f); lineTo(12f, 3f); lineTo(16.5f, 7.5f)
            moveTo(4f, 15f); lineTo(4f, 19f)
            curveTo(4f, 20.1f, 4.9f, 21f, 6f, 21f); lineTo(18f, 21f)
            curveTo(19.1f, 21f, 20f, 20.1f, 20f, 19f); lineTo(20f, 15f)
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f)
            moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f)
            moveTo(10f, 11f); lineTo(10f, 16f); moveTo(14f, 11f); lineTo(14f, 16f)
        }
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy") {
            moveTo(9f, 9f); lineTo(20f, 9f); lineTo(20f, 20f); lineTo(9f, 20f); close()
            moveTo(5f, 15f); lineTo(4f, 15f); lineTo(4f, 4f); lineTo(15f, 4f); lineTo(15f, 5f)
        }
    }

    val Play: ImageVector by lazy {
        strokeIcon("Play") {
            moveTo(6f, 4f); lineTo(20f, 12f); lineTo(6f, 20f); close()
        }
    }

    val StopSquare: ImageVector by lazy {
        strokeIcon("StopSquare") {
            moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
        }
    }
}