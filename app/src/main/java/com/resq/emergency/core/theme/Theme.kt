package com.resq.emergency.core.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Spacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 16.dp
    val l = 24.dp
    val xl = 32.dp
}

object Motion {
    const val FAST_MS = 140
    const val NORMAL_MS = 220

    @Composable
    fun reducedMotion(): Boolean {
        val context = LocalContext.current
        return remember(context) {
            runCatching {
                Settings.Global.getFloat(
                    context.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) == 0f
            }.getOrDefault(false)
        }
    }
}

@Immutable
data class SemanticColors(
    val elevatedSurface: Color,
    val danger: Color,
    val dangerContainer: Color,
    val onDangerContainer: Color,
    val safe: Color,
    val safeContainer: Color,
    val onSafeContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val onInfoContainer: Color,
    val neutral: Color,
    val neutralContainer: Color,
    val onNeutralContainer: Color,
)

private val LightSemantic = SemanticColors(
    elevatedSurface = Color(0xFFF0F2F5),
    danger = Color(0xFFD32F2F),
    dangerContainer = Color(0xFFFDECEC),
    onDangerContainer = Color(0xFF7F1D1D),
    safe = Color(0xFF2E7D32),
    safeContainer = Color(0xFFEAF6EC),
    onSafeContainer = Color(0xFF1B5E20),
    warning = Color(0xFFD97706),
    warningContainer = Color(0xFFFFF4E5),
    onWarningContainer = Color(0xFF7C3E00),
    info = Color(0xFF1565C0),
    infoContainer = Color(0xFFEAF2FD),
    onInfoContainer = Color(0xFF0D47A1),
    neutral = Color(0xFF626B78),
    neutralContainer = Color(0xFFEEF0F4),
    onNeutralContainer = Color(0xFF3E4550),
)

private val DarkSemantic = SemanticColors(
    elevatedSurface = Color(0xFF22262D),
    danger = Color(0xFFE53935),
    dangerContainer = Color(0xFF33181A),
    onDangerContainer = Color(0xFFFFB4AB),
    safe = Color(0xFF4CAF50),
    safeContainer = Color(0xFF15291A),
    onSafeContainer = Color(0xFFA5D6A7),
    warning = Color(0xFFFFB300),
    warningContainer = Color(0xFF2E2311),
    onWarningContainer = Color(0xFFFFE082),
    info = Color(0xFF42A5F5),
    infoContainer = Color(0xFF152436),
    onInfoContainer = Color(0xFF90CAF9),
    neutral = Color(0xFFA1A8B3),
    neutralContainer = Color(0xFF22262D),
    onNeutralContainer = Color(0xFFD0D5DD),
)

private val LocalSemanticColors = staticCompositionLocalOf { LightSemantic }

private val LightColors = lightColorScheme(
    primary = Color(0xFFD32F2F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFDECEC),
    onPrimaryContainer = Color(0xFF7F1D1D),
    secondary = Color(0xFF1565C0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAF2FD),
    onSecondaryContainer = Color(0xFF0D47A1),
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF15171A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF15171A),
    surfaceVariant = Color(0xFFF0F2F5),
    onSurfaceVariant = Color(0xFF626B78),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFBFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF0F2F5),
    surfaceContainerHighest = Color(0xFFE6E9EE),
    outline = Color(0xFFC9D0DA),
    outlineVariant = Color(0xFFE1E5EA),
    error = Color(0xFFD32F2F),
    onError = Color.White,
    errorContainer = Color(0xFFFDECEC),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE53935),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF33181A),
    onPrimaryContainer = Color(0xFFFFB4AB),
    secondary = Color(0xFF42A5F5),
    onSecondary = Color(0xFF081421),
    secondaryContainer = Color(0xFF152436),
    onSecondaryContainer = Color(0xFF90CAF9),
    background = Color(0xFF101114),
    onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF191C21),
    onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF22262D),
    onSurfaceVariant = Color(0xFFA1A8B3),
    surfaceContainerLowest = Color(0xFF101114),
    surfaceContainerLow = Color(0xFF15181C),
    surfaceContainer = Color(0xFF191C21),
    surfaceContainerHigh = Color(0xFF22262D),
    surfaceContainerHighest = Color(0xFF2B3038),
    outline = Color(0xFF454B56),
    outlineVariant = Color(0xFF30343B),
    error = Color(0xFFE53935),
    onError = Color.White,
    errorContainer = Color(0xFF33181A),
    onErrorContainer = Color(0xFFFFB4AB),
)

private val BaseType = Typography()
private val ResQTypography = BaseType.copy(
    headlineMedium = BaseType.headlineMedium.copy(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = BaseType.titleLarge.copy(
        fontSize = 19.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = BaseType.titleMedium.copy(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = BaseType.titleSmall.copy(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = BaseType.bodyMedium.copy(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = BaseType.bodySmall.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = BaseType.labelLarge.copy(
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = BaseType.labelMedium.copy(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
    ),
)

private val ResQShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp),
)

object ResQTheme {
    val semantic: SemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSemanticColors.current
}

@Composable
fun ResQTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val semantic = if (dark) DarkSemantic else LightSemantic
    CompositionLocalProvider(LocalSemanticColors provides semantic) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            shapes = ResQShapes,
            typography = ResQTypography,
            content = content,
        )
    }
}
