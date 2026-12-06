package com.ak.akonvert.ui.screens.splash

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ak.akonvert.R
import com.ak.akonvert.ui.theme.AkonvertPalette
import com.ak.akonvert.ui.theme.AkonvertTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-screen immersive Compose splash animation on dark navy (#050B18) featuring
 * the transparent AK emblem, counter-rotating Electric Blue & Cyan orbit rings,
 * crisp fade/scale entrance, AKONVERT wordmark + tagline, and hidden system bars.
 */
@Composable
fun SplashIntroScreen(
    shouldPlayIntro: Boolean,
    onFinished: () -> Unit
) {
    val view = LocalView.current
    var hasFinished by remember { mutableStateOf(false) }

    fun finishOnce() {
        if (!hasFinished) {
            hasFinished = true
            onFinished()
        }
    }

    // Hide both status and navigation bars edge-to-edge while splash is active,
    // and restore normal system bars cleanly when leaving splash.
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousBehavior = controller?.systemBarsBehavior
        if (controller != null) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (controller != null) {
                controller.show(WindowInsetsCompat.Type.systemBars())
                if (previousBehavior != null) {
                    controller.systemBarsBehavior = previousBehavior
                }
            }
        }
    }

    val logoScale = remember { Animatable(0.76f) }
    val logoAlpha = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val textOffsetY = remember { Animatable(18f) }

    LaunchedEffect(shouldPlayIntro) {
        if (!shouldPlayIntro) {
            finishOnce()
            return@LaunchedEffect
        }

        launch {
            logoAlpha.animateTo(1f, animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing))
        }
        launch {
            logoScale.animateTo(1f, animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing))
        }
        delay(240L)
        launch {
            textAlpha.animateTo(1f, animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }
        launch {
            textOffsetY.animateTo(0f, animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }

        delay(1500L)
        finishOnce()
    }

    val infiniteTransition = rememberInfiniteTransition(label = "splashOrbits")
    val outerOrbitDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "outerOrbit"
    )
    val innerOrbitDeg by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "innerOrbit"
    )

    val splashBg = AkonvertPalette.SplashNavy
    val blueOrbit = AkonvertPalette.DarkPrimary
    val cyanOrbit = AkonvertPalette.DarkSecondary
    val wordmarkWhite = AkonvertPalette.DarkTextPrimary
    val typography = AkonvertTheme.typography

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(splashBg),
        contentAlignment = Alignment.Center
    ) {
        val isLandscape = maxWidth > maxHeight
        val minDim = if (maxWidth < maxHeight) maxWidth else maxHeight
        val stageSize: Dp = (minDim * if (isLandscape) 0.56f else 0.52f).coerceIn(170.dp, 260.dp)
        val emblemSize: Dp = stageSize * 0.64f

        // Subtle ambient deep blue/cyan radial glow centered on #050B18
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        blueOrbit.copy(alpha = 0.16f * logoAlpha.value),
                        cyanOrbit.copy(alpha = 0.08f * logoAlpha.value),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                center = center,
                radius = radius
            )
        }

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                OrbitingEmblemStage(
                    stageSize = stageSize,
                    emblemSize = emblemSize,
                    outerOrbitDeg = outerOrbitDeg,
                    innerOrbitDeg = innerOrbitDeg,
                    logoAlpha = logoAlpha.value,
                    logoScale = logoScale.value,
                    blueOrbit = blueOrbit,
                    cyanOrbit = cyanOrbit
                )
                Spacer(modifier = Modifier.width(28.dp))
                SplashWordmarkBlock(
                    textAlpha = textAlpha.value,
                    textOffsetY = textOffsetY.value,
                    wordmarkColor = wordmarkWhite,
                    taglineColor = cyanOrbit,
                    titleStyle = typography.screenTitle,
                    subtitleStyle = typography.body,
                    horizontalAlignment = Alignment.Start
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OrbitingEmblemStage(
                    stageSize = stageSize,
                    emblemSize = emblemSize,
                    outerOrbitDeg = outerOrbitDeg,
                    innerOrbitDeg = innerOrbitDeg,
                    logoAlpha = logoAlpha.value,
                    logoScale = logoScale.value,
                    blueOrbit = blueOrbit,
                    cyanOrbit = cyanOrbit
                )
                Spacer(modifier = Modifier.height(22.dp))
                SplashWordmarkBlock(
                    textAlpha = textAlpha.value,
                    textOffsetY = textOffsetY.value,
                    wordmarkColor = wordmarkWhite,
                    taglineColor = cyanOrbit,
                    titleStyle = typography.screenTitle,
                    subtitleStyle = typography.body,
                    horizontalAlignment = Alignment.CenterHorizontally
                )
            }
        }
    }
}

@Composable
private fun OrbitingEmblemStage(
    stageSize: Dp,
    emblemSize: Dp,
    outerOrbitDeg: Float,
    innerOrbitDeg: Float,
    logoAlpha: Float,
    logoScale: Float,
    blueOrbit: Color,
    cyanOrbit: Color
) {
    Box(
        modifier = Modifier
            .size(stageSize)
            .graphicsLayer {
                alpha = logoAlpha
                scaleX = logoScale
                scaleY = logoScale
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val outerStroke = 2.6.dp.toPx()
            val innerStroke = 2.0.dp.toPx()
            val outerInset = outerStroke * 2f
            val innerInset = size.minDimension * 0.105f

            val outerRadius = (size.minDimension - outerInset * 2f) / 2f
            val innerRadius = (size.minDimension - innerInset * 2f) / 2f

            // Subtle track circles
            drawCircle(
                color = blueOrbit.copy(alpha = 0.16f),
                radius = outerRadius,
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = cyanOrbit.copy(alpha = 0.14f),
                radius = innerRadius,
                style = Stroke(width = 1.dp.toPx())
            )

            // Outer Electric Blue sweeping orbit arcs
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(Color.Transparent, blueOrbit, cyanOrbit.copy(alpha = 0.85f))
                ),
                startAngle = outerOrbitDeg,
                sweepAngle = 145f,
                useCenter = false,
                topLeft = Offset(outerInset, outerInset),
                size = Size(outerRadius * 2f, outerRadius * 2f),
                style = Stroke(width = outerStroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = blueOrbit.copy(alpha = 0.65f),
                startAngle = outerOrbitDeg + 195f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(outerInset, outerInset),
                size = Size(outerRadius * 2f, outerRadius * 2f),
                style = Stroke(width = outerStroke * 0.85f, cap = StrokeCap.Round)
            )

            // Inner Cyan counter-rotating orbit arc
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(Color.Transparent, cyanOrbit, blueOrbit.copy(alpha = 0.8f))
                ),
                startAngle = innerOrbitDeg,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = Offset(innerInset, innerInset),
                size = Size(innerRadius * 2f, innerRadius * 2f),
                style = Stroke(width = innerStroke, cap = StrokeCap.Round)
            )

            // Glowing orbital nodes
            val outerRad = Math.toRadians((outerOrbitDeg + 145f).toDouble())
            drawCircle(
                color = cyanOrbit,
                radius = 4.dp.toPx(),
                center = Offset(
                    x = center.x + (outerRadius * cos(outerRad)).toFloat(),
                    y = center.y + (outerRadius * sin(outerRad)).toFloat()
                )
            )
            val innerRad = Math.toRadians((innerOrbitDeg + 130f).toDouble())
            drawCircle(
                color = blueOrbit,
                radius = 3.2.dp.toPx(),
                center = Offset(
                    x = center.x + (innerRadius * cos(innerRad)).toFloat(),
                    y = center.y + (innerRadius * sin(innerRad)).toFloat()
                )
            )
        }

        Image(
            painter = painterResource(id = R.drawable.akonvert_emblem),
            contentDescription = "AKONVERT emblem",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(emblemSize)
        )
    }
}

@Composable
private fun SplashWordmarkBlock(
    textAlpha: Float,
    textOffsetY: Float,
    wordmarkColor: Color,
    taglineColor: Color,
    titleStyle: androidx.compose.ui.text.TextStyle,
    subtitleStyle: androidx.compose.ui.text.TextStyle,
    horizontalAlignment: Alignment.Horizontal
) {
    Column(
        horizontalAlignment = horizontalAlignment,
        modifier = Modifier.graphicsLayer {
            alpha = textAlpha
            translationY = textOffsetY
        }
    ) {
        Text(
            text = "AKONVERT",
            style = titleStyle.copy(
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp
            ),
            color = wordmarkColor
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Convert. Transform. Simplify.",
            style = subtitleStyle.copy(letterSpacing = 0.4.sp),
            color = taglineColor
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
