package com.nova.assistant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nova.assistant.domain.AvatarCueType
import com.nova.assistant.domain.AvatarGazeMath
import com.nova.assistant.domain.AvatarScreenCue
import com.nova.assistant.domain.NovaAvatarState
import com.nova.assistant.domain.ScrollDirection
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun NovaAvatarCanvas(
    state: NovaAvatarState,
    voiceLevel: Float = 0f,
    size: Dp = 64.dp,
    modifier: Modifier = Modifier,
    isRecordingDemo: Boolean = false,
    screenCue: AvatarScreenCue? = null,
    avatarScreenCenter: Offset? = null,
    isDragging: Boolean = false,
    dragVelocity: Offset = Offset.Zero,
    compactMode: Boolean = false,
    paused: Boolean = false
) {
    val displayMetrics = LocalContext.current.resources.displayMetrics
    val screenWidthPx = displayMetrics.widthPixels.toFloat().coerceAtLeast(320f)
    val screenHeightPx = displayMetrics.heightPixels.toFloat().coerceAtLeast(480f)

    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isLifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val isAnimating = !paused && isLifecycleStarted

    val needsContinuousBreath = isAnimating && (
        state == NovaAvatarState.LISTENING ||
            state == NovaAvatarState.SPEAKING ||
            state == NovaAvatarState.THINKING ||
            isRecordingDemo ||
            isDragging
        )

    val breathPhase = if (needsContinuousBreath) {
        val transition = rememberInfiniteTransition(label = "nova_breath")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "breath"
        )
        value
    } else {
        0f
    }

    val speechWave = if (isAnimating && state == NovaAvatarState.SPEAKING) {
        val transition = rememberInfiniteTransition(label = "nova_speech_wave")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 460, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "speech_wave"
        )
        value
    } else {
        0f
    }

    val recordPulse = if (isAnimating && isRecordingDemo) {
        val transition = rememberInfiniteTransition(label = "nova_record_pulse")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "record_pulse"
        )
        value
    } else {
        0f
    }

    // Autonomous gesture targets (blinks, idle jumps, happy > < eyes, turns, zooms)
    var blinkTarget by remember { mutableFloatStateOf(0f) }
    var autoYaw by remember { mutableFloatStateOf(0f) }
    var autoPitch by remember { mutableFloatStateOf(0f) }
    var autoJump by remember { mutableFloatStateOf(0f) }
    var autoSquash by remember { mutableFloatStateOf(0f) }
    var autoZoom by remember { mutableFloatStateOf(1f) }
    var autoHappyEyes by remember { mutableFloatStateOf(0f) }

    // Reactive gesture targets driven by real user taps, scrolls, inputs, and app switches
    var cueYaw by remember { mutableFloatStateOf(0f) }
    var cuePitch by remember { mutableFloatStateOf(0f) }
    var cueJump by remember { mutableFloatStateOf(0f) }
    var cueSquash by remember { mutableFloatStateOf(0f) }
    var cueZoom by remember { mutableFloatStateOf(1f) }
    var cueHappyEyes by remember { mutableFloatStateOf(0f) }
    var cueActive by remember { mutableStateOf(false) }

    // Natural randomized blinking loop (suspended cleanly when paused or off-screen)
    LaunchedEffect(isAnimating) {
        if (!isAnimating) {
            blinkTarget = 0f
            return@LaunchedEffect
        }
        while (true) {
            delay(Random.nextLong(3000L, 5800L))
            blinkTarget = 1f
            delay(115L)
            blinkTarget = 0f
            if (Random.nextFloat() < 0.24f) {
                delay(110L)
                blinkTarget = 1f
                delay(100L)
                blinkTarget = 0f
            }
        }
    }

    // Playful character idle / thinking / speaking / error choreography (suspended when hidden/paused)
    LaunchedEffect(state, isAnimating, compactMode) {
        autoYaw = 0f
        autoPitch = 0f
        autoJump = 0f
        autoSquash = 0f
        autoZoom = 1f
        autoHappyEyes = 0f

        if (!isAnimating) return@LaunchedEffect

        while (true) {
            when (state) {
                NovaAvatarState.THINKING -> {
                    autoPitch = -0.45f
                    autoJump = 0.16f
                    autoYaw = -0.58f
                    delay(650L)
                    autoYaw = 0.58f
                    delay(650L)
                }

                NovaAvatarState.LISTENING -> {
                    autoYaw = 0f
                    autoPitch = -0.10f
                    autoZoom = 1.10f
                    delay(900L)
                }

                NovaAvatarState.SPEAKING -> {
                    autoYaw = (Random.nextFloat() * 0.24f - 0.12f)
                    autoPitch = -0.06f
                    if (Random.nextFloat() < 0.28f) {
                        autoHappyEyes = 1f
                        delay(340L)
                        autoHappyEyes = 0f
                    }
                    delay(950L)
                }

                NovaAvatarState.ERROR -> {
                    autoZoom = 1.06f
                    autoYaw = -0.52f
                    delay(120L)
                    autoYaw = 0.52f
                    delay(120L)
                    autoYaw = -0.35f
                    delay(120L)
                    autoYaw = 0f
                    autoZoom = 1f
                    delay(2000L)
                }

                NovaAvatarState.OFFLINE -> {
                    autoZoom = 0.94f
                    autoPitch = 0.14f
                    autoYaw = 0f
                    delay(2400L)
                }

                NovaAvatarState.IDLE -> {
                    if (compactMode) {
                        delay(4000L)
                        continue
                    }
                    delay(Random.nextLong(4200L, 7600L))
                    if (cueActive || isDragging) continue

                    when (Random.nextInt(4)) {
                        // Gesture 0: Crouch -> Big Jump -> Squash landing -> Happy > < eyes!
                        0 -> {
                            autoSquash = 0.20f
                            delay(130L)
                            autoJump = 0.85f
                            autoSquash = -0.16f
                            delay(240L)
                            autoJump = 0f
                            autoSquash = 0.22f
                            autoHappyEyes = 1f
                            delay(280L)
                            autoSquash = 0f
                            delay(340L)
                            autoHappyEyes = 0f
                        }
                        // Gesture 1: Turn curiously left then up-right + subtle zoom perk
                        1 -> {
                            autoYaw = -0.68f
                            autoPitch = -0.18f
                            delay(560L)
                            autoYaw = 0.65f
                            autoPitch = -0.32f
                            autoZoom = 1.11f
                            delay(650L)
                            autoYaw = 0f
                            autoPitch = 0f
                            autoZoom = 1f
                        }
                        // Gesture 2: Cheerful micro-hop + > < wink
                        2 -> {
                            autoJump = 0.42f
                            autoSquash = -0.10f
                            autoHappyEyes = 1f
                            delay(220L)
                            autoJump = 0f
                            autoSquash = 0.15f
                            delay(220L)
                            autoSquash = 0f
                            delay(260L)
                            autoHappyEyes = 0f
                        }
                        // Gesture 3: Gentle attentive zoom forward & back
                        else -> {
                            autoZoom = 1.13f
                            autoPitch = -0.14f
                            delay(520L)
                            autoZoom = 1f
                            autoPitch = 0f
                        }
                    }
                }
            }
        }
    }

    // Live Demonstration & Screen Interaction Cue Choreography (taps, inputs, scrolls, switches)
    LaunchedEffect(screenCue?.id, isAnimating) {
        if (!isAnimating) return@LaunchedEffect
        val cue = screenCue ?: return@LaunchedEffect
        cueActive = true

        val refX = avatarScreenCenter?.x ?: (screenWidthPx * 0.5f)
        val refY = avatarScreenCenter?.y ?: (screenHeightPx * 0.14f)

        when (cue.type) {
            AvatarCueType.TAP_LOOK -> {
                val tx = cue.targetScreenX
                val ty = cue.targetScreenY
                if (tx != null && ty != null) {
                    val gaze = AvatarGazeMath.computeLookAngles(
                        avatarCenterX = refX,
                        avatarCenterY = refY,
                        targetX = tx,
                        targetY = ty,
                        screenWidth = screenWidthPx,
                        screenHeight = screenHeightPx
                    )
                    cueYaw = gaze.yaw
                    cuePitch = gaze.pitch
                }
                cueZoom = 1.14f
                cueJump = 0.24f
                cueSquash = -0.08f
                delay(160L)
                cueJump = 0f
                cueSquash = 0.10f
                delay(140L)
                cueSquash = 0f
                delay(1300L)
                cueYaw = 0f
                cuePitch = 0f
                cueZoom = 1f
                delay(280L)
                cueActive = false
            }

            AvatarCueType.INPUT_TEXT -> {
                val tx = cue.targetScreenX
                val ty = cue.targetScreenY
                if (tx != null && ty != null) {
                    val gaze = AvatarGazeMath.computeLookAngles(
                        avatarCenterX = refX,
                        avatarCenterY = refY,
                        targetX = tx,
                        targetY = ty,
                        screenWidth = screenWidthPx,
                        screenHeight = screenHeightPx
                    )
                    cueYaw = gaze.yaw
                    cuePitch = gaze.pitch
                }
                cueHappyEyes = 1f
                cueJump = 0.28f
                cueZoom = 1.10f
                delay(200L)
                cueJump = 0f
                cueSquash = 0.12f
                delay(220L)
                cueSquash = 0f
                cueHappyEyes = 0f
                delay(900L)
                cueYaw = 0f
                cuePitch = 0f
                cueZoom = 1f
                delay(260L)
                cueActive = false
            }

            AvatarCueType.SCROLL -> {
                val dir = cue.direction ?: ScrollDirection.DOWN
                val scrollGaze = AvatarGazeMath.computeScrollReaction(dir)
                val horizLook = if (cue.targetScreenX != null && cue.targetScreenY != null &&
                    (dir == ScrollDirection.UP || dir == ScrollDirection.DOWN)
                ) {
                    AvatarGazeMath.computeLookAngles(
                        avatarCenterX = refX,
                        avatarCenterY = refY,
                        targetX = cue.targetScreenX,
                        targetY = cue.targetScreenY,
                        screenWidth = screenWidthPx,
                        screenHeight = screenHeightPx
                    ).yaw * 0.45f
                } else {
                    0f
                }

                cueYaw = (scrollGaze.yaw + horizLook).coerceIn(-1f, 1f)
                cuePitch = scrollGaze.pitch
                when (dir) {
                    ScrollDirection.UP -> {
                        cueJump = 0.48f
                        cueSquash = -0.14f
                        cueZoom = 1.07f
                    }
                    ScrollDirection.DOWN -> {
                        cueJump = 0f
                        cueSquash = 0.20f
                        cueZoom = 1.07f
                    }
                    ScrollDirection.LEFT, ScrollDirection.RIGHT -> {
                        cueJump = 0.24f
                        cueSquash = -0.08f
                        cueZoom = 1.08f
                    }
                }
                delay(240L)
                cueJump = 0f
                cueSquash = 0f
                delay(620L)
                cueYaw = 0f
                cuePitch = 0f
                cueZoom = 1f
                delay(240L)
                cueActive = false
            }

            AvatarCueType.APP_SWITCH, AvatarCueType.HAPPY_TAP -> {
                cueYaw = 0f
                cuePitch = -0.12f
                cueSquash = 0.16f
                delay(90L)
                cueJump = 0.82f
                cueSquash = -0.15f
                cueZoom = 1.15f
                cueHappyEyes = 1f
                delay(230L)
                cueJump = 0f
                cueSquash = 0.20f
                delay(220L)
                cueSquash = 0f
                cueZoom = 1f
                delay(260L)
                cueHappyEyes = 0f
                cuePitch = 0f
                delay(200L)
                cueActive = false
            }
        }
    }

    val dragVisual = remember(isDragging, dragVelocity) {
        if (isDragging) {
            AvatarGazeMath.computeDragVisual(dragVelocity.x, dragVelocity.y)
        } else {
            null
        }
    }

    val desiredYaw = when {
        dragVisual != null -> dragVisual.lookYaw
        cueActive -> cueYaw
        else -> autoYaw
    }
    val desiredPitch = when {
        dragVisual != null -> dragVisual.lookPitch
        cueActive -> cuePitch
        else -> autoPitch
    }
    val desiredJump = when {
        dragVisual != null -> 0.14f
        cueJump > 0.01f -> cueJump
        else -> autoJump
    }
    val desiredSquash = when {
        dragVisual != null -> dragVisual.stretchFactor
        abs(cueSquash) > 0.01f -> cueSquash
        else -> autoSquash
    }
    val desiredZoom = when {
        dragVisual != null -> 1.06f
        cueZoom != 1f -> cueZoom
        else -> autoZoom
    }
    val desiredHappy = maxOf(cueHappyEyes, autoHappyEyes)
    val desiredTilt = dragVisual?.tiltDegrees ?: (desiredYaw * 5.5f)

    // Smooth, springy animation interpolations
    val yaw by animateFloatAsState(
        targetValue = desiredYaw,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 280f),
        label = "yaw"
    )
    val pitch by animateFloatAsState(
        targetValue = desiredPitch,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 280f),
        label = "pitch"
    )
    val jumpAmount by animateFloatAsState(
        targetValue = if (compactMode) desiredJump * 0.35f else desiredJump,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 360f),
        label = "jump"
    )
    val squashStretch by animateFloatAsState(
        targetValue = desiredSquash,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = 420f),
        label = "squash"
    )
    val zoomScale by animateFloatAsState(
        targetValue = desiredZoom,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 320f),
        label = "zoom"
    )
    val tiltDeg by animateFloatAsState(
        targetValue = desiredTilt,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 300f),
        label = "tilt"
    )
    val blinkProgress by animateFloatAsState(
        targetValue = blinkTarget,
        animationSpec = tween(durationMillis = 85, easing = FastOutSlowInEasing),
        label = "blink"
    )
    val happyProgress by animateFloatAsState(
        targetValue = desiredHappy,
        animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
        label = "happy"
    )
    val smoothVoice by animateFloatAsState(
        targetValue = voiceLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 85),
        label = "voice"
    )

    // Orb color palette faithful to the reference cyan-to-mint orb
    val topLeftColor = when (state) {
        NovaAvatarState.OFFLINE -> Color(0xFF47889D)
        NovaAvatarState.ERROR -> Color(0xFFFB7185)
        NovaAvatarState.THINKING -> Color(0xFF17C8FA)
        else -> Color(0xFF09D1F9)
    }
    val midColor = when (state) {
        NovaAvatarState.OFFLINE -> Color(0xFF3E9591)
        NovaAvatarState.ERROR -> Color(0xFFF59E0B)
        else -> Color(0xFF15DFD2)
    }
    val bottomRightColor = when (state) {
        NovaAvatarState.OFFLINE -> Color(0xFF3E9D85)
        NovaAvatarState.ERROR -> Color(0xFFFBBF24)
        NovaAvatarState.LISTENING -> Color(0xFF34F5A5)
        else -> Color(0xFF2CEE9D)
    }
    val glowColor = when (state) {
        NovaAvatarState.OFFLINE -> Color(0xFF3E9D85)
        NovaAvatarState.ERROR -> Color(0xFFFB7185)
        else -> Color(0xFF24E8A6)
    }

    val chevronPath = remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        val baseRadius = if (compactMode) minOf(w, h) * 0.37f else minOf(w, h) * 0.305f
        val groundY = if (compactMode) h * 0.87f else h * 0.82f

        val breath = sin(breathPhase) * 0.022f
        val speakingBounce = if (state == NovaAvatarState.SPEAKING) {
            abs(sin(speechWave)) * (0.09f + smoothVoice * 0.06f)
        } else {
            0f
        }
        val listeningPulse = if (state == NovaAvatarState.LISTENING) {
            smoothVoice * 0.09f
        } else {
            0f
        }

        val totalJump = (jumpAmount + speakingBounce).coerceAtLeast(0f)
        val orbScale = (zoomScale + breath + listeningPulse).coerceIn(0.84f, 1.24f)
        val radius = baseRadius * orbScale

        // Squash & stretch radii preserving area
        val s = squashStretch.coerceIn(-0.22f, 0.25f)
        val scaleX = 1f + s
        val scaleY = 1f - s * 0.82f

        val restCenterY = groundY - radius * scaleY - baseRadius * 0.09f
        val jumpLiftPx = totalJump * baseRadius * 0.56f
        val orbCenter = Offset(
            x = w / 2f + yaw * baseRadius * 0.06f,
            y = (restCenterY - jumpLiftPx).coerceAtLeast(radius * scaleY + h * 0.04f)
        )

        // 1. Soft mint-cyan ground shadow / underglow (shrinks & dims during jumps, widens on squash)
        val shadowLiftFactor = (1f - totalJump * 0.42f).coerceIn(0.42f, 1f)
        val shadowW = radius * (1.06f + s * 0.6f) * shadowLiftFactor
        val shadowH = radius * 0.24f * shadowLiftFactor
        val shadowCenter = Offset(w / 2f + yaw * baseRadius * 0.04f, groundY)

        if (shadowW > 1f) {
            withTransform({
                translate(left = shadowCenter.x, top = shadowCenter.y)
                scale(scaleX = 1f, scaleY = (shadowH / shadowW).coerceAtLeast(0.15f), pivot = Offset.Zero)
            }) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = 0.52f * shadowLiftFactor),
                            glowColor.copy(alpha = 0.16f * shadowLiftFactor),
                            Color.Transparent
                        ),
                        center = Offset.Zero,
                        radius = shadowW
                    ),
                    radius = shadowW,
                    center = Offset.Zero
                )
            }
        }

        // 2. Subtle ambient aura behind orb
        val auraScale = when (state) {
            NovaAvatarState.LISTENING -> 1.48f + smoothVoice * 0.30f
            NovaAvatarState.SPEAKING -> 1.42f + abs(sin(speechWave)) * 0.14f
            NovaAvatarState.THINKING -> 1.38f
            else -> 1.32f
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    glowColor.copy(alpha = if (state == NovaAvatarState.OFFLINE) 0.12f else 0.24f),
                    Color.Transparent
                ),
                center = orbCenter,
                radius = radius * auraScale
            ),
            radius = radius * auraScale,
            center = orbCenter
        )

        // Active listening pulse ring or demonstration recording indicator ring
        if (state == NovaAvatarState.LISTENING) {
            drawCircle(
                color = Color(0xFF34F5A5).copy(alpha = 0.55f),
                radius = radius * (1.16f + smoothVoice * 0.18f),
                center = orbCenter,
                style = Stroke(width = baseRadius * 0.06f)
            )
        } else if (isRecordingDemo) {
            drawCircle(
                color = Color(0xFFF87171).copy(alpha = 0.40f + recordPulse * 0.45f),
                radius = radius * (1.15f + recordPulse * 0.07f),
                center = orbCenter,
                style = Stroke(width = baseRadius * 0.065f)
            )
        }

        // 3. Orb body + 2.5D spherical eyes inside unified squash-stretch & tilt transform
        withTransform({
            rotate(degrees = tiltDeg, pivot = orbCenter)
            scale(scaleX = scaleX, scaleY = scaleY, pivot = orbCenter)
        }) {
            // Luminous cyan-to-mint spherical gradient
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(topLeftColor, midColor, bottomRightColor),
                    start = Offset(orbCenter.x - radius * 0.72f, orbCenter.y - radius * 0.78f),
                    end = Offset(orbCenter.x + radius * 0.78f, orbCenter.y + radius * 0.78f)
                ),
                radius = radius,
                center = orbCenter
            )

            // Soft spherical top-left specular bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (state == NovaAvatarState.OFFLINE) 0.08f else 0.19f),
                        Color.Transparent
                    ),
                    center = Offset(orbCenter.x - radius * 0.28f, orbCenter.y - radius * 0.34f),
                    radius = radius * 0.78f
                ),
                radius = radius,
                center = orbCenter
            )

            // Subtle lower rim shading for depth
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xFF065F46).copy(alpha = 0.14f)
                    ),
                    center = Offset(orbCenter.x - radius * 0.15f, orbCenter.y - radius * 0.18f),
                    radius = radius * 1.05f
                ),
                radius = radius,
                center = orbCenter
            )

            // 4. Eyes projected on sphere surface (supports 3D wrap turn, blink, sleepy, and > < happy squint)
            val maxYawRad = 0.80f
            val maxPitchRad = 0.62f
            val eyeSepRad = 0.30f

            val baseEyeW = radius * 0.145f
            val baseEyeH = when (state) {
                NovaAvatarState.LISTENING -> radius * 0.295f
                NovaAvatarState.OFFLINE -> radius * 0.095f
                else -> radius * 0.265f
            }

            val eyeColor = Color.White.copy(alpha = if (state == NovaAvatarState.OFFLINE) 0.82f else 0.98f)
            val useHappyChevrons = happyProgress > 0.35f && state != NovaAvatarState.OFFLINE

            listOf(-1f, 1f).forEach { side ->
                val theta = yaw * maxYawRad + side * eyeSepRad
                val foreshorten = cos(theta).coerceIn(0.28f, 1.0f)

                val cx = orbCenter.x + radius * 0.90f * sin(theta)
                val sphereCurveLift = (1f - cos(theta)) * radius * 0.07f
                val cy = orbCenter.y + radius * (sin(pitch * maxPitchRad) * 0.76f - 0.03f) - sphereCurveLift

                if (useHappyChevrons) {
                    val chevronScale = (0.55f + happyProgress * 0.45f) * radius * 0.125f
                    val cw = chevronScale * foreshorten
                    val ch = chevronScale * 0.72f
                    chevronPath.reset()
                    if (side < 0f) {
                        // Left eye '>'
                        chevronPath.moveTo(cx - cw * 0.75f, cy - ch)
                        chevronPath.lineTo(cx + cw * 0.65f, cy)
                        chevronPath.lineTo(cx - cw * 0.75f, cy + ch)
                    } else {
                        // Right eye '<'
                        chevronPath.moveTo(cx + cw * 0.75f, cy - ch)
                        chevronPath.lineTo(cx - cw * 0.65f, cy)
                        chevronPath.lineTo(cx + cw * 0.75f, cy + ch)
                    }
                    drawPath(
                        path = chevronPath,
                        color = eyeColor,
                        style = Stroke(
                            width = radius * 0.088f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                } else {
                    val eyeW = (baseEyeW * foreshorten).coerceAtLeast(radius * 0.055f)
                    val eyeH = (baseEyeH * (1f - blinkProgress * 0.88f)).coerceAtLeast(radius * 0.042f)
                    drawRoundRect(
                        color = eyeColor,
                        topLeft = Offset(cx - eyeW / 2f, cy - eyeH / 2f),
                        size = Size(eyeW, eyeH),
                        cornerRadius = CornerRadius(eyeW * 0.5f, eyeW * 0.5f)
                    )
                }
            }
        }
    }
}
