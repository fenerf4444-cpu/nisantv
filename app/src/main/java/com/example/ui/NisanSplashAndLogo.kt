package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.LavenderViolet
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SignalGold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Corporate 3D Broadcast Emblem for Nisan TV.
 * Combines the sculpted 3D titanium-and-gold broadcast prism asset (img_nisan_logo)
 * with subtle metallic glass edge highlights and optional orbital specular sweep.
 */
@Composable
fun NisanTvLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    orbitalAngleDeg: Float = 0f,
    showOrbitalHalo: Boolean = false,
    lightSweepFraction: Float = -1f
) {
    val corner = (size * 0.28f).coerceAtLeast(7.dp)
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(Color(0xFF091124))
            .border(
                width = (size * 0.03f).coerceIn(0.8.dp, 1.8.dp),
                brush = Brush.linearGradient(
                    listOf(
                        SignalGold.copy(alpha = 0.65f),
                        Color.White.copy(alpha = 0.22f),
                        NeonCyan.copy(alpha = 0.55f)
                    )
                ),
                shape = RoundedCornerShape(corner)
            ),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_nisan_logo),
            contentDescription = "Nisan TV Kurumsal Logo",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .scale(1.26f)
        )

        // Spatial Liquid Glass top specular sheen
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    startY = 0f,
                    endY = h * 0.48f
                )
            )
            if (showOrbitalHalo || lightSweepFraction >= 0f) {
                val c = Offset(w * 0.5f, h * 0.5f)

                if (showOrbitalHalo) {
                    val haloR = w * 0.45f
                    rotate(degrees = orbitalAngleDeg, pivot = c) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    SignalGold.copy(alpha = 0.78f),
                                    NeonCyan.copy(alpha = 0.62f),
                                    Color.Transparent
                                ),
                                center = c
                            ),
                            startAngle = -140f,
                            sweepAngle = 125f,
                            useCenter = false,
                            topLeft = Offset(c.x - haloR, c.y - haloR),
                            size = Size(haloR * 2f, haloR * 2f),
                            style = Stroke(width = (w * 0.018f).coerceAtLeast(1.2f), cap = StrokeCap.Round)
                        )
                    }
                }

                if (lightSweepFraction in 0f..1f) {
                    val x = (lightSweepFraction * 1.8f - 0.4f) * w
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.36f),
                                Color.Transparent
                            ),
                            start = Offset(x - w * 0.22f, 0f),
                            end = Offset(x + w * 0.22f, h)
                        ),
                        start = Offset(x - w * 0.18f, 0f),
                        end = Offset(x + w * 0.18f, h),
                        strokeWidth = w * 0.28f
                    )
                }
            }
        }
    }
}

/**
 * 3-Second Luxury 3D Corporate Launch Animation for Nisan TV.
 * Performs a 3D perspective spring-in, glass specular light sweep, orbital metallic aura,
 * and smooth corporate wordmark settle while channels initialize in the background.
 */
@Composable
fun NisanSplashOverlay(
    visible: Boolean,
    isCatalogReady: Boolean,
    preloadingChannelName: String? = null,
    onSplashComplete: () -> Unit
) {
    val density = LocalDensity.current.density
    val emblemScale = remember { Animatable(0.46f) }
    val emblemAlpha = remember { Animatable(0f) }
    val tiltX = remember { Animatable(24f) }
    val tiltY = remember { Animatable(-22f) }
    val lightSweep = remember { Animatable(-0.25f) }
    val ringExpand = remember { Animatable(0.62f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleOffsetY = remember { Animatable(22f) }
    val progressAnim = remember { Animatable(0f) }
    var exiting by remember { mutableStateOf(false) }

    val infiniteTransition = rememberInfiniteTransition(label = "SplashOrbitTransition")
    val continuousRayAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "SplashOrbitAngle"
    )
    val auraPulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "SplashAuraPulse"
    )

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        launch {
            emblemAlpha.animateTo(1f, tween(durationMillis = 220, easing = FastOutSlowInEasing))
        }
        launch {
            emblemScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            tiltX.animateTo(0f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }
        launch {
            tiltY.animateTo(0f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }
        launch {
            ringExpand.animateTo(1f, tween(durationMillis = 640, easing = FastOutSlowInEasing))
        }
        launch {
            delay(110L)
            lightSweep.animateTo(1.25f, tween(durationMillis = 460, easing = FastOutSlowInEasing))
        }
        launch {
            delay(120L)
            titleAlpha.animateTo(1f, tween(durationMillis = 300, easing = FastOutSlowInEasing))
        }
        launch {
            delay(120L)
            titleOffsetY.animateTo(0f, tween(durationMillis = 300, easing = FastOutSlowInEasing))
        }
        launch {
            progressAnim.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        }

        // Short, non-blocking intro: the catalog is served from the Room cache, so we never
        // need to hold the user on the splash for long.
        delay(420L)
        var extraWaitMs = 0L
        while (!isCatalogReady && extraWaitMs < 240L) {
            delay(40L)
            extraWaitMs += 40L
        }
        if (!exiting) {
            exiting = true
            delay(90L)
            onSplashComplete()
        }
    }

    AnimatedVisibility(
        visible = visible && !exiting,
        exit = fadeOut(animationSpec = tween(260)) + scaleOut(targetScale = 1.06f, animationSpec = tween(260))
    ) {
        Box(
            modifier = Modifier
                .testTag("nisan_splash_overlay")
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF101D38),
                            Color(0xFF070D1B),
                            Color(0xFF03050B)
                        )
                    )
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (!exiting) {
                        exiting = true
                        onSplashComplete()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            // Studio Depth Radial Aura + Concentric Volumetric Liquid Glass Rings
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.43f
                val baseRadius = size.minDimension * 0.44f

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            SignalGold.copy(alpha = 0.20f * auraPulse * emblemAlpha.value),
                            NeonCyan.copy(alpha = 0.14f * emblemAlpha.value),
                            LavenderViolet.copy(alpha = 0.08f * emblemAlpha.value),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = baseRadius * 1.18f * auraPulse
                    ),
                    radius = baseRadius * 1.18f * auraPulse,
                    center = Offset(cx, cy)
                )

                // Dual expanding specular glass rings
                listOf(0.28f to 0.30f, 0.40f to 0.18f).forEachIndexed { idx, (rScale, alphaVal) ->
                    val rad = size.minDimension * rScale * ringExpand.value
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                NeonCyan.copy(alpha = alphaVal * emblemAlpha.value),
                                Color.White.copy(alpha = (alphaVal * 0.8f) * emblemAlpha.value),
                                SignalGold.copy(alpha = alphaVal * emblemAlpha.value),
                                Color.Transparent
                            ),
                            center = Offset(cx, cy)
                        ),
                        radius = rad,
                        center = Offset(cx, cy),
                        style = Stroke(width = if (idx == 0) 1.6.dp.toPx() else 1.1.dp.toPx())
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                // 3D Perspective Animated Corporate Emblem Container
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = emblemScale.value
                            scaleY = emblemScale.value
                            alpha = emblemAlpha.value
                            rotationX = tiltX.value
                            rotationY = tiltY.value
                            cameraDistance = 12f * density
                        }
                        .size(152.dp)
                        .liquidGlassSurface(
                            cornerRadius = 40.dp,
                            elevation = 18.dp,
                            surfaceColor = Color(0xCC0A1328),
                            accentTint = SignalGold.copy(alpha = 0.42f),
                            borderWidth = 1.2.dp
                        )
                        .drawWithContent {
                            drawContent()
                            val r = 40.dp.toPx()
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        SignalGold.copy(alpha = 0.65f),
                                        Color.White.copy(alpha = 0.28f),
                                        NeonCyan.copy(alpha = 0.55f)
                                    )
                                ),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                                style = Stroke(width = 1.6.dp.toPx())
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    NisanTvLogoMark(
                        size = 140.dp,
                        orbitalAngleDeg = continuousRayAngle,
                        showOrbitalHalo = true,
                        lightSweepFraction = lightSweep.value
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset(y = titleOffsetY.value.dp)
                        .alpha(titleAlpha.value)
                        .scale(0.95f + 0.05f * titleAlpha.value)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "NİSAN TV",
                            color = Color.White,
                            fontFamily = DisplayFontFamily,
                            fontSize = 31.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (2.6f + (1f - titleAlpha.value) * 3.2f).sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFFFDE047), Color(0xFFD97706))
                                    )
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "4K",
                                color = Color(0xFF080D18),
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val subtitleText = when {
                        !preloadingChannelName.isNullOrBlank() ->
                            "CANLI AÇILIYOR • ${preloadingChannelName.uppercase()}"
                        isCatalogReady -> "KURUMSAL YAYIN PLATFORMU"
                        else -> "YAYIN AĞI BAŞLATILIYOR..."
                    }
                    Text(
                        text = subtitleText,
                        color = if (!preloadingChannelName.isNullOrBlank()) NeonCyan else Color(0xFF94A3B8),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .width(210.dp)
                            .height(5.dp)
                            .neumorphicInset(cornerRadius = 3.dp, depth = 2.dp)
                            .clip(CircleShape)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progressAnim.value.coerceIn(0.05f, 1f))
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(SignalGold, NeonCyan, LavenderViolet)
                                    )
                                )
                        )
                    }
                }
            }
        }
    }
}
