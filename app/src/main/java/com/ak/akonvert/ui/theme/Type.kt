package com.ak.akonvert.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Inter typography system for AKONVERT.
 * Uses the device sans-serif fallback cleanly without extra network font dependencies;
 * drop Inter TTF weights into res/font/ to bind custom font files in one place.
 */
val InterFontFamily: FontFamily = FontFamily.SansSerif

@Immutable
data class AkonvertTypographyTokens(
    val screenTitle: TextStyle,
    val sectionHeading: TextStyle,
    val cardTitle: TextStyle,
    val body: TextStyle,
    val secondary: TextStyle,
    val button: TextStyle,
    val fileMetadata: TextStyle
)

val AkonvertExtendedTypography = AkonvertTypographyTokens(
    screenTitle = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp
    ),
    sectionHeading = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    cardTitle = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    body = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    secondary = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    button = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    fileMetadata = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp
    )
)

val LocalAkonvertTypography = staticCompositionLocalOf { AkonvertExtendedTypography }

val AkonvertMaterialTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineMedium = AkonvertExtendedTypography.screenTitle,
    headlineSmall = AkonvertExtendedTypography.sectionHeading,
    titleLarge = AkonvertExtendedTypography.sectionHeading,
    titleMedium = AkonvertExtendedTypography.cardTitle,
    titleSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = AkonvertExtendedTypography.body,
    bodyMedium = AkonvertExtendedTypography.body,
    bodySmall = AkonvertExtendedTypography.secondary,
    labelLarge = AkonvertExtendedTypography.button,
    labelMedium = AkonvertExtendedTypography.fileMetadata,
    labelSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)
