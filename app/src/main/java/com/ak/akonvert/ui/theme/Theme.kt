package com.ak.akonvert.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.ak.akonvert.domain.model.ToolCategory

@Immutable
data class AkonvertColors(
    val surfaceElevated: Color,
    val border: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val error: Color,
    val errorContainer: Color,
    val warning: Color,
    val cyanAccent: Color,
    val glassSurface: Color,
    val glassSurfaceElevated: Color,
    val glassNavSurface: Color,
    val glassHighlight: Color,
    val glassReflection: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
    val ambientGlowPrimary: Color,
    val ambientGlowSecondary: Color,
    val categoryImage: Color,
    val categoryPdf: Color,
    val categoryVideo: Color,
    val categoryAudio: Color,
    val categoryDocument: Color,
    val categoryArchive: Color,
    val isDark: Boolean
) {
    fun accentFor(category: ToolCategory): Color = when (category) {
        ToolCategory.IMAGE -> categoryImage
        ToolCategory.PDF -> categoryPdf
        ToolCategory.VIDEO -> categoryVideo
        ToolCategory.AUDIO -> categoryAudio
        ToolCategory.DOCUMENT -> categoryDocument
        ToolCategory.ARCHIVE -> categoryArchive
    }
}

private fun darkAkonvertColors(pureBlack: Boolean) = AkonvertColors(
    surfaceElevated = if (pureBlack) AkonvertPalette.DarkSurface else AkonvertPalette.DarkSurfaceElevated,
    border = AkonvertPalette.DarkBorder,
    borderSubtle = AkonvertPalette.DarkBorderSubtle,
    textPrimary = AkonvertPalette.DarkTextPrimary,
    textSecondary = AkonvertPalette.DarkTextSecondary,
    textMuted = AkonvertPalette.DarkTextMuted,
    success = AkonvertPalette.DarkSuccess,
    onSuccess = AkonvertPalette.DarkOnSuccess,
    successContainer = AkonvertPalette.DarkSuccessContainer,
    error = AkonvertPalette.DarkError,
    errorContainer = AkonvertPalette.DarkErrorContainer,
    warning = AkonvertPalette.DarkWarning,
    cyanAccent = AkonvertPalette.DarkSecondary,
    glassSurface = if (pureBlack) AkonvertPalette.DarkSurface.copy(alpha = 0.85f) else AkonvertPalette.DarkGlassSurface,
    glassSurfaceElevated = AkonvertPalette.DarkGlassSurfaceElevated,
    glassNavSurface = if (pureBlack) AkonvertPalette.PureBlack.copy(alpha = 0.90f) else AkonvertPalette.DarkGlassNav,
    glassHighlight = AkonvertPalette.DarkGlassHighlight,
    glassReflection = AkonvertPalette.DarkGlassReflection,
    glassBorderTop = AkonvertPalette.DarkGlassBorderTop,
    glassBorderBottom = AkonvertPalette.DarkGlassBorderBottom,
    ambientGlowPrimary = AkonvertPalette.DarkGlowPrimary,
    ambientGlowSecondary = AkonvertPalette.DarkGlowSecondary,
    categoryImage = AkonvertPalette.DarkCategoryImage,
    categoryPdf = AkonvertPalette.DarkCategoryPdf,
    categoryVideo = AkonvertPalette.DarkCategoryVideo,
    categoryAudio = AkonvertPalette.DarkCategoryAudio,
    categoryDocument = AkonvertPalette.DarkCategoryDocument,
    categoryArchive = AkonvertPalette.DarkCategoryArchive,
    isDark = true
)

private val LightAkonvertColors = AkonvertColors(
    surfaceElevated = AkonvertPalette.LightSurfaceElevated,
    border = AkonvertPalette.LightBorder,
    borderSubtle = AkonvertPalette.LightBorderSubtle,
    textPrimary = AkonvertPalette.LightTextPrimary,
    textSecondary = AkonvertPalette.LightTextSecondary,
    textMuted = AkonvertPalette.LightTextMuted,
    success = AkonvertPalette.LightSuccess,
    onSuccess = AkonvertPalette.LightOnSuccess,
    successContainer = AkonvertPalette.LightSuccessContainer,
    error = AkonvertPalette.LightError,
    errorContainer = AkonvertPalette.LightErrorContainer,
    warning = AkonvertPalette.LightWarning,
    cyanAccent = AkonvertPalette.LightSecondary,
    glassSurface = AkonvertPalette.LightGlassSurface,
    glassSurfaceElevated = AkonvertPalette.LightGlassSurfaceElevated,
    glassNavSurface = AkonvertPalette.LightGlassNav,
    glassHighlight = AkonvertPalette.LightGlassHighlight,
    glassReflection = AkonvertPalette.LightGlassReflection,
    glassBorderTop = AkonvertPalette.LightGlassBorderTop,
    glassBorderBottom = AkonvertPalette.LightGlassBorderBottom,
    ambientGlowPrimary = AkonvertPalette.LightGlowPrimary,
    ambientGlowSecondary = AkonvertPalette.LightGlowSecondary,
    categoryImage = AkonvertPalette.LightCategoryImage,
    categoryPdf = AkonvertPalette.LightCategoryPdf,
    categoryVideo = AkonvertPalette.LightCategoryVideo,
    categoryAudio = AkonvertPalette.LightCategoryAudio,
    categoryDocument = AkonvertPalette.LightCategoryDocument,
    categoryArchive = AkonvertPalette.LightCategoryArchive,
    isDark = false
)

val LocalAkonvertColors = staticCompositionLocalOf { darkAkonvertColors(pureBlack = false) }

private fun buildDarkColorScheme(pureBlack: Boolean) = darkColorScheme(
    primary = AkonvertPalette.DarkPrimary,
    onPrimary = AkonvertPalette.DarkOnPrimary,
    primaryContainer = AkonvertPalette.DarkPrimaryContainer,
    onPrimaryContainer = AkonvertPalette.DarkOnPrimaryContainer,
    secondary = AkonvertPalette.DarkSecondary,
    onSecondary = AkonvertPalette.DarkOnSecondary,
    secondaryContainer = AkonvertPalette.DarkSecondaryContainer,
    onSecondaryContainer = AkonvertPalette.DarkOnSecondaryContainer,
    tertiary = AkonvertPalette.DarkSuccess,
    onTertiary = AkonvertPalette.DarkOnSuccess,
    background = if (pureBlack) AkonvertPalette.PureBlack else AkonvertPalette.DarkBackground,
    onBackground = AkonvertPalette.DarkTextPrimary,
    surface = if (pureBlack) AkonvertPalette.PureBlack else AkonvertPalette.DarkSurface,
    onSurface = AkonvertPalette.DarkTextPrimary,
    surfaceVariant = AkonvertPalette.DarkSurfaceElevated,
    onSurfaceVariant = AkonvertPalette.DarkTextSecondary,
    surfaceContainerLowest = if (pureBlack) AkonvertPalette.PureBlack else AkonvertPalette.DarkBackground,
    surfaceContainerLow = if (pureBlack) AkonvertPalette.PureBlack else AkonvertPalette.DarkSurface,
    surfaceContainer = AkonvertPalette.DarkSurface,
    surfaceContainerHigh = AkonvertPalette.DarkSurfaceElevated,
    surfaceContainerHighest = AkonvertPalette.DarkSurfaceHighest,
    outline = AkonvertPalette.DarkBorder,
    outlineVariant = AkonvertPalette.DarkBorderSubtle,
    error = AkonvertPalette.DarkError,
    onError = AkonvertPalette.DarkOnError,
    errorContainer = AkonvertPalette.DarkErrorContainer,
    onErrorContainer = AkonvertPalette.DarkError
)

private val LightColorScheme = lightColorScheme(
    primary = AkonvertPalette.LightPrimary,
    onPrimary = AkonvertPalette.LightOnPrimary,
    primaryContainer = AkonvertPalette.LightPrimaryContainer,
    onPrimaryContainer = AkonvertPalette.LightOnPrimaryContainer,
    secondary = AkonvertPalette.LightSecondary,
    onSecondary = AkonvertPalette.LightOnSecondary,
    secondaryContainer = AkonvertPalette.LightSecondaryContainer,
    onSecondaryContainer = AkonvertPalette.LightOnSecondaryContainer,
    tertiary = AkonvertPalette.LightSuccess,
    onTertiary = AkonvertPalette.LightOnSuccess,
    background = AkonvertPalette.LightBackground,
    onBackground = AkonvertPalette.LightTextPrimary,
    surface = AkonvertPalette.LightSurface,
    onSurface = AkonvertPalette.LightTextPrimary,
    surfaceVariant = AkonvertPalette.LightSurfaceElevated,
    onSurfaceVariant = AkonvertPalette.LightTextSecondary,
    surfaceContainerLowest = AkonvertPalette.LightSurface,
    surfaceContainerLow = AkonvertPalette.LightBackground,
    surfaceContainer = AkonvertPalette.LightSurface,
    surfaceContainerHigh = AkonvertPalette.LightSurfaceElevated,
    surfaceContainerHighest = AkonvertPalette.LightSurfaceHighest,
    outline = AkonvertPalette.LightBorder,
    outlineVariant = AkonvertPalette.LightBorderSubtle,
    error = AkonvertPalette.LightError,
    onError = AkonvertPalette.LightOnError,
    errorContainer = AkonvertPalette.LightErrorContainer,
    onErrorContainer = AkonvertPalette.LightError
)

object AkonvertTheme {
    val colors: AkonvertColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAkonvertColors.current

    val typography: AkonvertTypographyTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalAkonvertTypography.current

    val shapes: AkonvertShapeTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalAkonvertShapes.current

    val spacing: AkonvertSpacingTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalAkonvertSpacing.current
}

@Composable
fun AkonvertTheme(
    darkTheme: Boolean = true,
    amoledPureBlack: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) {
        buildDarkColorScheme(pureBlack = amoledPureBlack)
    } else {
        LightColorScheme
    }
    val extendedColors = if (darkTheme) {
        darkAkonvertColors(pureBlack = amoledPureBlack)
    } else {
        LightAkonvertColors
    }

    CompositionLocalProvider(
        LocalAkonvertColors provides extendedColors,
        LocalAkonvertTypography provides AkonvertExtendedTypography,
        LocalAkonvertShapes provides AkonvertShapeTokens(),
        LocalAkonvertSpacing provides AkonvertSpacingTokens()
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AkonvertMaterialTypography,
            shapes = AkonvertMaterialShapes,
            content = content
        )
    }
}
