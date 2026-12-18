package com.xledit.app.presentation.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Seeded around deep forest green (#1E6B4F) with warm amber secondary highlights
val ForestPrimaryLight = Color(0xFF1E6B4F)
val OnForestPrimaryLight = Color(0xFFFFFFFF)
val ForestPrimaryContainerLight = Color(0xFFA7F2CF)
val OnForestPrimaryContainerLight = Color(0xFF002114)

val AmberSecondaryLight = Color(0xFF7A5900)
val OnAmberSecondaryLight = Color(0xFFFFFFFF)
val AmberSecondaryContainerLight = Color(0xFFFFDEA0)
val OnAmberSecondaryContainerLight = Color(0xFF261900)

val SlateTertiaryLight = Color(0xFF3D6373)
val OnSlateTertiaryLight = Color(0xFFFFFFFF)
val SlateTertiaryContainerLight = Color(0xFFC1E8FB)
val OnSlateTertiaryContainerLight = Color(0xFF001F29)

val ErrorLight = Color(0xFFBA1A1A)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF410002)

val BackgroundLight = Color(0xFFF6FBF6)
val OnBackgroundLight = Color(0xFF171D1A)
val SurfaceLight = Color(0xFFF6FBF6)
val OnSurfaceLight = Color(0xFF171D1A)
val SurfaceVariantLight = Color(0xFFDBE5DD)
val OnSurfaceVariantLight = Color(0xFF404943)
val OutlineLight = Color(0xFF707973)
val OutlineVariantLight = Color(0xFFBFC9C1)
val SurfaceContainerLowestLight = Color(0xFFFFFFFF)
val SurfaceContainerLowLight = Color(0xFFF0F5F0)
val SurfaceContainerLight = Color(0xFFEBEFEA)
val SurfaceContainerHighLight = Color(0xFFE5EAE5)
val SurfaceContainerHighestLight = Color(0xFFDFE4DF)

val ForestPrimaryDark = Color(0xFF8CD5B4)
val OnForestPrimaryDark = Color(0xFF003825)
val ForestPrimaryContainerDark = Color(0xFF005138)
val OnForestPrimaryContainerDark = Color(0xFFA7F2CF)

val AmberSecondaryDark = Color(0xFFF3C048)
val OnAmberSecondaryDark = Color(0xFF402D00)
val AmberSecondaryContainerDark = Color(0xFF5C4200)
val OnAmberSecondaryContainerDark = Color(0xFFFFDEA0)

val SlateTertiaryDark = Color(0xFFA5CCDF)
val OnSlateTertiaryDark = Color(0xFF073543)
val SlateTertiaryContainerDark = Color(0xFF244C5B)
val OnSlateTertiaryContainerDark = Color(0xFFC1E8FB)

val ErrorDark = Color(0xFFFFB4AB)
val OnErrorDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val OnErrorContainerDark = Color(0xFFFFDAD6)

val BackgroundDark = Color(0xFF0F1512)
val OnBackgroundDark = Color(0xFFDFE4DF)
val SurfaceDark = Color(0xFF0F1512)
val OnSurfaceDark = Color(0xFFDFE4DF)
val SurfaceVariantDark = Color(0xFF404943)
val OnSurfaceVariantDark = Color(0xFFBFC9C1)
val OutlineDark = Color(0xFF8A938C)
val OutlineVariantDark = Color(0xFF404943)
val SurfaceContainerLowestDark = Color(0xFF0A0F0D)
val SurfaceContainerLowDark = Color(0xFF171D1A)
val SurfaceContainerDark = Color(0xFF1B211E)
val SurfaceContainerHighDark = Color(0xFF262C28)
val SurfaceContainerHighestDark = Color(0xFF303632)

val XleditLightColorScheme = lightColorScheme(
    primary = ForestPrimaryLight,
    onPrimary = OnForestPrimaryLight,
    primaryContainer = ForestPrimaryContainerLight,
    onPrimaryContainer = OnForestPrimaryContainerLight,
    secondary = AmberSecondaryLight,
    onSecondary = OnAmberSecondaryLight,
    secondaryContainer = AmberSecondaryContainerLight,
    onSecondaryContainer = OnAmberSecondaryContainerLight,
    tertiary = SlateTertiaryLight,
    onTertiary = OnSlateTertiaryLight,
    tertiaryContainer = SlateTertiaryContainerLight,
    onTertiaryContainer = OnSlateTertiaryContainerLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = BackgroundLight,
    onBackground = OnBackgroundLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    surfaceContainerLowest = SurfaceContainerLowestLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    surfaceContainerHighest = SurfaceContainerHighestLight
)

val XleditDarkColorScheme = darkColorScheme(
    primary = ForestPrimaryDark,
    onPrimary = OnForestPrimaryDark,
    primaryContainer = ForestPrimaryContainerDark,
    onPrimaryContainer = OnForestPrimaryContainerDark,
    secondary = AmberSecondaryDark,
    onSecondary = OnAmberSecondaryDark,
    secondaryContainer = AmberSecondaryContainerDark,
    onSecondaryContainer = OnAmberSecondaryContainerDark,
    tertiary = SlateTertiaryDark,
    onTertiary = OnSlateTertiaryDark,
    tertiaryContainer = SlateTertiaryContainerDark,
    onTertiaryContainer = OnSlateTertiaryContainerDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = BackgroundDark,
    onBackground = OnBackgroundDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    surfaceContainerLowest = SurfaceContainerLowestDark,
    surfaceContainerLow = SurfaceContainerLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = SurfaceContainerHighestDark
)
