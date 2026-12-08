package com.nova.assistant.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.nova.assistant.MainActivity
import com.nova.assistant.NovaApplication
import com.nova.assistant.NovaCoordinator
import com.nova.assistant.R
import com.nova.assistant.accessibility.AssistanceResolution
import com.nova.assistant.domain.DemonstrationRecordingState
import com.nova.assistant.domain.MessageRole
import com.nova.assistant.domain.NovaAvatarState
import com.nova.assistant.ui.components.DemonstrationRecordingBar
import com.nova.assistant.ui.components.LiveWorkflowControlBar
import com.nova.assistant.ui.components.NovaAvatarCanvas
import com.nova.assistant.ui.theme.NovaAmber
import com.nova.assistant.ui.theme.NovaCoral
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaEmerald
import com.nova.assistant.ui.theme.NovaIndigo
import com.nova.assistant.ui.theme.NovaObsidian
import com.nova.assistant.ui.theme.NovaSurface
import com.nova.assistant.ui.theme.NovaSurfaceBorder
import com.nova.assistant.ui.theme.NovaSurfaceElevated
import com.nova.assistant.ui.theme.NovaTextPrimary
import com.nova.assistant.ui.theme.NovaTextSecondary
import com.nova.assistant.ui.theme.NovaTheme
import kotlin.math.roundToInt

class NovaOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var coordinator: NovaCoordinator
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpandedState = mutableStateOf(false)

    override fun onCreate() {
        super.onCreate()
        coordinator = (application as NovaApplication).coordinator
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        createNotificationChannel()
        val notification = buildNotification()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        attachOverlayView()
        coordinator.setOverlayRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_EXPAND -> setExpanded(true)
            ACTION_MINIMIZE -> setExpanded(false)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        coordinator.setOverlayRunning(false)
        detachOverlayView()
        super.onDestroy()
    }

    private fun attachOverlayView() {
        val owner = OverlayLifecycleOwner().apply { onCreate() }
        lifecycleOwner = owner

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 260
        }
        layoutParams = params

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                NovaTheme {
                    val expanded by isExpandedState
                    NovaOverlayContent(
                        coordinator = coordinator,
                        expanded = expanded,
                        onToggleExpand = { setExpanded(!expanded) },
                        onMinimize = { setExpanded(false) },
                        onCloseOverlay = { stopSelf() },
                        onOpenFullApp = {
                            val openIntent = Intent(this@NovaOverlayService, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                            startActivity(openIntent)
                            setExpanded(false)
                        },
                        onDrag = { dx, dy ->
                            moveWindowBy(dx, dy)
                        }
                    )
                }
            }
        }

        composeView = view
        windowManager.addView(view, params)
    }

    private fun setExpanded(expanded: Boolean) {
        isExpandedState.value = expanded
        val view = composeView ?: return
        val params = layoutParams ?: return

        if (expanded) {
            params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        } else {
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        runCatching {
            windowManager.updateViewLayout(view, params)
        }
    }

    private fun moveWindowBy(dx: Float, dy: Float) {
        val view = composeView ?: return
        val params = layoutParams ?: return
        val displayMetrics = resources.displayMetrics
        val maxX = (displayMetrics.widthPixels - 140).coerceAtLeast(0)
        val maxY = (displayMetrics.heightPixels - 180).coerceAtLeast(0)

        params.x = (params.x + dx.roundToInt()).coerceIn(0, maxX)
        params.y = (params.y + dy.roundToInt()).coerceIn(60, maxY)

        runCatching {
            windowManager.updateViewLayout(view, params)
        }
    }

    private fun detachOverlayView() {
        composeView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        composeView = null
        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.overlay_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopOverlayIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, NovaOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nova_notification)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_body))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .addAction(0, "Dismiss", stopOverlayIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "nova_overlay_channel"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_STOP = "com.nova.assistant.overlay.STOP"
        const val ACTION_EXPAND = "com.nova.assistant.overlay.EXPAND"
        const val ACTION_MINIMIZE = "com.nova.assistant.overlay.MINIMIZE"

        fun start(context: Context) {
            val intent = Intent(context, NovaOverlayService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NovaOverlayService::class.java))
        }
    }
}

@Composable
private fun NovaOverlayContent(
    coordinator: NovaCoordinator,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onMinimize: () -> Unit,
    onCloseOverlay: () -> Unit,
    onOpenFullApp: () -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val avatarState by coordinator.avatarState.collectAsState()
    val voiceLevel by coordinator.voiceRmsLevel.collectAsState()
    val isListening by coordinator.isListening.collectAsState()
    val isSpeaking by coordinator.isSpeaking.collectAsState()
    val isOnline by coordinator.isOnline.collectAsState()
    val partialTranscript by coordinator.partialTranscript.collectAsState()
    val messages by coordinator.messages.collectAsState()
    val pendingConfirmation by coordinator.pendingConfirmation.collectAsState()
    val executionProgress by coordinator.executionProgress.collectAsState()
    val demoState by coordinator.demonstrationState.collectAsState()
    val capturedDemoSteps by coordinator.capturedDemonstrationSteps.collectAsState()
    val liveWorkflowProgress by coordinator.liveWorkflowProgress.collectAsState()
    val userAssistancePrompt by coordinator.userAssistancePrompt.collectAsState()

    if (!expanded) {
        // Floating Draggable Avatar Bubble
        val isRecording = demoState == DemonstrationRecordingState.RECORDING
        val borderColor = when {
            isRecording -> NovaCoral
            liveWorkflowProgress != null -> NovaIndigo
            else -> NovaCyan.copy(alpha = 0.65f)
        }
        Surface(
            shape = CircleShape,
            color = NovaSurface.copy(alpha = 0.94f),
            border = BorderStroke(if (isRecording) 2.5.dp else 1.5.dp, borderColor),
            shadowElevation = 10.dp,
            modifier = Modifier
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                }
                .clickable { onToggleExpand() }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(4.dp)
            ) {
                NovaAvatarCanvas(
                    state = avatarState,
                    voiceLevel = voiceLevel,
                    size = 64.dp
                )
                if (isRecording) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = NovaCoral,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        Text(
                            text = "REC ${capturedDemoSteps.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
        return
    }

    // Expanded Compact Floating Conversation Panel
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = NovaObsidian.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, NovaSurfaceBorder),
        shadowElevation = 14.dp,
        modifier = Modifier.width(326.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Draggable Header Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDrag(dragAmount.x, dragAmount.y)
                        }
                    }
            ) {
                NovaAvatarCanvas(
                    state = avatarState,
                    voiceLevel = voiceLevel,
                    size = 42.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nova",
                        style = MaterialTheme.typography.titleMedium,
                        color = NovaTextPrimary
                    )
                    val statusLabel = when (avatarState) {
                        NovaAvatarState.LISTENING -> "Listening..."
                        NovaAvatarState.THINKING -> "Thinking..."
                        NovaAvatarState.SPEAKING -> "Speaking"
                        NovaAvatarState.OFFLINE -> "Offline mode"
                        NovaAvatarState.ERROR -> "Attention needed"
                        NovaAvatarState.IDLE -> if (isOnline) "Online" else "Offline"
                    }
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isOnline) NovaCyan else NovaAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isSpeaking) {
                    IconButton(onClick = { coordinator.interruptSpeech() }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = "Interrupt speech",
                            tint = NovaCoral,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = onOpenFullApp, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open full Nova app",
                        tint = NovaTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onMinimize, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Minimize overlay",
                        tint = NovaTextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onCloseOverlay, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss overlay",
                        tint = NovaTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            executionProgress?.let { progress ->
                Text(
                    text = progress,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaIndigo,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            liveWorkflowProgress?.let { wfProgress ->
                LiveWorkflowControlBar(
                    progress = wfProgress,
                    onPause = { coordinator.pauseWorkflowExecution() },
                    onResume = { coordinator.resumeWorkflowExecution() },
                    onStop = { coordinator.stopWorkflowExecution() },
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            DemonstrationRecordingBar(
                recordingState = demoState,
                capturedStepCount = capturedDemoSteps.size,
                onPause = { coordinator.pauseDemonstrationMode() },
                onResume = { coordinator.resumeDemonstrationMode() },
                onStopAndReview = {
                    coordinator.stopDemonstrationAndAnalyze()
                    onOpenFullApp()
                },
                onCancel = { coordinator.cancelDemonstration() },
                modifier = Modifier.padding(bottom = 6.dp)
            )

            userAssistancePrompt?.let { assist ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NovaSurfaceElevated,
                    border = BorderStroke(1.dp, NovaAmber),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Step ${assist.stepIndex}/${assist.totalSteps} needs help",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = assist.failureReason,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { coordinator.resolveUserAssistance(AssistanceResolution.RETRY_STEP) },
                                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Retry", color = Color(0xFF04101A))
                            }
                            OutlinedButton(
                                onClick = { coordinator.resolveUserAssistance(AssistanceResolution.SKIP_STEP) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Skip", color = NovaTextPrimary)
                            }
                            OutlinedButton(
                                onClick = { coordinator.resolveUserAssistance(AssistanceResolution.STOP_WORKFLOW) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Stop", color = NovaCoral)
                            }
                        }
                    }
                }
            }

            if (partialTranscript.isNotBlank()) {
                Text(
                    text = "\"$partialTranscript\"",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaEmerald,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            // Recent Messages Feed
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 90.dp, max = 200.dp)
            ) {
                items(messages.takeLast(8), key = { it.id }) { msg ->
                    val isUser = msg.role == MessageRole.USER.name
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isUser) NovaIndigo.copy(alpha = 0.25f) else NovaSurfaceElevated
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = msg.content,
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                        }
                    }
                }
            }

            pendingConfirmation?.let { pending ->
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NovaSurfaceElevated,
                    border = BorderStroke(1.dp, NovaAmber.copy(alpha = 0.6f))
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = pending.reason,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { coordinator.confirmPendingTask() },
                                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Confirm", fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = { coordinator.cancelPendingTask() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Cancel", color = NovaTextPrimary)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Compact Input & Voice Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Ask Nova...", color = NovaTextSecondary) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank()) {
                                coordinator.submitUserMessage(inputText)
                                inputText = ""
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = NovaTextPrimary,
                        unfocusedTextColor = NovaTextPrimary,
                        focusedBorderColor = NovaCyan,
                        unfocusedBorderColor = NovaSurfaceBorder
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))

                if (inputText.isNotBlank()) {
                    IconButton(
                        onClick = {
                            coordinator.submitUserMessage(inputText)
                            inputText = ""
                        },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(NovaCyan)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = Color(0xFF04101A)
                        )
                    }
                } else {
                    IconButton(
                        onClick = { coordinator.toggleVoiceInput() },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(if (isListening) NovaEmerald else NovaSurfaceElevated)
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = if (isListening) "Stop listening" else "Talk to Nova",
                            tint = if (isListening) Color(0xFF04101A) else NovaCyan
                        )
                    }
                }
            }
        }
    }
}
