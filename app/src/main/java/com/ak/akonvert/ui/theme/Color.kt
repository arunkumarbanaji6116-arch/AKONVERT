package com.ak.akonvert.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Official AKONVERT Liquid Glass color tokens.
 * Strict palette: Midnight Black, Navy Surface, Elevated Surface, Electric Blue, Cyan, White, Slate.
 * Zero violet/purple tokens across Dark and Light themes.
 */
object AkonvertPalette {
    val PureBlack = Color(0xFF000000)
    val SplashNavy = Color(0xFF050B18)

    // Dark theme core
    val DarkBackground = Color(0xFF090D18)
    val DarkSurface = Color(0xFF151D30)
    val DarkSurfaceElevated = Color(0xFF1C2740)
    val DarkSurfaceHighest = Color(0xFF233252)
    val DarkPrimary = Color(0xFF3B82F6)
    val DarkOnPrimary = Color(0xFF041026)
    val DarkPrimaryContainer = Color(0xFF162D54)
    val DarkOnPrimaryContainer = Color(0xFFDBEAFE)
    val DarkSecondary = Color(0xFF22D3EE)
    val DarkOnSecondary = Color(0xFF031F26)
    val DarkSecondaryContainer = Color(0xFF0E3247)
    val DarkOnSecondaryContainer = Color(0xFFCFFAFE)
    val DarkTextPrimary = Color(0xFFF8FAFC)
    val DarkTextSecondary = Color(0xFF94A3B8)
    val DarkTextMuted = Color(0xFF64748B)
    val DarkBorder = Color(0xFF283754)
    val DarkBorderSubtle = Color(0xFF1C2840)
    val DarkSuccess = Color(0xFF4ADE80)
    val DarkOnSuccess = Color(0xFF052E16)
    val DarkSuccessContainer = Color(0xFF102C22)
    val DarkError = Color(0xFFF87171)
    val DarkOnError = Color(0xFF38090B)
    val DarkErrorContainer = Color(0xFF36161C)
    val DarkWarning = Color(0xFFFBBF24)

    // Dark Liquid Glass layers & atmospheric depth
    val DarkGlassSurface = Color(0xB8151D30)
    val DarkGlassSurfaceElevated = Color(0xCC1C2740)
    val DarkGlassNav = Color(0xD910182B)
    val DarkGlassHighlight = Color(0x26F8FAFC)
    val DarkGlassReflection = Color(0x243B82F6)
    val DarkGlassBorderTop = Color(0x47F8FAFC)
    val DarkGlassBorderBottom = Color(0x2E3B82F6)
    val DarkGlowPrimary = Color(0x2B3B82F6)
    val DarkGlowSecondary = Color(0x1F22D3EE)

    // Dark category accents (Electric Blue & Cyan spectrum + Emerald Archive)
    val DarkCategoryImage = Color(0xFF3B82F6)
    val DarkCategoryPdf = Color(0xFF22D3EE)
    val DarkCategoryVideo = Color(0xFF38BDF8)
    val DarkCategoryAudio = Color(0xFF60A5FA)
    val DarkCategoryDocument = Color(0xFF93C5FD)
    val DarkCategoryArchive = Color(0xFF4ADE80)

    // Light theme core
    val LightBackground = Color(0xFFF3F7FD)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceElevated = Color(0xFFEAF1FB)
    val LightSurfaceHighest = Color(0xFFDCE6F7)
    val LightPrimary = Color(0xFF2563EB)
    val LightOnPrimary = Color(0xFFFFFFFF)
    val LightPrimaryContainer = Color(0xFFDBEAFE)
    val LightOnPrimaryContainer = Color(0xFF1E3A8A)
    val LightSecondary = Color(0xFF0891B2)
    val LightOnSecondary = Color(0xFFFFFFFF)
    val LightSecondaryContainer = Color(0xFFCFFAFE)
    val LightOnSecondaryContainer = Color(0xFF164E63)
    val LightTextPrimary = Color(0xFF0F172A)
    val LightTextSecondary = Color(0xFF475569)
    val LightTextMuted = Color(0xFF64748B)
    val LightBorder = Color(0xFFCBD8EA)
    val LightBorderSubtle = Color(0xFFE2EBF6)
    val LightSuccess = Color(0xFF15803D)
    val LightOnSuccess = Color(0xFFFFFFFF)
    val LightSuccessContainer = Color(0xFFDCFCE7)
    val LightError = Color(0xFFDC2626)
    val LightOnError = Color(0xFFFFFFFF)
    val LightErrorContainer = Color(0xFFFEE2E2)
    val LightWarning = Color(0xFFB45309)

    // Light Liquid Glass layers & atmospheric depth
    val LightGlassSurface = Color(0xCCF8FAFC)
    val LightGlassSurfaceElevated = Color(0xE0EAF1FB)
    val LightGlassNav = Color(0xE6FFFFFF)
    val LightGlassHighlight = Color(0xD9FFFFFF)
    val LightGlassReflection = Color(0x1F3B82F6)
    val LightGlassBorderTop = Color(0xE6FFFFFF)
    val LightGlassBorderBottom = Color(0x472563EB)
    val LightGlowPrimary = Color(0x213B82F6)
    val LightGlowSecondary = Color(0x1F22D3EE)

    // Light category accents (Blue & Cyan spectrum + Emerald Archive)
    val LightCategoryImage = Color(0xFF2563EB)
    val LightCategoryPdf = Color(0xFF0891B2)
    val LightCategoryVideo = Color(0xFF0284C7)
    val LightCategoryAudio = Color(0xFF0EA5E9)
    val LightCategoryDocument = Color(0xFF1D4ED8)
    val LightCategoryArchive = Color(0xFF15803D)
}
