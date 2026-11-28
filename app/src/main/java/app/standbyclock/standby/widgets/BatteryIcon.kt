package app.standbyclock.standby.widgets

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.standbyclock.ui.theme.LocalStandByColors

/**
 * Whether the user turned on "Show battery percentage" in Android settings.
 * If the setting can't be read, show the percentage anyway.
 */
private fun systemShowsPercent(ctx: Context): Boolean = runCatching {
    Settings.System.getInt(ctx.contentResolver, "status_bar_show_battery_percent", -1)
}.getOrDefault(-1).let { it != 0 }

/**
 * A battery drawn like Android's status bar one: a horizontal pill that fills with the charge,
 * the percentage inside it (when the system shows percentages), and a bolt while charging.
 */
@Composable
fun SystemBatteryIcon(percent: Int, charging: Boolean, modifier: Modifier = Modifier) {
    val c = LocalStandByColors.current
    val ctx = LocalContext.current
    var showPercent by remember { mutableStateOf(systemShowsPercent(ctx)) }
    LifecycleResumeEffect(Unit) {
        showPercent = systemShowsPercent(ctx)
        onPauseOrDispose { }
    }
    val measurer = rememberTextMeasurer()
    val level = percent.coerceIn(0, 100)
    val fill = when {
        c.isNight -> c.textSecondary
        charging -> c.positive
        level <= 15 -> Color(0xFFFF6B5E)
        else -> c.textSecondary
    }
    val track = c.textTertiary.copy(alpha = 0.35f)

    Canvas(modifier.size(width = 60.dp, height = 22.dp)) {
        val bodyW = 40.dp.toPx()
        val h = size.height
        val radius = CornerRadius(h / 2.6f)
        drawRoundRect(track, Offset.Zero, Size(bodyW, h), radius)
        clipRect(right = bodyW * level / 100f) {
            drawRoundRect(fill, Offset.Zero, Size(bodyW, h), radius)
        }
        // Terminal nub.
        val nubH = h * 0.4f
        drawRoundRect(track, Offset(bodyW + 1.5.dp.toPx(), (h - nubH) / 2), Size(2.5.dp.toPx(), nubH), CornerRadius(1.dp.toPx()))

        if (showPercent) {
            // Dark digits read on the light fill, light digits on the empty track.
            val ink = if (level >= 50) Color.Black else c.text
            val layout = measurer.measure(
                "$level",
                TextStyle(color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold),
            )
            drawText(layout, topLeft = Offset((bodyW - layout.size.width) / 2, (h - layout.size.height) / 2))
        }
        if (charging) {
            // Lightning bolt to the right of the battery.
            // About 0.6 : 1 width to height, like the system bolt.
            val w = h * 0.6f
            val x = size.width - w
            val bolt = Path().apply {
                moveTo(x + w * 0.62f, 0f)
                lineTo(x + w * 0.05f, h * 0.58f)
                lineTo(x + w * 0.45f, h * 0.58f)
                lineTo(x + w * 0.32f, h)
                lineTo(x + w * 0.95f, h * 0.38f)
                lineTo(x + w * 0.55f, h * 0.38f)
                close()
            }
            drawPath(bolt, fill)
        }
    }
}
