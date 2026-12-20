package com.nova.assistant.skydive

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import com.nova.assistant.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.nova.assistant.accessibility.NovaAccessibilityService
import com.nova.assistant.domain.PendingSkydiveApproval
import com.nova.assistant.domain.SkydiveAnnotation
import com.nova.assistant.domain.SkydiveAnnotationKind
import com.nova.assistant.domain.SkydiveCursorPhase
import com.nova.assistant.domain.SkydiveCursorState
import com.nova.assistant.domain.SkydiveEngineHelper
import com.nova.assistant.domain.SkydiveSpeedTier
import com.nova.assistant.domain.SkydiveState
import com.nova.assistant.domain.SkydiveStatusSnapshot
import com.nova.assistant.overlay.OverlayLifecycleOwner
import com.nova.assistant.ui.theme.NovaAmber
import com.nova.assistant.ui.theme.NovaCoral
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaEmerald
import com.nova.assistant.ui.theme.NovaIndigo
import com.nova.assistant.ui.theme.NovaObsidian
import com.nova.assistant.ui.theme.NovaSurfaceElevated
import com.nova.assistant.ui.theme.NovaTextPrimary
import com.nova.assistant.ui.theme.NovaTextSecondary
import com.nova.assistant.ui.theme.NovaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders ChatGPT Skydive-style system-wide visual overlays across ANY Android app:
 * 1) Full-screen touch-passthrough annotation + fluid AI mouse cursor canvas
 * 2) Draggable interactive Control Pill (status, Pause/Take Over, Resume, Steer text redirect, Sleep, Safety Gate)
 *
 * Uses AccessibilityService's TYPE_ACCESSIBILITY_OVERLAY when active (works without requiring extra overlay
 * setup) and falls back cleanly to TYPE_APPLICATION_OVERLAY if overlay permission is granted.
 */
class SkydiveHudManager(
    private val appContext: Context,
    private val statusFlow: StateFlow<SkydiveStatusSnapshot>,
    private val annotationsFlow: StateFlow<List<SkydiveAnnotation>>,
    private val cursorFlow: StateFlow<SkydiveCursorState>,
    private val pendingApprovalFlow: StateFlow<PendingSkydiveApproval?>,
    private val onTogglePause: () -> Unit,
    private val onToggleSpeedTier: () -> Unit,
    private val onSteerText: (String) -> Unit,
    private val onApproveAction: () -> Unit,
    private val onDeclineAction: () -> Unit,
    private val onSleepNova: () -> Unit,
    private val onStopSkydive: () -> Unit
) {
    private var activeWindowManager: WindowManager? = null

    private var annotationView: FrameLayout? = null
    private var annotationOwner: OverlayLifecycleOwner? = null

    private var pillContainer: FrameLayout? = null
    private var pillOwner: OverlayLifecycleOwner? = null
    private var pillLayoutParams: WindowManager.LayoutParams? = null
    private var pillExactX: Float = 28f
    private var pillExactY: Float = 84f
    private var isSteerInputOpen: Boolean = false
    private var hudAdded: Boolean = false

    val isAttached: Boolean
        get() = hudAdded && annotationView != null && pillContainer != null

    suspend fun showHudIfPermitted(): Boolean = withContext(Dispatchers.Main.immediate) {
        if (isAttached) return@withContext true
        if (annotationView != null || pillContainer != null || hudAdded) {
            hideHud()
        }

        val candidates = mutableListOf<Pair<Context, Int>>()
        val accService = NovaAccessibilityService.instance
        if (accService != null) {
            candidates += accService to WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        }
        if (Settings.canDrawOverlays(appContext)) {
            candidates += appContext to WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        if (candidates.isEmpty()) return@withContext false

        for ((rawContext, windowType) in candidates) {
            val themedContext = ContextThemeWrapper(rawContext, R.style.Theme_NovaAssistant)
            val wm = rawContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            activeWindowManager = wm
            val attached = runCatching {
                attachAnnotationWindow(themedContext, wm, windowType)
                attachControlPillWindow(themedContext, wm, windowType)
                hudAdded = true
                true
            }.getOrElse {
                hideHud()
                false
            }
            if (attached) return@withContext true
        }
        false
    }

    suspend fun hideHud() = withContext(Dispatchers.Main.immediate) {
        hudAdded = false
        val wm = activeWindowManager
        pillContainer?.let { view ->
            runCatching { wm?.removeViewImmediate(view) }
        }
        runCatching { pillOwner?.onDestroy() }
        pillContainer = null
        pillOwner = null
        pillLayoutParams = null
        isSteerInputOpen = false

        annotationView?.let { view ->
            runCatching { wm?.removeViewImmediate(view) }
        }
        runCatching { annotationOwner?.onDestroy() }
        annotationView = null
        annotationOwner = null
        activeWindowManager = null
    }

    private fun setPillFocusableForTextInput(focusable: Boolean) {
        if (isSteerInputOpen == focusable) return
        isSteerInputOpen = focusable
        val params = pillLayoutParams ?: return
        val container = pillContainer ?: return
        val wm = activeWindowManager ?: return
        params.flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        runCatching {
            wm.updateViewLayout(container, params)
        }
    }

    private fun attachAnnotationWindow(
        hostContext: Context,
        wm: WindowManager,
        windowType: Int
    ) {
        val owner = OverlayLifecycleOwner().apply { onCreate() }
        annotationOwner = owner

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        // CRITICAL: Compose's WindowRecomposer resolves ViewTreeLifecycleOwner on the root View
        // passed to WindowManager.addView() — setting it on BOTH container and ComposeView prevents
        // fatal "IllegalStateException: ViewTreeLifecycleOwner not found from FrameLayout" crashes.
        val container = FrameLayout(hostContext).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
        }
        val compose = ComposeView(hostContext).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                NovaTheme {
                    Box(modifier = Modifier.fillMaxSize()) {
                        SkydiveAnnotationLayer(
                            statusFlow = statusFlow,
                            annotationsFlow = annotationsFlow
                        )
                        SkydiveCursorLayer(
                            statusFlow = statusFlow,
                            cursorFlow = cursorFlow
                        )
                    }
                }
            }
        }
        container.addView(compose)
        wm.addView(container, params)
        annotationView = container
    }

    private fun attachControlPillWindow(
        hostContext: Context,
        wm: WindowManager,
        windowType: Int
    ) {
        val owner = OverlayLifecycleOwner().apply { onCreate() }
        pillOwner = owner

        pillExactX = 24f
        pillExactY = 82f

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = pillExactX.roundToInt()
            y = pillExactY.roundToInt()
        }
        pillLayoutParams = params

        val touchSlop = ViewConfiguration.get(hostContext).scaledTouchSlop.toFloat()
        val container = object : FrameLayout(hostContext) {
            private var downRawX = 0f
            private var downRawY = 0f
            private var startX = 0f
            private var startY = 0f
            private var dragging = false

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (isSteerInputOpen) return false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = ev.rawX
                        downRawY = ev.rawY
                        startX = pillExactX
                        startY = pillExactY
                        dragging = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (hypot(ev.rawX - downRawX, ev.rawY - downRawY) > touchSlop * 1.3f) {
                            dragging = true
                            return true
                        }
                    }
                }
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        if (dragging) {
                            val (screenW, screenH) = getOverlayRealScreenSize(hostContext, wm)
                            val maxX = (screenW - width).coerceAtLeast(0).toFloat()
                            val maxY = (screenH - height).coerceAtLeast(0).toFloat()
                            pillExactX = (startX + (event.rawX - downRawX)).coerceIn(0f, maxX)
                            pillExactY = (startY + (event.rawY - downRawY)).coerceIn(0f, maxY)
                            params.x = pillExactX.roundToInt()
                            params.y = pillExactY.roundToInt()
                            runCatching { wm.updateViewLayout(this, params) }
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (dragging) {
                            dragging = false
                            return true
                        }
                    }
                }
                return super.onTouchEvent(event)
            }
        }.apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
        }

        val compose = ComposeView(hostContext).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                NovaTheme {
                    SkydiveControlPillCard(
                        statusFlow = statusFlow,
                        pendingApprovalFlow = pendingApprovalFlow,
                        onTogglePause = onTogglePause,
                        onToggleSpeedTier = onToggleSpeedTier,
                        onSteerExpandedChanged = { open -> setPillFocusableForTextInput(open) },
                        onSteerSubmit = { txt ->
                            setPillFocusableForTextInput(false)
                            onSteerText(txt)
                        },
                        onApproveAction = onApproveAction,
                        onDeclineAction = onDeclineAction,
                        onSleepNova = onSleepNova,
                        onStopSkydive = onStopSkydive
                    )
                }
            }
        }
        container.addView(compose)
        wm.addView(container, params)
        pillContainer = container
    }
}

/**
 * Fluid computer-mouse-style AI cursor that glides smoothly to UI targets, visually depresses
 * on click/double-click/long-press, draws a live drag line during scrolls/swipes, and displays
 * a typing caret indicator when filling fields.
 */
@Composable
private fun SkydiveCursorLayer(
    statusFlow: StateFlow<SkydiveStatusSnapshot>,
    cursorFlow: StateFlow<SkydiveCursorState>
) {
    val status by statusFlow.collectAsState()
    val cursor by cursorFlow.collectAsState()

    if (!status.cursorEnabled || !cursor.visible || cursor.phase == SkydiveCursorPhase.HIDDEN) return

    val animX = remember { Animatable(cursor.xNorm) }
    val animY = remember { Animatable(cursor.yNorm) }
    val clickRingProgress = remember { Animatable(0f) }

    val glideDurationMs = when (cursor.phase) {
        SkydiveCursorPhase.DRAGGING -> 160
        SkydiveCursorPhase.MOVING -> 120
        else -> 95
    }

    LaunchedEffect(cursor.xNorm, cursor.yNorm, cursor.phase) {
        launch {
            animX.animateTo(
                targetValue = cursor.xNorm.coerceIn(10f, 990f),
                animationSpec = tween(durationMillis = glideDurationMs, easing = FastOutSlowInEasing)
            )
        }
        launch {
            animY.animateTo(
                targetValue = cursor.yNorm.coerceIn(10f, 990f),
                animationSpec = tween(durationMillis = glideDurationMs, easing = FastOutSlowInEasing)
            )
        }
    }

    LaunchedEffect(cursor.actionToken, cursor.phase) {
        if (cursor.phase in setOf(
                SkydiveCursorPhase.CLICKING,
                SkydiveCursorPhase.DOUBLE_CLICKING,
                SkydiveCursorPhase.LONG_PRESSING
            )
        ) {
            clickRingProgress.snapTo(0f)
            clickRingProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (cursor.phase == SkydiveCursorPhase.LONG_PRESSING) 620 else 360,
                    easing = FastOutSlowInEasing
                )
            )
        } else {
            clickRingProgress.snapTo(0f)
        }
    }

    val pressScale by animateFloatAsState(
        targetValue = when (cursor.phase) {
            SkydiveCursorPhase.CLICKING, SkydiveCursorPhase.DOUBLE_CLICKING -> 0.84f
            SkydiveCursorPhase.LONG_PRESSING -> 0.80f
            SkydiveCursorPhase.DRAGGING -> 0.92f
            else -> 1f
        },
        animationSpec = tween(durationMillis = 65),
        label = "cursor_scale"
    )

    val cursorAccent = when (cursor.phase) {
        SkydiveCursorPhase.TYPING -> NovaEmerald
        SkydiveCursorPhase.LONG_PRESSING -> NovaAmber
        SkydiveCursorPhase.DRAGGING -> NovaIndigo
        else -> NovaCyan
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width.roundToInt().coerceAtLeast(1)
            val h = size.height.roundToInt().coerceAtLeast(1)
            val (tipX, tipY) = SkydiveEngineHelper.normalizedToPixels(
                xNorm = animX.value,
                yNorm = animY.value,
                screenWidthPx = w,
                screenHeightPx = h,
                edgePaddingPx = 4f
            )

            // Drag path trail during scrolling or swiping
            val dragStartX = cursor.dragStartXNorm
            val dragStartY = cursor.dragStartYNorm
            if (cursor.phase == SkydiveCursorPhase.DRAGGING &&
                dragStartX != null &&
                dragStartY != null
            ) {
                val (dsx, dsy) = SkydiveEngineHelper.normalizedToPixels(
                    xNorm = dragStartX,
                    yNorm = dragStartY,
                    screenWidthPx = w,
                    screenHeightPx = h,
                    edgePaddingPx = 4f
                )
                drawCircle(
                    color = cursorAccent.copy(alpha = 0.35f),
                    radius = 7.dp.toPx(),
                    center = Offset(dsx, dsy)
                )
                drawLine(
                    color = cursorAccent.copy(alpha = 0.85f),
                    start = Offset(dsx, dsy),
                    end = Offset(tipX, tipY),
                    strokeWidth = 3.2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                )
            }

            // Click / Double-click / Long-press sonar pulse centered on pointer tip
            val ringP = clickRingProgress.value
            if (ringP > 0.01f && ringP < 0.99f) {
                val ringRadius = (10f + ringP * 34f).dp.toPx()
                val ringAlpha = (1f - ringP).coerceIn(0f, 1f)
                drawCircle(
                    color = cursorAccent.copy(alpha = ringAlpha * 0.24f),
                    radius = ringRadius,
                    center = Offset(tipX, tipY)
                )
                drawCircle(
                    color = cursorAccent.copy(alpha = ringAlpha * 0.95f),
                    radius = ringRadius,
                    center = Offset(tipX, tipY),
                    style = Stroke(width = 2.6.dp.toPx())
                )
                if (cursor.phase == SkydiveCursorPhase.DOUBLE_CLICKING && ringP > 0.25f) {
                    val secondP = ((ringP - 0.25f) / 0.75f).coerceIn(0f, 1f)
                    drawCircle(
                        color = Color.White.copy(alpha = (1f - secondP) * 0.85f),
                        radius = (8f + secondP * 26f).dp.toPx(),
                        center = Offset(tipX, tipY),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            // Soft precision glow directly beneath the pointer tip
            drawCircle(
                color = cursorAccent.copy(alpha = 0.22f),
                radius = 16.dp.toPx(),
                center = Offset(tipX + 6.dp.toPx(), tipY + 10.dp.toPx())
            )

            // Crisp vector desktop-style arrow cursor anchored at exact (tipX, tipY)
            val s = 1.15.dp.toPx() * pressScale
            val pointerPath = Path().apply {
                moveTo(tipX, tipY)
                lineTo(tipX, tipY + 23f * s)
                lineTo(tipX + 6.2f * s, tipY + 17.5f * s)
                lineTo(tipX + 10.6f * s, tipY + 26.5f * s)
                lineTo(tipX + 14.2f * s, tipY + 24.8f * s)
                lineTo(tipX + 9.8f * s, tipY + 15.8f * s)
                lineTo(tipX + 17.6f * s, tipY + 15.8f * s)
                close()
            }

            // Subtle drop shadow (resolve dp->px in DrawScope before entering DrawTransform receiver)
            val shadowDx = 2.dp.toPx()
            val shadowDy = 2.5.dp.toPx()
            withTransform({
                translate(left = shadowDx, top = shadowDy)
            }) {
                drawPath(
                    path = pointerPath,
                    color = Color.Black.copy(alpha = 0.45f)
                )
            }

            // Obsidian body
            drawPath(
                path = pointerPath,
                color = NovaObsidian
            )

            // High-contrast crisp white rim
            drawPath(
                path = pointerPath,
                color = Color.White,
                style = Stroke(
                    width = 2.2.dp.toPx(),
                    join = StrokeJoin.Round,
                    cap = StrokeCap.Round
                )
            )

            // Luminous cyan/emerald precision dot at pointer tip
            drawCircle(
                color = cursorAccent,
                radius = 3.2.dp.toPx(),
                center = Offset(tipX, tipY)
            )
        }

        // Compact floating action badge right next to the cursor pointer
        val label = cursor.label?.takeIf { it.isNotBlank() }
        if (label != null) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val wm = remember(ctx) { ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }
            val (wPx, hPx) = getOverlayRealScreenSize(ctx, wm)
            val (px, py) = SkydiveEngineHelper.normalizedToPixels(
                xNorm = animX.value,
                yNorm = animY.value,
                screenWidthPx = wPx,
                screenHeightPx = hPx,
                edgePaddingPx = 8f
            )
            val placeLeft = px > wPx * 0.62f
            val badgeX = if (placeLeft) {
                (px - 230f).roundToInt().coerceIn(14, (wPx - 250).coerceAtLeast(14))
            } else {
                (px + 34f).roundToInt().coerceIn(14, (wPx - 250).coerceAtLeast(14))
            }
            val badgeY = (py + 28f).roundToInt().coerceIn(28, (hPx - 110).coerceAtLeast(28))

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = NovaObsidian.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, cursorAccent.copy(alpha = 0.85f)),
                shadowElevation = 5.dp,
                modifier = Modifier
                    .offset { IntOffset(badgeX, badgeY) }
                    .widthIn(max = 200.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(cursorAccent)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = NovaTextPrimary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SkydiveAnnotationLayer(
    statusFlow: StateFlow<SkydiveStatusSnapshot>,
    annotationsFlow: StateFlow<List<SkydiveAnnotation>>
) {
    val status by statusFlow.collectAsState()
    val annotations by annotationsFlow.collectAsState()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val activeAnnotations = annotations.filter { it.expiresAtMs > nowMs }
    val shouldAnimate = status.annotationsEnabled && (activeAnnotations.isNotEmpty() || status.state == SkydiveState.ACTING)

    LaunchedEffect(shouldAnimate, activeAnnotations.size) {
        if (!shouldAnimate) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(24L)
        }
    }

    if (!status.annotationsEnabled || activeAnnotations.isEmpty()) return

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width.roundToInt().coerceAtLeast(1)
            val h = size.height.roundToInt().coerceAtLeast(1)

            for (ann in activeAnnotations) {
                val (cx, cy) = SkydiveEngineHelper.normalizedToPixels(ann.xNorm, ann.yNorm, w, h, edgePaddingPx = 8f)
                val accent = Color(ann.accentHex)
                val elapsedSec = ((nowMs - ann.createdAtMs).coerceAtLeast(0L)) / 1000f
                val pulse = 0.5f + 0.5f * sin(elapsedSec * 5.2f)
                val totalMs = (ann.expiresAtMs - ann.createdAtMs).coerceAtLeast(500L).toFloat()
                val lifeFrac = ((nowMs - ann.createdAtMs).coerceAtLeast(0L).toFloat() / totalMs).coerceIn(0f, 1f)
                val fadeAlpha = if (lifeFrac > 0.8f) (1f - lifeFrac) / 0.2f else 1f

                when (ann.kind) {
                    SkydiveAnnotationKind.TAP_RIPPLE -> {
                        val radius = 16.dp.toPx() + lifeFrac * 38.dp.toPx()
                        val alpha = (1f - lifeFrac) * 0.85f
                        drawCircle(
                            color = accent.copy(alpha = alpha * 0.22f),
                            radius = radius,
                            center = Offset(cx, cy)
                        )
                        drawCircle(
                            color = accent.copy(alpha = alpha),
                            radius = radius,
                            center = Offset(cx, cy),
                            style = Stroke(width = 3.dp.toPx())
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = alpha),
                            radius = 5.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                    }

                    SkydiveAnnotationKind.TARGET_RING, SkydiveAnnotationKind.TEACH_CALLOUT -> {
                        val ringRadius = (22f + pulse * 8f).dp.toPx()
                        drawCircle(
                            color = accent.copy(alpha = 0.16f * fadeAlpha),
                            radius = ringRadius + 10.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                        drawCircle(
                            color = accent.copy(alpha = 0.92f * fadeAlpha),
                            radius = ringRadius,
                            center = Offset(cx, cy),
                            style = Stroke(width = 3.dp.toPx())
                        )
                        val tickInner = ringRadius - 5.dp.toPx()
                        val tickOuter = ringRadius + 7.dp.toPx()
                        for (angleDeg in listOf(0f, 90f, 180f, 270f)) {
                            val rad = angleDeg * (PI.toFloat() / 180f)
                            drawLine(
                                color = accent.copy(alpha = fadeAlpha),
                                start = Offset(cx + cos(rad) * tickInner, cy + sin(rad) * tickInner),
                                end = Offset(cx + cos(rad) * tickOuter, cy + sin(rad) * tickOuter),
                                strokeWidth = 2.4.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        drawCircle(
                            color = accent.copy(alpha = fadeAlpha),
                            radius = 4.5.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                    }

                    SkydiveAnnotationKind.BOX_HIGHLIGHT -> {
                        val bw = (ann.widthNorm / 1000f) * w
                        val bh = (ann.heightNorm / 1000f) * h
                        val left = (cx - bw / 2f).coerceIn(4f, (w - bw - 4f).coerceAtLeast(4f))
                        val top = (cy - bh / 2f).coerceIn(4f, (h - bh - 4f).coerceAtLeast(4f))
                        drawRoundRect(
                            color = accent.copy(alpha = (0.10f + pulse * 0.06f) * fadeAlpha),
                            topLeft = Offset(left, top),
                            size = Size(bw, bh),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                        )
                        drawRoundRect(
                            color = accent.copy(alpha = 0.90f * fadeAlpha),
                            topLeft = Offset(left, top),
                            size = Size(bw, bh),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                            style = Stroke(width = 2.6.dp.toPx())
                        )
                    }

                    SkydiveAnnotationKind.ARROW_SWIPE -> {
                        val endXNorm = ann.endXNorm ?: ann.xNorm
                        val endYNorm = ann.endYNorm ?: (ann.yNorm - 220f).coerceIn(50f, 950f)
                        val (ex, ey) = SkydiveEngineHelper.normalizedToPixels(endXNorm, endYNorm, w, h, edgePaddingPx = 8f)
                        drawLine(
                            color = accent.copy(alpha = 0.92f * fadeAlpha),
                            start = Offset(cx, cy),
                            end = Offset(ex, ey),
                            strokeWidth = 4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        val angle = atan2(ey - cy, ex - cx)
                        val headLen = 16.dp.toPx()
                        val arrowPath = Path().apply {
                            moveTo(ex, ey)
                            lineTo(
                                ex - headLen * cos(angle - 0.55f),
                                ey - headLen * sin(angle - 0.55f)
                            )
                            moveTo(ex, ey)
                            lineTo(
                                ex - headLen * cos(angle + 0.55f),
                                ey - headLen * sin(angle + 0.55f)
                            )
                        }
                        drawPath(
                            path = arrowPath,
                            color = accent.copy(alpha = 0.95f * fadeAlpha),
                            style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round)
                        )
                        val dotProgress = (elapsedSec * 1.4f) % 1f
                        val dx = cx + (ex - cx) * dotProgress
                        val dy = cy + (ey - cy) * dotProgress
                        drawCircle(
                            color = Color.White.copy(alpha = 0.9f * fadeAlpha),
                            radius = 5.5.dp.toPx(),
                            center = Offset(dx, dy)
                        )
                    }
                }
            }
        }

        val metrics = androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics
        val wPx = metrics.widthPixels.coerceAtLeast(1)
        val hPx = metrics.heightPixels.coerceAtLeast(1)

        for (ann in activeAnnotations) {
            val labelText = ann.label?.takeIf { it.isNotBlank() } ?: continue
            val (px, py) = SkydiveEngineHelper.normalizedToPixels(ann.xNorm, ann.yNorm, wPx, hPx, edgePaddingPx = 12f)
            val accent = Color(ann.accentHex)
            val offsetX = (px - 160f).roundToInt().coerceIn(18, (wPx - 360).coerceAtLeast(18))
            val aboveTarget = py > hPx * 0.24f
            val offsetY = if (aboveTarget) {
                (py - 125f).roundToInt().coerceIn(24, hPx - 140)
            } else {
                (py + 72f).roundToInt().coerceIn(24, hPx - 140)
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = NovaObsidian.copy(alpha = 0.92f),
                border = BorderStroke(1.2.dp, accent.copy(alpha = 0.8f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset(offsetX, offsetY) }
                    .padding(horizontal = 4.dp)
                    .widthIn(max = 220.dp)
            ) {
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun SkydiveControlPillCard(
    statusFlow: StateFlow<SkydiveStatusSnapshot>,
    pendingApprovalFlow: StateFlow<PendingSkydiveApproval?>,
    onTogglePause: () -> Unit,
    onToggleSpeedTier: () -> Unit,
    onSteerExpandedChanged: (Boolean) -> Unit,
    onSteerSubmit: (String) -> Unit,
    onApproveAction: () -> Unit,
    onDeclineAction: () -> Unit,
    onSleepNova: () -> Unit,
    onStopSkydive: () -> Unit
) {
    val status by statusFlow.collectAsState()
    val pendingApproval by pendingApprovalFlow.collectAsState()
    var steerExpanded by remember { mutableStateOf(false) }
    var steerDraft by remember { mutableStateOf("") }

    val badgeColor = when (status.state) {
        SkydiveState.WATCHING -> NovaEmerald
        SkydiveState.ACTING -> NovaCyan
        SkydiveState.GUIDING -> NovaIndigo
        SkydiveState.PAUSED_USER_TAKEOVER -> NovaAmber
        SkydiveState.AWAITING_SAFETY_APPROVAL -> NovaCoral
        SkydiveState.ERROR -> NovaCoral
        SkydiveState.INACTIVE -> NovaTextSecondary
    }
    val stateLabel = when (status.state) {
        SkydiveState.WATCHING -> "Skydive Watching"
        SkydiveState.ACTING -> "Skydive Acting"
        SkydiveState.GUIDING -> "Skydive Guiding"
        SkydiveState.PAUSED_USER_TAKEOVER -> "Your Turn · Paused"
        SkydiveState.AWAITING_SAFETY_APPROVAL -> "Safety Check"
        SkydiveState.ERROR -> "Attention Needed"
        SkydiveState.INACTIVE -> "Skydive Off"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = NovaObsidian.copy(alpha = 0.94f),
        border = BorderStroke(1.2.dp, badgeColor.copy(alpha = 0.72f)),
        shadowElevation = 10.dp,
        modifier = Modifier.widthIn(min = 258.dp, max = 352.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
                Spacer(modifier = Modifier.width(7.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildString {
                            append(stateLabel)
                            status.activePackageShort?.let { append(" · $it") }
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = NovaTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (status.caption.isNotBlank()) {
                        Text(
                            text = status.caption,
                            style = MaterialTheme.typography.labelSmall,
                            color = NovaTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Speed tier badge button (Balanced / Turbo)
                Surface(
                    onClick = onToggleSpeedTier,
                    shape = RoundedCornerShape(8.dp),
                    color = if (status.speedTier == SkydiveSpeedTier.TURBO) NovaCyan.copy(alpha = 0.2f) else NovaSurfaceElevated,
                    border = BorderStroke(1.dp, if (status.speedTier == SkydiveSpeedTier.TURBO) NovaCyan else NovaTextSecondary.copy(alpha = 0.3f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = "Speed tier",
                            tint = if (status.speedTier == SkydiveSpeedTier.TURBO) NovaCyan else NovaTextSecondary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = status.speedTier.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status.speedTier == SkydiveSpeedTier.TURBO) NovaCyan else NovaTextSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.width(2.dp))

                IconButton(
                    onClick = onTogglePause,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = if (status.isPausedByUser) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (status.isPausedByUser) "Resume Skydive" else "Take Over / Pause Skydive",
                        tint = if (status.isPausedByUser) NovaEmerald else NovaAmber,
                        modifier = Modifier.size(17.dp)
                    )
                }

                IconButton(
                    onClick = {
                        steerExpanded = !steerExpanded
                        onSteerExpandedChanged(steerExpanded)
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Steer with text",
                        tint = if (steerExpanded) NovaCyan else NovaTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }

                IconButton(
                    onClick = onSleepNova,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DarkMode,
                        contentDescription = "Put Nova to sleep",
                        tint = NovaIndigo,
                        modifier = Modifier.size(16.dp)
                    )
                }

                IconButton(
                    onClick = onStopSkydive,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Stop Skydive",
                        tint = NovaCoral,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            if (steerExpanded) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = steerDraft,
                        onValueChange = { steerDraft = it },
                        placeholder = { Text("Steer Nova mid-task...", color = NovaTextSecondary) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                val txt = steerDraft.trim()
                                if (txt.isNotEmpty()) {
                                    steerDraft = ""
                                    steerExpanded = false
                                    onSteerSubmit(txt)
                                }
                            }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NovaTextPrimary,
                            unfocusedTextColor = NovaTextPrimary,
                            focusedBorderColor = NovaCyan,
                            unfocusedBorderColor = NovaTextSecondary.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(
                        onClick = {
                            val txt = steerDraft.trim()
                            if (txt.isNotEmpty()) {
                                steerDraft = ""
                                steerExpanded = false
                                onSteerSubmit(txt)
                            }
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(NovaCyan)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send steer instruction",
                            tint = Color(0xFF04101A),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            pendingApproval?.let { approval ->
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NovaSurfaceElevated,
                    border = BorderStroke(1.dp, NovaAmber)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = NovaAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = approval.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = NovaAmber,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = approval.reason,
                            style = MaterialTheme.typography.labelSmall,
                            color = NovaTextPrimary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onApproveAction,
                                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Approve", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = onDeclineAction,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Take Over", color = NovaTextPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun getOverlayRealScreenSize(context: Context, wm: WindowManager?): Pair<Int, Int> {
    if (wm != null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching { wm.currentWindowMetrics.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        } else {
            @Suppress("DEPRECATION")
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            runCatching { wm.defaultDisplay.getRealMetrics(dm) }
            if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                return dm.widthPixels to dm.heightPixels
            }
        }
    }
    val fallback = context.resources.displayMetrics
    return fallback.widthPixels.coerceAtLeast(1) to fallback.heightPixels.coerceAtLeast(1)
}
