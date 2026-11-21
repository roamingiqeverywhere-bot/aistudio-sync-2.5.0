package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.RoamingRepository

val RoamingShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(20.dp),
  extraLarge = RoundedCornerShape(28.dp)
)

private fun parseColorOrDefault(hex: String?, fallback: Color): Color {
  if (hex.isNullOrBlank()) return fallback
  return runCatching { Color(android.graphics.Color.parseColor(hex.trim())) }
    .getOrDefault(fallback)
}

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = true,
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val branding by RoamingRepository.brandingFlow.collectAsState()

  val primaryColor = parseColorOrDefault(branding.primaryColorHex, RoamingOrange)
  val secondaryColor = parseColorOrDefault(branding.secondaryColorHex, VerifiedTeal)
  // Keep authoritative deep midnight canvas if backend returns legacy flat navy
  val backgroundColor = parseColorOrDefault(branding.backgroundColorHex, RoamingNavy)
  val cardColor = parseColorOrDefault(branding.cardColorHex, RoamingCard)

  val colorScheme = darkColorScheme(
    primary = primaryColor,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF472711),
    onPrimaryContainer = Color(0xFFFFE1C4),
    secondary = secondaryColor,
    onSecondary = RoamingNavy,
    secondaryContainer = RoamingTeal,
    onSecondaryContainer = VerifiedTeal,
    tertiary = AccentGold,
    onTertiary = RoamingNavy,
    background = backgroundColor,
    onBackground = TextLight,
    surface = cardColor,
    onSurface = TextLight,
    surfaceVariant = RoamingCardSurface,
    onSurfaceVariant = TextMuted,
    outline = RoamingBorder,
    outlineVariant = RoamingBorder.copy(alpha = 0.55f),
    error = StatusRed,
    onError = Color.White
  )

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = RoamingShapes,
    content = content
  )
}
