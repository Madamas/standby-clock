package app.standbyclock.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.standbyclock.model.AccentChoice

/** Settings app: follows the Material You palette and the system light/dark setting. */
@Composable
fun SettingsTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Colours for the StandBy screen: always on black, with a wallpaper or fixed accent. */
@Immutable
data class StandByColors(
    val background: Color,
    val card: Color,
    val cardTinted: Color,
    val cardTintedLine: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val highlight: Color,
    val positive: Color,
    val track: Color,
    val isNight: Boolean,
    /** Whether widgets are drawn on rounded cards or straight on black. */
    val cards: Boolean = true,
) {
    /** Calendar colours are flattened to the night red so nothing bright leaks through. */
    fun event(argb: Int): Color = if (isNight) textSecondary else Color(argb)
}

val LocalStandByColors = staticCompositionLocalOf { dayColors(Color(0xFFFFB547)) }

private val NightRed = Color(0xFFFF5A4C)
private val NightRedDim = Color(0xFFDB4A40)

fun dayColors(accent: Color) = StandByColors(
    background = Color.Black,
    card = Color(0xFF121212),
    cardTinted = Color(0xFF121A26),
    cardTintedLine = Color(0xFF26354A),
    text = Color(0xFFF5F5F5),
    textSecondary = Color(0xFFB8B8B8),
    textTertiary = Color(0xFF8F8F8F),
    accent = accent,
    onAccent = Color(0xFF1A1206),
    highlight = Color(0xFFFF7A6B),
    positive = Color(0xFF7BE0A6),
    track = Color(0xFF2A2A2A),
    isNight = false,
)

val NightColors = StandByColors(
    background = Color.Black,
    card = Color.Black,
    cardTinted = Color.Black,
    cardTintedLine = Color(0xFF3A0F0B),
    text = NightRed,
    textSecondary = NightRedDim,
    textTertiary = NightRedDim,
    accent = NightRed,
    onAccent = Color.Black,
    highlight = NightRed,
    positive = NightRed,
    track = Color(0xFF3A0F0B),
    isNight = true,
)

@Composable
fun rememberStandByColors(accent: AccentChoice, night: Boolean, cards: Boolean): StandByColors {
    if (night) return NightColors.copy(cards = false)
    val context = LocalContext.current
    val wallpaperAccent = remember(context) { dynamicDarkColorScheme(context).primary }
    val color = accent.argb?.let { Color(it) } ?: wallpaperAccent
    return remember(color, cards) {
        val day = dayColors(color)
        if (cards) day else day.copy(card = Color.Transparent, cardTinted = Color.Transparent, cards = false)
    }
}

/** Swatch colour for a choice, resolving "System" to the current wallpaper colour. */
@Composable
fun AccentChoice.swatch(): Color {
    val context = LocalContext.current
    return argb?.let { Color(it) } ?: remember(context) { dynamicDarkColorScheme(context).primary }
}
