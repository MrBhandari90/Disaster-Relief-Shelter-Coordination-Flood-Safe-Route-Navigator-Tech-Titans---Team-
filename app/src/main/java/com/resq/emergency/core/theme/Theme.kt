package com.resq.emergency.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

object Spacing {
    val s = 8.dp
    val m = 16.dp
    val l = 24.dp
}

private val Light = lightColorScheme(
    primary = Color(0xFFC62828), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD6), onPrimaryContainer = Color(0xFF410002),
    secondaryContainer = Color(0xFFFFDAD6), onSecondaryContainer = Color(0xFF410002),
    background = Color.White, onBackground = Color(0xFF111111),
    surface = Color.White, onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFF6EEEE), onSurfaceVariant = Color(0xFF3D3333),
    surfaceContainer = Color(0xFFFAF4F4),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFFF5A5F), onPrimary = Color(0xFF1A0003),
    primaryContainer = Color(0xFF5C1216), onPrimaryContainer = Color(0xFFFFDAD6),
    secondaryContainer = Color(0xFF5C1216), onSecondaryContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0D0B0B), onBackground = Color.White,
    surface = Color(0xFF0D0B0B), onSurface = Color.White,
    surfaceVariant = Color(0xFF1F1A1A), onSurfaceVariant = Color(0xFFE8D6D5),
    surfaceContainer = Color(0xFF171313),
)
private val Base = Typography()
private val Type = Base.copy(
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
)
private val Corners = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp))

@Composable
fun ResQTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(if (dark) Dark else Light, Corners, Type, content)
