package app.vara.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(
    primary = Color(0xFF00696D), onPrimary = Color.White,
    primaryContainer = Color(0xFF9CF1F4), onPrimaryContainer = Color(0xFF002021),
    secondaryContainer = Color(0xFFCCE8E8), onSecondaryContainer = Color(0xFF051F20),
    surface = Color(0xFFF5FAFA), onSurface = Color(0xFF171D1D),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEFF5F5), surfaceContainer = Color(0xFFE9EFEF),
    surfaceContainerHigh = Color(0xFFE3E9E9), surfaceContainerHighest = Color(0xFFDDE4E3),
    onSurfaceVariant = Color(0xFF3F4949), outline = Color(0xFF6F7979), outlineVariant = Color(0xFFBEC8C9),
    tertiary = Color(0xFF8B5000), tertiaryContainer = Color(0xFFFFDCBE), onTertiaryContainer = Color(0xFF2E1500),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF80D4D8), onPrimary = Color(0xFF003739),
    primaryContainer = Color(0xFF004F52), onPrimaryContainer = Color(0xFF9CF1F4),
    secondaryContainer = Color(0xFF324B4C), onSecondaryContainer = Color(0xFFCCE8E8),
    surface = Color(0xFF0E1415), onSurface = Color(0xFFDEE4E3),
    surfaceContainerLowest = Color(0xFF090F10), surfaceContainerLow = Color(0xFF171D1D), surfaceContainer = Color(0xFF1B2121),
    surfaceContainerHigh = Color(0xFF252B2B), surfaceContainerHighest = Color(0xFF303636),
    onSurfaceVariant = Color(0xFFBEC8C9), outline = Color(0xFF899393), outlineVariant = Color(0xFF3F4949),
    tertiary = Color(0xFFFFB870), tertiaryContainer = Color(0xFF4A2800), onTertiaryContainer = Color(0xFFFFDCBE),
)

/** Spacing and text sizes. Compact mode packs more text on screen: smaller text, almost no padding or boxes. */
@Immutable
data class Dims(
    val compact: Boolean,
    val screenPad: Dp,
    val gap: Dp,
    val cardPad: Dp,
    val cardRadius: Dp,
    val avatar: Dp,
    val topicPic: Dp,
    val rowPad: Dp,
    val body: TextUnit,
    val bodyLine: TextUnit,
    val small: TextUnit,
    val bubbleRadius: Dp,
    val iconButton: Dp,
    val thumb: Dp,
)

val ComfortableDims = Dims(
    compact = false, screenPad = 12.dp, gap = 8.dp, cardPad = 12.dp, cardRadius = 14.dp, avatar = 46.dp, topicPic = 40.dp,
    rowPad = 7.dp, body = 16.sp, bodyLine = 23.sp, small = 13.sp, bubbleRadius = 14.dp, iconButton = 40.dp, thumb = 96.dp,
)

val CompactDims = Dims(
    compact = true, screenPad = 6.dp, gap = 2.dp, cardPad = 4.dp, cardRadius = 0.dp, avatar = 34.dp, topicPic = 30.dp,
    rowPad = 3.dp, body = 14.sp, bodyLine = 19.sp, small = 12.sp, bubbleRadius = 8.dp, iconButton = 32.dp, thumb = 68.dp,
)

val LocalDims = staticCompositionLocalOf { ComfortableDims }

/** Extra colours the scheme doesn't name. */
@Immutable
data class Extra(val star: Color, val mark: Color, val warnBg: Color, val onWarn: Color)

val LocalExtra = staticCompositionLocalOf { Extra(Color(0xFF8B5000), Color(0xFFFFE08A), Color(0xFFFFDCBE), Color(0xFF2E1500)) }

@Composable
fun VaraTheme(compact: Boolean, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    val extra = if (dark) Extra(Color(0xFFFFB870), Color(0xFF6B5200), Color(0xFF4A2800), Color(0xFFFFDCBE))
    else Extra(Color(0xFF8B5000), Color(0xFFFFE08A), Color(0xFFFFDCBE), Color(0xFF2E1500))
    val dims = if (compact) CompactDims else ComfortableDims
    val base = Typography()
    val typo = base.copy(
        bodyLarge = base.bodyLarge.copy(fontSize = dims.body, lineHeight = dims.bodyLine),
        bodyMedium = base.bodyMedium.copy(fontSize = if (compact) 13.sp else 14.sp),
        bodySmall = base.bodySmall.copy(fontSize = dims.small),
        titleLarge = base.titleLarge.copy(fontSize = if (compact) 18.sp else 22.sp),
    )
    CompositionLocalProvider(LocalDims provides dims, LocalExtra provides extra) {
        MaterialTheme(colorScheme = scheme, typography = typo, content = content)
    }
}

