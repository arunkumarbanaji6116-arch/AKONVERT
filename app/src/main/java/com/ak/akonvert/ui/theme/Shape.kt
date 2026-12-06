package com.ak.akonvert.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val AkonvertMaterialShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Immutable
data class AkonvertShapeTokens(
    val card: Shape = RoundedCornerShape(22.dp),
    val button: Shape = RoundedCornerShape(16.dp),
    val input: Shape = RoundedCornerShape(18.dp),
    val banner: Shape = RoundedCornerShape(16.dp),
    val iconContainer: Shape = RoundedCornerShape(14.dp),
    val chip: Shape = RoundedCornerShape(999.dp),
    val navDock: Shape = RoundedCornerShape(28.dp)
)

@Immutable
data class AkonvertSpacingTokens(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val screenHorizontal: Dp = 18.dp,
    val section: Dp = 24.dp,
    val iconSmall: Dp = 20.dp,
    val iconLarge: Dp = 28.dp,
    val buttonHeight: Dp = 52.dp,
    val inputHeight: Dp = 54.dp,
    val bottomNavHeight: Dp = 72.dp,
    val floatingBottomClearance: Dp = 104.dp
)

val LocalAkonvertShapes = staticCompositionLocalOf { AkonvertShapeTokens() }
val LocalAkonvertSpacing = staticCompositionLocalOf { AkonvertSpacingTokens() }
