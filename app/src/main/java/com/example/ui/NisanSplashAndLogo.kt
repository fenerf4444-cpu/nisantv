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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SignalGold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
 * Animated Fenerbahçe 5-Star Android TV Launch Splash Overlay.
 * Drives fluid 60fps Ken Burns motion, volumetric light rays, twinkling 5-star glints,
 * diagonal metallic crest sweep, and golden loading laser on top of the crest artwork
 * while the channel catalog initializes cleanly in the background.
 */
@Composable
fun NisanSplashOverlay(
    visible: Boolean,
    isCatalogReady: Boolean,
    preloadingChannelName: String? = null,
    onSplashComplete: () -> Unit
) {
    val emblemScale = remember { Animatable(0.84f) }
    val emblemAlpha = remember { Animatable(0f) }
    val lightSweep = remember { Animatable(-0.35f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleOffsetY = remember { Animatable(18f) }
    val progressAnim = remember { Animatable(0f) }
    var exiting by remember { mutableStateOf(false) }

    val infiniteTransition = rememberInfiniteTransition(label = "SplashMotionTransition")
    val continuousRayAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "SplashRayRotation"
    )
    val auraPulse by infiniteTransition.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "SplashAuraPulse"
    )
    val sparklePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "SplashSparklePhase"
    )
    val shimmerSlide by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "SplashBarShimmer"
    )

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        launch {
            emblemAlpha.animateTo(1f, tween(durationMillis = 210, easing = FastOutSlowInEasing))
        }
        launch {
            emblemScale.animateTo(
                targetValue = 1.03f,
                animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing)
            )
        }
        launch {
            delay(90L)
            lightSweep.animateTo(1.35f, tween(durationMillis = 620, easing = FastOutSlowInEasing))
        }
        launch {
            delay(100L)
            titleAlpha.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
        }
        launch {
            delay(100L)
            titleOffsetY.animateTo(0f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
        }
        launch {
            progressAnim.animateTo(1f, tween(durationMillis = 740, easing = FastOutSlowInEasing))
        }

        delay(760L)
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
        exit = fadeOut(animationSpec = tween(260)) + scaleOut(targetScale = 1.05f, animationSpec = tween(260))
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .testTag("nisan_splash_overlay")
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF0E2244),
                            Color(0xFF07132A),
                            Color(0xFF030812)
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
            val isLandscape = maxWidth > maxHeight
            val artworkWidth = if (isLandscape) {
                minOf(maxWidth * 0.72f, maxHeight * 1.18f)
            } else {
                minOf(maxWidth * 1.06f, maxHeight * 0.62f)
            }
            val artworkHeight = artworkWidth * (9f / 16f)

            // Rotating volumetric navy-blue & gold light beams + rising dust particles
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val cy = size.height * if (isLandscape) 0.40f else 0.41f
                val baseRadius = size.minDimension * 0.55f

                // Outer golden-blue atmospheric glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFACC15).copy(alpha = 0.22f * auraPulse * emblemAlpha.value),
                            Color(0xFF38BDF8).copy(alpha = 0.16f * emblemAlpha.value),
                            Color(0xFF0B254E).copy(alpha = 0.10f * emblemAlpha.value),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = baseRadius * 1.25f * auraPulse
                    ),
                    radius = baseRadius * 1.25f * auraPulse,
                    center = Offset(cx, cy)
                )

                // Soft rotating diagonal light shafts
                rotate(degrees = continuousRayAngle, pivot = Offset(cx, cy)) {
                    for (i in 0 until 6) {
                        val angle = i * 60f
                        rotate(degrees = angle, pivot = Offset(cx, cy)) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        if (i % 2 == 0) Color(0xFFFDE047).copy(alpha = 0.055f * emblemAlpha.value)
                                        else Color(0xFF38BDF8).copy(alpha = 0.055f * emblemAlpha.value),
                                        Color.Transparent
                                    ),
                                    startX = cx - baseRadius * 0.18f,
                                    endX = cx + baseRadius * 0.18f
                                ),
                                topLeft = Offset(cx - baseRadius * 0.18f, cy - baseRadius * 1.35f),
                                size = Size(baseRadius * 0.36f, baseRadius * 2.7f)
                            )
                        }
                    }
                }

                // Subtle rising golden ember/dust specks
                val particleSeeds = listOf(
                    0.18f to 0.10f, 0.26f to 0.42f, 0.33f to 0.78f,
                    0.67f to 0.25f, 0.74f to 0.61f, 0.82f to 0.88f,
                    0.42f to 0.32f, 0.58f to 0.71f, 0.23f to 0.86f,
                    0.77f to 0.18f, 0.48f to 0.05f, 0.61f to 0.50f
                )
                particleSeeds.forEachIndexed { idx, (xFrac, ySeed) ->
                    val drift = ((sparklePhase + ySeed) % 1f)
                    val px = size.width * xFrac + sin((sparklePhase + idx * 0.17f) * 2f * PI).toFloat() * 8.dp.toPx()
                    val py = size.height * (0.78f - drift * 0.62f)
                    val pAlpha = sin(drift * PI).toFloat().coerceIn(0f, 1f) * 0.65f * emblemAlpha.value
                    drawCircle(
                        color = if (idx % 3 == 0) Color(0xFFFDE047).copy(alpha = pAlpha)
                        else Color(0xFFFBBF24).copy(alpha = pAlpha * 0.85f),
                        radius = (if (idx % 2 == 0) 2.2f else 1.5f).dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                // Animated Crest & 5-Star Arch (seamless feathered radial edges)
                Box(
                    modifier = Modifier
                        .width(artworkWidth)
                        .height(artworkHeight)
                        .graphicsLayer {
                            scaleX = emblemScale.value * (0.985f + 0.02f * (auraPulse - 0.90f) / 0.22f)
                            scaleY = emblemScale.value * (0.985f + 0.02f * (auraPulse - 0.90f) / 0.22f)
                            alpha = emblemAlpha.value
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                        .drawWithContent {
                            drawContent()

                            // Diagonal specular sheen sweeping across the crest like a live GIF
                            val sweepX = lightSweep.value * size.width
                            if (lightSweep.value in -0.2f..1.25f) {
                                drawLine(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color(0xFFFFFBEB).copy(alpha = 0.26f),
                                            Color(0xFFFDE047).copy(alpha = 0.16f),
                                            Color.Transparent
                                        ),
                                        start = Offset(sweepX - size.width * 0.14f, 0f),
                                        end = Offset(sweepX + size.width * 0.14f, size.height)
                                    ),
                                    start = Offset(sweepX - size.width * 0.12f, 0f),
                                    end = Offset(sweepX + size.width * 0.12f, size.height),
                                    strokeWidth = size.width * 0.16f,
                                    blendMode = BlendMode.Plus
                                )
                            }

                            // Feather rectangular edges invisibly into the deep navy canvas
                            drawRect(
                                brush = Brush.radialGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.White,
                                        0.56f to Color.White,
                                        0.84f to Color.White.copy(alpha = 0.45f),
                                        1.0f to Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.5f, size.height * 0.47f),
                                    radius = size.height * 0.72f
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_splash_fb_crest_1797787525354),
                        contentDescription = "Fenerbahçe 5 Yıldız Açılış Animasyonu",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Twinkling golden star glints over the 5-star arch
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stars = listOf(
                            0.382f to 0.215f,
                            0.440f to 0.155f,
                            0.500f to 0.130f,
                            0.560f to 0.155f,
                            0.618f to 0.215f
                        )
                        stars.forEachIndexed { idx, (fx, fy) ->
                            val localPhase = (sparklePhase + idx * 0.19f) % 1f
                            val twinkle = (cos(localPhase * 2f * PI).toFloat() * 0.5f + 0.5f)
                            val glintAlpha = (0.18f + 0.78f * twinkle * twinkle) * emblemAlpha.value
                            val center = Offset(size.width * fx, size.height * fy)
                            val arm = (4.5f + 7f * twinkle).dp.toPx()

                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color(0xFFFFFBEB).copy(alpha = glintAlpha),
                                        Color(0xFFFACC15).copy(alpha = glintAlpha * 0.45f),
                                        Color.Transparent
                                    ),
                                    center = center,
                                    radius = arm * 1.4f
                                ),
                                radius = arm * 1.4f,
                                center = center
                            )
                            drawLine(
                                color = Color(0xFFFFFBEB).copy(alpha = glintAlpha),
                                start = Offset(center.x - arm, center.y),
                                end = Offset(center.x + arm, center.y),
                                strokeWidth = 1.4.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = Color(0xFFFFFBEB).copy(alpha = glintAlpha),
                                start = Offset(center.x, center.y - arm),
                                end = Offset(center.x, center.y + arm),
                                strokeWidth = 1.4.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                // Wordmark & glowing gold loading laser directly beneath the crest
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset(y = (if (isLandscape) (-26).dp else (-18).dp) + titleOffsetY.value.dp)
                        .alpha(titleAlpha.value)
                        .scale(0.95f + 0.05f * titleAlpha.value)
                ) {
                    Text(
                        text = "FENERBAHÇE",
                        color = Color(0xFFF8F4E3),
                        fontFamily = DisplayFontFamily,
                        fontSize = if (isLandscape) 34.sp else 32.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (2.2f + (1f - titleAlpha.value) * 3.0f).sp
                    )
                    Text(
                        text = "LAUNCHER",
                        color = Color(0xFFFACC15),
                        fontFamily = DisplayFontFamily,
                        fontSize = if (isLandscape) 20.sp else 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (4.2f + (1f - titleAlpha.value) * 2.5f).sp,
                        modifier = Modifier.offset(y = (-3).dp)
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "ANDROID TV",
                            color = Color(0xFFE2E8F0),
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.8.sp
                        )
                        // Clean miniature Android dome emblem drawn with Canvas (API 21+ safe)
                        Canvas(modifier = Modifier.size(width = 16.dp, height = 11.dp)) {
                            val w = size.width
                            val h = size.height
                            val path = Path().apply {
                                moveTo(w * 0.1f, h * 0.92f)
                                cubicTo(w * 0.1f, h * 0.25f, w * 0.9f, h * 0.25f, w * 0.9f, h * 0.92f)
                                close()
                            }
                            drawPath(path = path, color = Color(0xFFF8FAFC))
                            drawLine(
                                color = Color(0xFFF8FAFC),
                                start = Offset(w * 0.30f, h * 0.42f),
                                end = Offset(w * 0.18f, h * 0.08f),
                                strokeWidth = 1.4.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = Color(0xFFF8FAFC),
                                start = Offset(w * 0.70f, h * 0.42f),
                                end = Offset(w * 0.82f, h * 0.08f),
                                strokeWidth = 1.4.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawCircle(
                                color = Color(0xFF07132A),
                                radius = 1.2.dp.toPx(),
                                center = Offset(w * 0.36f, h * 0.68f)
                            )
                            drawCircle(
                                color = Color(0xFF07132A),
                                radius = 1.2.dp.toPx(),
                                center = Offset(w * 0.64f, h * 0.68f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (isLandscape) 18.dp else 22.dp))

                    // Golden shimmer laser progress bar matching the attached launch graphic
                    val filled = progressAnim.value.coerceIn(0.08f, 1f)
                    Canvas(
                        modifier = Modifier
                            .width(236.dp)
                            .height(6.dp)
                    ) {
                        val barH = 2.8.dp.toPx()
                        val topY = (size.height - barH) * 0.5f
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.18f),
                            topLeft = Offset(0f, topY),
                            size = Size(size.width, barH),
                            cornerRadius = CornerRadius(barH, barH)
                        )
                        val filledW = size.width * filled
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xFFB45309).copy(alpha = 0.6f),
                                    Color(0xFFFACC15),
                                    Color(0xFFFFFBEB),
                                    Color(0xFFFACC15)
                                ),
                                startX = 0f,
                                endX = filledW
                            ),
                            topLeft = Offset(0f, topY),
                            size = Size(filledW, barH),
                            cornerRadius = CornerRadius(barH, barH)
                        )
                        // Glowing animated beam head sweeping across the track
                        val glowX = (size.width * shimmerSlide).coerceIn(0f, size.width)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFFFFFBEB).copy(alpha = 0.9f),
                                    Color(0xFFFACC15).copy(alpha = 0.45f),
                                    Color.Transparent
                                ),
                                center = Offset(glowX, size.height * 0.5f),
                                radius = 16.dp.toPx()
                            ),
                            radius = 16.dp.toPx(),
                            center = Offset(glowX, size.height * 0.5f)
                        )
                    }

                    Spacer(modifier = Modifier.height(7.dp))

                    val subtitleText = when {
                        !preloadingChannelName.isNullOrBlank() ->
                            "YÜKLENİYOR • ${preloadingChannelName.uppercase()}"
                        else -> "YÜKLENİYOR..."
                    }
                    Text(
                        text = subtitleText,
                        color = if (!preloadingChannelName.isNullOrBlank()) NeonCyan else Color(0xFFCBD5E1),
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                }
            }
        }
    }
}
