package com.nova.assistant.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.assistant.domain.AvatarCueType
import com.nova.assistant.domain.AvatarScreenCue
import com.nova.assistant.domain.NovaAvatarState
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaEmerald
import com.nova.assistant.ui.theme.NovaObsidian
import com.nova.assistant.ui.theme.NovaTextPrimary
import com.nova.assistant.ui.theme.NovaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun NovaSplashScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val displayMetrics = LocalContext.current.resources.displayMetrics
    val screenW = displayMetrics.widthPixels.toFloat().coerceAtLeast(360f)
    val screenH = displayMetrics.heightPixels.toFloat().coerceAtLeast(640f)

    val orbEnterScale = remember { Animatable(0.56f) }
    val orbEnterAlpha = remember { Animatable(0f) }
    val rippleProgress = remember { Animatable(0f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleOffsetY = remember { Animatable(18f) }

    var splashCue by remember { mutableStateOf<AvatarScreenCue?>(null) }
    var splashAvatarState by remember { mutableStateOf(NovaAvatarState.IDLE) }

    LaunchedEffect(Unit) {
        // 1. Pop-in entrance with elastic settle
        launch {
            orbEnterAlpha.animateTo(1f, animationSpec = tween(260, easing = FastOutSlowInEasing))
        }
        launch {
            orbEnterScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            rippleProgress.animateTo(1f, animationSpec = tween(950, easing = FastOutSlowInEasing))
        }

        // 2. Curious gaze peek toward upper-right
        delay(320L)
        splashCue = AvatarScreenCue(
            id = 1L,
            type = AvatarCueType.TAP_LOOK,
            targetScreenX = screenW * 0.86f,
            targetScreenY = screenH * 0.24f
        )

        // 3. Cheerful bounce jump + happy '> <' eyes + second ripple + wordmark reveal
        delay(560L)
        splashAvatarState = NovaAvatarState.SPEAKING
        splashCue = AvatarScreenCue(
            id = 2L,
            type = AvatarCueType.HAPPY_TAP
        )
        launch {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(1f, animationSpec = tween(900, easing = FastOutSlowInEasing))
        }
        launch {
            delay(120L)
            titleAlpha.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        }
        launch {
            delay(120L)
            titleOffsetY.animateTo(0f, animationSpec = tween(460, easing = FastOutSlowInEasing))
        }

        // 4. Calm idle settle, then exit seamlessly into Nova
        delay(680L)
        splashAvatarState = NovaAvatarState.IDLE
        delay(480L)
        onFinished()
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .background(NovaObsidian)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished
            )
    ) {
        // Ambient radial cyan-mint field + expanding sonar pulse rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height * 0.46f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF15DFD2).copy(alpha = 0.14f),
                        Color(0xFF09D1F9).copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.56f
                ),
                radius = size.minDimension * 0.56f,
                center = center
            )

            val rp = rippleProgress.value
            if (rp in 0.01f..0.99f) {
                val ringRadius = (72.dp.toPx()) + rp * (120.dp.toPx())
                drawCircle(
                    color = NovaCyan.copy(alpha = (1f - rp) * 0.42f),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = NovaEmerald.copy(alpha = (1f - rp) * 0.24f),
                    radius = ringRadius * 0.82f,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(bottom = 36.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(172.dp)
                    .graphicsLayer {
                        scaleX = orbEnterScale.value
                        scaleY = orbEnterScale.value
                        alpha = orbEnterAlpha.value
                    }
            ) {
                NovaAvatarCanvas(
                    state = splashAvatarState,
                    voiceLevel = if (splashAvatarState == NovaAvatarState.SPEAKING) 0.35f else 0f,
                    size = 160.dp,
                    screenCue = splashCue,
                    avatarScreenCenter = Offset(screenW * 0.5f, screenH * 0.46f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .graphicsLayer {
                        translationY = titleOffsetY.value
                        alpha = titleAlpha.value
                    }
            ) {
                Text(
                    text = "NOVA",
                    color = NovaTextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 6.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Personal AI Companion",
                    color = NovaTextSecondary,
                    fontSize = 13.5.sp,
                    letterSpacing = 0.6.sp,
                    modifier = Modifier.alpha(0.88f)
                )
            }
        }
    }
}
