package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : ComponentActivity() {

    private val TAG = "MainActivity"

    private val requiredPermissions = mutableListOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.CALL_PHONE
    ).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF03010A) // Cosmic Deep Space Black
                ) {
                    ZoyaAppContent(
                        requiredPermissions = requiredPermissions,
                        onStartService = { startZoyaService() },
                        onStopService = { stopZoyaService() }
                    )
                }
            }
        }
    }

    private fun startZoyaService() {
        val intent = Intent(this, ZoyaBackgroundService::class.java).apply {
            action = "START"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        Log.d(TAG, "ZoyaBackgroundService started.")
    }

    private fun stopZoyaService() {
        val intent = Intent(this, ZoyaBackgroundService::class.java).apply {
            action = "STOP"
        }
        startService(intent)
        Log.d(TAG, "ZoyaBackgroundService stop intent sent.")
    }
}

@Composable
fun ZoyaAppContent(
    requiredPermissions: Array<String>,
    onStartService: () -> Unit,
    onStopService: () -> Unit
) {
    val context = LocalContext.current
    var permissionsGranted by remember {
        mutableStateOf(hasAllPermissions(context, requiredPermissions))
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val recordAudioGranted = results[Manifest.permission.RECORD_AUDIO] ?: false
        if (recordAudioGranted) {
            permissionsGranted = true
            onStartService()
            Toast.makeText(context, "Zoya unlocked! Wake her with her name, handsome.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(context, "Microphone access is mandatory for Zoya to hear you!", Toast.LENGTH_LONG).show()
        }
    }

    if (!permissionsGranted) {
        OnboardingScreen(
            onGrantClicked = {
                launcher.launch(requiredPermissions)
            }
        )
    } else {
        // Automatically start the background service when permissions are verified
        LaunchedEffect(Unit) {
            onStartService()
        }
        ZoyaDashboard(
            onStopService = onStopService,
            onStartService = onStartService
        )
    }
}

private fun hasAllPermissions(context: Context, permissions: Array<String>): Boolean {
    // Only Microphone is absolutely mandatory to start. Others can be asked at runtime/requested sassily.
    return ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}

@Composable
fun OnboardingScreen(onGrantClicked: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF03010A), Color(0xFF14082B), Color(0xFF03010A))
                )
            )
            .padding(24.dp)
            .navigationBarsPadding()
            .statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Header
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 40.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0xFFDF00FE), Color.Transparent)
                        )
                    )
                    .border(2.dp, Color(0xFFDF00FE), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = "Zoya Logo",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "ZOYA",
                fontSize = 32.sp,
                fontWeight = FontWeight.Black,
                color = Color.White,
                letterSpacing = 6.sp,
                fontFamily = FontFamily.SansSerif
            )
            Text(
                text = "your sassy AI assistant",
                fontSize = 14.sp,
                color = Color(0xB3FFFFFF),
                letterSpacing = 2.sp
            )
        }

        // Introduction text
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            Text(
                text = "Hey stranger...",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFDF00FE),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "I'm Zoya. Before we start talking casually and getting to know each other, I need a few keys to your phone. Don't worry, you can trust me.",
                fontSize = 15.sp,
                color = Color(0xFFDFDDEC),
                textAlign = TextAlign.Center,
                lineHeight = 22.sp
            )
        }

        // Feature checklist
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PermissionRequirementRow(
                icon = Icons.Outlined.Mic,
                title = "Microphone Access",
                desc = "To hear you call my name 'Zoya' and whisper secrets."
            )
            PermissionRequirementRow(
                icon = Icons.Outlined.Call,
                title = "Phone & Call logs",
                desc = "So I can directly dial your friends when you ask."
            )
            PermissionRequirementRow(
                icon = Icons.Outlined.ChatBubbleOutline,
                title = "Contact stalker",
                desc = "To find who you're talking about in your list."
            )
            PermissionRequirementRow(
                icon = Icons.Outlined.Notifications,
                title = "Presence Alert",
                desc = "Keeps me alive in the background so I don't miss you."
            )
        }

        // Unlock Button
        Button(
            onClick = onGrantClicked,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFFDF00FE)
            ),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("unlock_zoya_button"),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 8.dp)
        ) {
            Text(
                text = "Unlock Zoya's Heart",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }
    }
}

@Composable
fun PermissionRequirementRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF140C2C))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(0xFF23144D)),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = title, tint = Color(0xFFDF00FE), modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(text = desc, fontSize = 12.sp, color = Color(0x99FFFFFF))
        }
    }
}

@Composable
fun ZoyaDashboard(
    onStopService: () -> Unit,
    onStartService: () -> Unit
) {
    val isRunning by ZoyaBackgroundService.isServiceRunning.collectAsState()
    val zState by ZoyaBackgroundService.zoyaState.collectAsState()
    val isConnected by ZoyaBackgroundService.isLiveConnected.collectAsState()
    val liveTranscriptStr by ZoyaBackgroundService.liveTranscript.collectAsState()
    val currentStatus by ZoyaBackgroundService.statusMessage.collectAsState()
    val transcripts by ZoyaBackgroundService.transcriptList.collectAsState()

    val context = LocalContext.current
    val isSupabaseConfigured = remember {
        SupabaseManager.getInstance(context).isConfigured()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF03010A), Color(0xFF0C041F), Color(0xFF020005))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top status header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "ZOYA",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    letterSpacing = 4.sp
                )
                Text(
                    text = if (isConnected) "Live Voice Active" else if (isRunning) "Listening..." else "Offline",
                    fontSize = 12.sp,
                    color = if (isConnected) Color(0xFF00FFCC) else if (isRunning) Color(0xFFDF00FE) else Color.Gray,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Supabase Memory Pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0F0721))
                        .border(
                            1.dp, 
                            if (isSupabaseConfigured) Color(0xFF3ECF8E) else Color.Red.copy(alpha = 0.5f), 
                            RoundedCornerShape(16.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isSupabaseConfigured) Color(0xFF3ECF8E) else Color.Red)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isSupabaseConfigured) "MEMORY ACTIVE" else "MEMORY OFFLINE",
                            fontSize = 9.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp
                        )
                    }
                }

                // Connection State Pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF14082B))
                        .border(1.dp, if (isConnected) Color(0xFF00FFCC) else Color(0xFFDF00FE), RoundedCornerShape(16.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isConnected) Color(0xFF00FFCC) else Color(0xFFDF00FE))
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isConnected) "CONNECTED" else "BACKGROUND",
                            fontSize = 9.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp
                        )
                    }
                }
            }
        }

        // Beautiful Center Holographic AI Presence Orb
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            ZoyaPresenceOrb(
                state = zState,
                onClick = {
                    if (isRunning) {
                        if (isConnected) {
                            ZoyaBackgroundService.instance?.disconnectSession()
                        } else {
                            ZoyaBackgroundService.instance?.connectSession()
                        }
                    } else {
                        onStartService()
                    }
                }
            )
        }

        // Subtitle/Transcription Panel (Frosted glass HUD look)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Transcript Display Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 150.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF100826).copy(alpha = 0.8f))
                    .border(1.dp, Color(0xFFDF00FE).copy(alpha = 0.3f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                if (liveTranscriptStr.isNotBlank() || (transcripts.isNotEmpty())) {
                    val lastUser = transcripts.lastOrNull { it.second }?.first ?: ""
                    val lastZoya = liveTranscriptStr.ifBlank { transcripts.lastOrNull { !it.second }?.first ?: "" }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (lastUser.isNotBlank() && zState == ZoyaState.THINKING) {
                            Text(
                                text = "You: \"$lastUser\"",
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.5f),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        Text(
                            text = if (zState == ZoyaState.THINKING) "Thinking..." else lastZoya,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFFDFDDEC),
                            textAlign = TextAlign.Center,
                            lineHeight = 22.sp
                        )
                    }
                } else {
                    Text(
                        text = currentStatus,
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Quick Command HUD buttons (Zero-touch assistant controls)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Toggle listening service
            IconButton(
                onClick = {
                    if (isRunning) {
                        onStopService()
                    } else {
                        onStartService()
                    }
                },
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF14082B))
                    .border(1.dp, Color(0xFFDF00FE).copy(alpha = 0.5f), CircleShape)
                    .testTag("toggle_service_button")
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Default.PowerSettingsNew else Icons.Default.PlayArrow,
                    contentDescription = "Toggle Background Listening",
                    tint = if (isRunning) Color(0xFFDF00FE) else Color.White
                )
            }

            // Manual Wake-up trigger (for easy testing without saying "Zoya")
            Button(
                onClick = {
                    if (isRunning) {
                        ZoyaBackgroundService.instance?.onWakeWordDetected()
                    } else {
                        Toast.makeText(context, "Start the background service first!", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF14082B)
                ),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.5f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("manual_wake_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Hearing,
                    contentDescription = "Wake Zoya",
                    tint = Color(0xFF00FFCC),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Force Wake Zoya",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Help info dialog
            IconButton(
                onClick = {
                    Toast.makeText(
                        context,
                        "Say 'Zoya' to wake me. Ask me to:\n1. 'Open YouTube'\n2. 'Call Mom'\n3. 'WhatsApp Mom saying I love her'\n4. 'Email Mom'",
                        Toast.LENGTH_LONG
                    ).show()
                },
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF14082B))
                    .border(1.dp, Color(0xFFDF00FE).copy(alpha = 0.5f), CircleShape)
                    .testTag("help_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = "Help Commands",
                    tint = Color.White
                )
            }
        }

        // Memory management controls
        if (isSupabaseConfigured) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        SupabaseManager.getInstance(context).clearMemories { success ->
                            (context as? android.app.Activity)?.runOnUiThread {
                                if (success) {
                                    Toast.makeText(context, "Memory wiped! Let's write a new story, handsome.", Toast.LENGTH_LONG).show()
                                    ZoyaBackgroundService.transcriptList.value = emptyList()
                                } else {
                                    Toast.makeText(context, "Failed to clear memory. Check network!", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = Color(0xFF3ECF8E)
                    ),
                    modifier = Modifier.testTag("clear_memory_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Clear Zoya's Memory",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Wipe Zoya's Memory",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Configure SUPABASE_URL and SUPABASE_ANON_KEY in Secrets Panel to activate Zoya's memory, darling!",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.4f),
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

@Composable
fun ZoyaPresenceOrb(
    state: ZoyaState,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "Orb Animations")
    
    // Slow breathing animation for IDLE state
    val breatheScale by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "Orb Breathing"
    )

    // Dash rotation animation for THINKING state
    val angleRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "Orb Rotation"
    )

    // Wave multiplier for SPEAKING / LISTENING states
    val waveScale by transition.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(450, easing = LinearOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "Wave Ripple"
    )

    val coreGlowColor = remember(state) {
        when (state) {
            ZoyaState.IDLE -> Color(0xFFDF00FE)
            ZoyaState.LISTENING -> Color(0xFF00FFCC)
            ZoyaState.THINKING -> Color(0xFFFFCC00)
            ZoyaState.SPEAKING -> Color(0xFF00FFCC)
        }
    }

    Box(
        modifier = Modifier
            .size(280.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        // Outer glow halo (Blur drawing)
        Box(
            modifier = Modifier
                .size(240.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                coreGlowColor.copy(alpha = 0.25f),
                                coreGlowColor.copy(alpha = 0.05f),
                                Color.Transparent
                            )
                        ),
                        radius = size.minDimension / 2f * (if (state == ZoyaState.IDLE) breatheScale else waveScale)
                    )
                }
        )

        // Custom drawn canvas visuals based on active state
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = 80.dp.toPx()

            when (state) {
                ZoyaState.IDLE -> {
                    // Draw outer aura ring
                    drawCircle(
                        color = coreGlowColor.copy(alpha = 0.2f),
                        radius = baseRadius * breatheScale,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                ZoyaState.LISTENING -> {
                    // Draw circular audio visualizer waves
                    val barCount = 36
                    val waveRadius = baseRadius * 1.1f
                    for (i in 0 until barCount) {
                        val angle = (i * 2 * PI / barCount).toFloat()
                        // Add sine-wave fluctuation to bars
                        val waveOffset = (sin(angle * 6 + waveScale * 10f) * 12.dp.toPx())
                        val barLen = (20.dp.toPx() + waveOffset).coerceAtLeast(4.dp.toPx())
                        
                        val startX = center.x + waveRadius * cos(angle)
                        val startY = center.y + waveRadius * sin(angle)
                        val endX = center.x + (waveRadius + barLen) * cos(angle)
                        val endY = center.y + (waveRadius + barLen) * sin(angle)

                        drawLine(
                            color = Color(0xFF00FFCC),
                            start = Offset(startX, startY),
                            end = Offset(endX, endY),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                ZoyaState.THINKING -> {
                    // Draw spinning dashed ring
                    drawCircle(
                        color = Color(0xFFFFCC00),
                        radius = baseRadius * 1.2f,
                        style = Stroke(
                            width = 3.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(
                                floatArrayOf(25f, 15f),
                                angleRotation * 1.5f
                            )
                        )
                    )
                }

                ZoyaState.SPEAKING -> {
                    // Draw dynamic voice-amplitude soundwaves
                    val barCount = 4
                    for (i in 0 until barCount) {
                        val ringScale = 1.0f + (i * 0.25f) + (waveScale * 0.15f)
                        val alpha = (1.0f - (i * 0.25f)).coerceIn(0.1f, 1.0f)
                        drawCircle(
                            color = Color(0xFF00FFCC).copy(alpha = alpha),
                            radius = baseRadius * ringScale,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
            }

            // Beautiful Central Solid Gradient Core Orb
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White,
                        coreGlowColor,
                        coreGlowColor.copy(alpha = 0.8f)
                    ),
                    center = center,
                    radius = baseRadius
                ),
                radius = baseRadius * (if (state == ZoyaState.IDLE) 0.98f + (breatheScale * 0.02f) else 1.0f)
            )
        }

        // Core Heart Icon to trigger activation
        Icon(
            imageVector = if (state == ZoyaState.SPEAKING) Icons.Default.VolumeUp else Icons.Default.Favorite,
            contentDescription = "Zoya Orb Core",
            tint = Color.White,
            modifier = Modifier
                .size(36.dp)
                .blur(0.2.dp)
        )
    }
}
