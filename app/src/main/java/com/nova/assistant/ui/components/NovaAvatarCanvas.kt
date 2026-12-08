package com.nova.assistant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nova.assistant.domain.NovaAvatarState
import com.nova.assistant.ui.theme.NovaAmber
import com.nova.assistant.ui.theme.NovaCoral
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaEmerald
import com.nova.assistant.ui.theme.NovaIndigo
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun NovaAvatarCanvas(
    state: NovaAvatarState,
    voiceLevel: Float = 0f,
    size: Dp = 64.dp,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "nova_avatar")

    val breathPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "breath"
    )

    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit"
    )

    val speechWave by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "speech_wave"
    )

    // Natural randomized blinking and subtle eye-gaze drift
    var blinkTarget by remember { mutableFloatStateOf(0f) }
    var gazeXTarget by remember { mutableFloatStateOf(0f) }
    var gazeYTarget by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(2400L, 4600L))
            blinkTarget = 1f
            delay(130L)
            blinkTarget = 0f
            if (Random.nextFloat() < 0.22f) {
                delay(120L)
                blinkTarget = 1f
                delay(110L)
                blinkTarget = 0f
            }
        }
    }

    LaunchedEffect(state) {
        while (true) {
            when (state) {
                NovaAvatarState.THINKING -> {
                    gazeXTarget = Random.nextFloat() * 0.6f - 0.3f
                    gazeYTarget = -0.35f
                    delay(900L)
                }
                NovaAvatarState.LISTENING -> {
                    gazeXTarget = 0f
                    gazeYTarget = -0.08f
                    delay(1200L)
                }
                else -> {
                    gazeXTarget = Random.nextFloat() * 0.5f - 0.25f
                    gazeYTarget = Random.nextFloat() * 0.24f - 0.12f
                    delay(Random.nextLong(1700L, 3200L))
                }
            }
        }
    }

    val blinkProgress by animateFloatAsState(
        targetValue = blinkTarget,
        animationSpec = tween(durationMillis = 90, easing = FastOutSlowInEasing),
        label = "blink"
    )
    val gazeX by animateFloatAsState(
        targetValue = gazeXTarget,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "gazeX"
    )
    val gazeY by animateFloatAsState(
        targetValue = gazeYTarget,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "gazeY"
    )
    val smoothVoice by animateFloatAsState(
        targetValue = voiceLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 90),
        label = "voice"
    )

    val accentColor = when (state) {
        NovaAvatarState.IDLE -> NovaCyan
        NovaAvatarState.LISTENING -> NovaEmerald
        NovaAvatarState.THINKING -> NovaIndigo
        NovaAvatarState.SPEAKING -> NovaCyan
        NovaAvatarState.OFFLINE -> NovaAmber
        NovaAvatarState.ERROR -> NovaCoral
    }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val center = Offset(w / 2f, h / 2f)
        val baseRadius = minOf(w, h) * 0.36f
        val breathScale = 1f + sin(breathPhase) * 0.025f
        val headRadius = baseRadius * breathScale

        // Outer ambient aura
        val auraBoost = when (state) {
            NovaAvatarState.LISTENING -> 0.16f + smoothVoice * 0.28f
            NovaAvatarState.SPEAKING -> 0.18f + ((sin(speechWave) + 1f) * 0.08f)
            NovaAvatarState.THINKING -> 0.15f
            else -> 0.08f
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.42f),
                    accentColor.copy(alpha = 0.05f),
                    Color.Transparent
                ),
                center = center,
                radius = headRadius * (1.42f + auraBoost)
            ),
            radius = headRadius * (1.42f + auraBoost),
            center = center
        )

        // State-specific active rings
        if (state == NovaAvatarState.LISTENING) {
            val ringRadius = headRadius * (1.14f + smoothVoice * 0.22f)
            drawCircle(
                color = NovaEmerald.copy(alpha = 0.72f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = w * 0.032f)
            )
        } else if (state == NovaAvatarState.THINKING) {
            val arcRadius = headRadius * 1.18f
            drawArc(
                color = NovaIndigo,
                startAngle = orbitAngle,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = w * 0.036f, cap = StrokeCap.Round)
            )
            drawArc(
                color = NovaCyan.copy(alpha = 0.6f),
                startAngle = orbitAngle + 180f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = w * 0.025f, cap = StrokeCap.Round)
            )
        } else if (state == NovaAvatarState.SPEAKING) {
            val pulse = 1.12f + (sin(speechWave) + 1f) * 0.05f
            drawCircle(
                color = NovaCyan.copy(alpha = 0.55f),
                radius = headRadius * pulse,
                center = center,
                style = Stroke(width = w * 0.028f)
            )
        }

        // Head shell with subtle vertical bobbing
        val bobY = when (state) {
            NovaAvatarState.SPEAKING -> sin(speechWave) * headRadius * 0.035f
            else -> sin(breathPhase) * headRadius * 0.025f
        }
        val headCenter = Offset(center.x, center.y + bobY)

        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF19273D),
                    Color(0xFF0C121E)
                ),
                startY = headCenter.y - headRadius,
                endY = headCenter.y + headRadius
            ),
            radius = headRadius,
            center = headCenter
        )
        drawCircle(
            color = accentColor.copy(alpha = 0.85f),
            radius = headRadius,
            center = headCenter,
            style = Stroke(width = w * 0.032f)
        )

        // Visor / inner face plate
        val visorW = headRadius * 1.42f
        val visorH = headRadius * 0.92f
        drawRoundRect(
            color = Color(0xFF080D16),
            topLeft = Offset(headCenter.x - visorW / 2f, headCenter.y - visorH * 0.42f),
            size = Size(visorW, visorH),
            cornerRadius = CornerRadius(visorH * 0.42f, visorH * 0.42f)
        )

        // Eyebrows (subtle expressions)
        val browOffsetY = when (state) {
            NovaAvatarState.LISTENING -> -headRadius * 0.06f
            NovaAvatarState.THINKING -> -headRadius * 0.04f
            NovaAvatarState.ERROR -> headRadius * 0.04f
            else -> 0f
        }
        val eyeSpacing = headRadius * 0.36f
        val eyeY = headCenter.y - headRadius * 0.09f
        val eyeW = headRadius * 0.24f
        val baseEyeH = when (state) {
            NovaAvatarState.LISTENING -> headRadius * 0.27f
            NovaAvatarState.OFFLINE -> headRadius * 0.14f
            else -> headRadius * 0.22f
        }
        val currentEyeH = (baseEyeH * (1f - blinkProgress * 0.88f)).coerceAtLeast(headRadius * 0.028f)

        val gazeShiftX = gazeX * headRadius * 0.09f
        val gazeShiftY = gazeY * headRadius * 0.07f

        // Left & Right Eyes
        listOf(-1f, 1f).forEach { side ->
            val cx = headCenter.x + side * eyeSpacing + gazeShiftX
            val cy = eyeY + gazeShiftY

            // Subtle brow line
            val browTilt = if (state == NovaAvatarState.THINKING && side > 0f) -headRadius * 0.04f else 0f
            drawLine(
                color = accentColor.copy(alpha = 0.65f),
                start = Offset(cx - eyeW * 0.55f, eyeY - headRadius * 0.22f + browOffsetY),
                end = Offset(cx + eyeW * 0.55f, eyeY - headRadius * 0.22f + browOffsetY + browTilt),
                strokeWidth = headRadius * 0.045f,
                cap = StrokeCap.Round
            )

            // Eye glow
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(cx - eyeW / 2f, cy - currentEyeH / 2f),
                size = Size(eyeW, currentEyeH),
                cornerRadius = CornerRadius(eyeW * 0.5f, eyeW * 0.5f)
            )

            // Specular highlight when eye is open
            if (blinkProgress < 0.45f) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = eyeW * 0.16f,
                    center = Offset(cx - eyeW * 0.14f, cy - currentEyeH * 0.18f)
                )
            }
        }

        // Animated Mouth (lip-sync in speaking, smile in idle, attentive 'o' in listening, flat/line in offline/error)
        val mouthY = headCenter.y + headRadius * 0.27f
        when (state) {
            NovaAvatarState.SPEAKING -> {
                val openness = ((sin(speechWave) + 1f) * 0.5f * 0.72f + (cos(speechWave * 1.7f) + 1f) * 0.14f)
                    .coerceIn(0.15f, 1f)
                val mouthW = headRadius * (0.34f + (1f - openness) * 0.14f)
                val mouthH = headRadius * (0.07f + openness * 0.22f)
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(headCenter.x - mouthW / 2f, mouthY - mouthH / 2f),
                    size = Size(mouthW, mouthH),
                    cornerRadius = CornerRadius(mouthH * 0.5f, mouthH * 0.5f)
                )
            }

            NovaAvatarState.LISTENING -> {
                val listenOpen = headRadius * (0.08f + smoothVoice * 0.12f)
                drawRoundRect(
                    color = NovaEmerald,
                    topLeft = Offset(headCenter.x - headRadius * 0.14f, mouthY - listenOpen / 2f),
                    size = Size(headRadius * 0.28f, listenOpen),
                    cornerRadius = CornerRadius(listenOpen, listenOpen)
                )
            }

            NovaAvatarState.THINKING -> {
                val mouthPath = Path().apply {
                    moveTo(headCenter.x - headRadius * 0.18f, mouthY)
                    quadraticTo(
                        headCenter.x,
                        mouthY - headRadius * 0.03f,
                        headCenter.x + headRadius * 0.20f,
                        mouthY + headRadius * 0.03f
                    )
                }
                drawPath(
                    path = mouthPath,
                    color = accentColor,
                    style = Stroke(width = headRadius * 0.06f, cap = StrokeCap.Round)
                )
            }

            NovaAvatarState.OFFLINE, NovaAvatarState.ERROR -> {
                val mouthPath = Path().apply {
                    moveTo(headCenter.x - headRadius * 0.20f, mouthY + headRadius * 0.03f)
                    quadraticTo(
                        headCenter.x,
                        mouthY - headRadius * 0.04f,
                        headCenter.x + headRadius * 0.20f,
                        mouthY + headRadius * 0.03f
                    )
                }
                drawPath(
                    path = mouthPath,
                    color = accentColor,
                    style = Stroke(width = headRadius * 0.06f, cap = StrokeCap.Round)
                )
            }

            NovaAvatarState.IDLE -> {
                val mouthPath = Path().apply {
                    moveTo(headCenter.x - headRadius * 0.22f, mouthY - headRadius * 0.02f)
                    quadraticTo(
                        headCenter.x,
                        mouthY + headRadius * 0.12f,
                        headCenter.x + headRadius * 0.22f,
                        mouthY - headRadius * 0.02f
                    )
                }
                drawPath(
                    path = mouthPath,
                    color = accentColor,
                    style = Stroke(width = headRadius * 0.06f, cap = StrokeCap.Round)
                )
            }
        }
    }
}
