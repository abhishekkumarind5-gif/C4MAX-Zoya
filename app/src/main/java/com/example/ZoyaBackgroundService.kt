package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

class ZoyaBackgroundService : Service(), WakeWordListener, LiveSessionCallback {

    private val TAG = "ZoyaBackgroundService"
    private val NOTIFICATION_ID = 2026
    private val CHANNEL_ID = "zoya_assistant_channel"

    private var liveSessionManager: LiveSessionManager? = null
    private var wakeWordDetector: WakeWordDetector? = null
    private var audioTrack: AudioTrack? = null

    private val userSpeechBuffer = StringBuilder()
    private val zoyaSpeechBuffer = StringBuilder()

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Default + serviceJob)

    companion object {
        var instance: ZoyaBackgroundService? = null
            private set

        val isServiceRunning = MutableStateFlow(false)
        val zoyaState = MutableStateFlow(ZoyaState.IDLE)
        val isLiveConnected = MutableStateFlow(false)
        val transcriptList = MutableStateFlow<List<Pair<String, Boolean>>>(emptyList())
        val liveTranscript = MutableStateFlow("")
        val statusMessage = MutableStateFlow("Tap Zoya's heart to wake her up...")
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Service onCreate")
        instance = this
        isServiceRunning.value = true
        
        createNotificationChannel()
        initAudioPlayback()
        
        // Use attribution context on Android 11+ (API 30+) to audit private data access cleanly and eliminate AppOps warnings
        val attributionContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            createAttributionContext("zoya_voice_service")
        } else {
            this
        }

        // Start wake word detector to listen in background
        wakeWordDetector = WakeWordDetector(attributionContext, this)
        wakeWordDetector?.startListening()

        // Get API Key from BuildConfig
        val apiKey = BuildConfig.GEMINI_API_KEY
        liveSessionManager = LiveSessionManager(attributionContext, apiKey, this)

        // Pre-populate UI chat history from Supabase on start
        SupabaseManager.getInstance(this).getRecentMemories(15) { memories ->
            val uiMemories = memories.map { (speaker, message) ->
                Pair(message, speaker == "user")
            }
            serviceScope.launch {
                transcriptList.value = uiMemories
            }
        }

        startForegroundServiceWithNotification("Waiting for wake word 'Zoya'...")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "Service onStartCommand: action=${intent?.action}")
        
        when (intent?.action) {
            "START" -> {
                Log.d(TAG, "Service started via START intent")
            }
            "STOP" -> {
                Log.d(TAG, "Service stopped via STOP intent")
                stopSelf()
            }
            "CONNECT" -> {
                connectSession()
            }
            "DISCONNECT" -> {
                disconnectSession()
            }
        }
        
        return START_STICKY
    }

    fun connectSession() {
        serviceScope.launch {
            if (liveSessionManager?.isConnected() == false) {
                statusMessage.value = "Remembering past conversations..."
                
                // Fetch recent memories to feed into Gemini system instruction
                SupabaseManager.getInstance(this@ZoyaBackgroundService).getRecentMemories(15) { memories ->
                    val memoriesString = if (memories.isNotEmpty()) {
                        memories.joinToString("\n") { (speaker, message) ->
                            "${if (speaker == "user") "User" else "Zoya"}: $message"
                        }
                    } else {
                        ""
                    }
                    
                    // Also populate UI history if current list is empty
                    if (transcriptList.value.isEmpty()) {
                        val uiMemories = memories.map { (speaker, message) ->
                            Pair(message, speaker == "user")
                        }
                        serviceScope.launch {
                            transcriptList.value = uiMemories
                        }
                    }

                    serviceScope.launch {
                        statusMessage.value = "Connecting to Zoya..."
                        liveSessionManager?.connect(memoriesString)
                    }
                }
            }
        }
    }

    fun disconnectSession() {
        serviceScope.launch {
            if (liveSessionManager?.isConnected() == true) {
                statusMessage.value = "Disconnecting..."
                liveSessionManager?.disconnect()
            }
        }
    }

    private fun initAudioPlayback() {
        try {
            val sampleRate = 24000 // Gemini Live standard output audio rate
            val minBufSize = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            audioTrack = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBufSize, 4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBufSize, 4096),
                    AudioTrack.MODE_STREAM
                )
            }

            audioTrack?.play()
            Log.d(TAG, "AudioTrack initialized and playing.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AudioTrack", e)
        }
    }

    private fun startForegroundServiceWithNotification(contentText: String) {
        val notification = buildForegroundNotification(contentText)
        
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start service in foreground", e)
            // Fallback
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildForegroundNotification(contentText: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopPendingIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ZoyaBackgroundService::class.java).apply { action = "STOP" },
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Zoya Assistant Active")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Zoya", stopPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Zoya Background Voice Assistant",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Zoya background listening active."
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(contentText: String) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, buildForegroundNotification(contentText))
    }

    // --- WakeWordListener Callbacks ---

    override fun onWakeWordDetected() {
        Log.i(TAG, "Wake word 'Zoya' triggered locally!")
        statusMessage.value = "Awakening Zoya..."
        
        // Vibrate to give physical feedback
        try {
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(150, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(150)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Vibration failed", e)
        }

        // Connect Gemini Live Session immediately
        connectSession()
    }

    override fun onAudioDataAvailable(buffer: ByteArray, size: Int) {
        // If we are actively connected to Gemini Live, pipe the raw mic PCM straight there
        if (isLiveConnected.value) {
            liveSessionManager?.sendAudioChunk(buffer)
        }
    }

    // --- LiveSessionCallback Callbacks ---

    override fun onConnected() {
        Log.d(TAG, "Gemini Session Connected!")
        isLiveConnected.value = true
        statusMessage.value = "Zoya is here. Speak, handsome."
        updateNotification("Connected to Live Voice Session")
    }

    override fun onDisconnected() {
        Log.d(TAG, "Gemini Session Disconnected!")
        isLiveConnected.value = false
        statusMessage.value = "Zoya went to sleep..."
        updateNotification("Waiting for wake word 'Zoya'...")
        stopPlayback()
        flushBuffersToSupabase()
    }

    override fun onError(message: String) {
        Log.e(TAG, "Session Error: $message")
        statusMessage.value = message
        updateNotification("Error: $message")
        stopPlayback()
    }

    override fun onStateChanged(state: ZoyaState) {
        val oldState = zoyaState.value
        zoyaState.value = state

        if (state == ZoyaState.THINKING || state == ZoyaState.SPEAKING) {
            // User finished speaking. Save userSpeechBuffer.
            val userText = userSpeechBuffer.toString().trim()
            if (userText.isNotEmpty()) {
                Log.d(TAG, "Saving user talk to Supabase: $userText")
                SupabaseManager.getInstance(this).saveMemory("user", userText)
                userSpeechBuffer.setLength(0)
            }
        }

        if (state == ZoyaState.LISTENING) {
            // Zoya finished speaking. Save zoyaSpeechBuffer.
            val zoyaText = zoyaSpeechBuffer.toString().trim()
            if (zoyaText.isNotEmpty()) {
                Log.d(TAG, "Saving Zoya response to Supabase: $zoyaText")
                SupabaseManager.getInstance(this).saveMemory("zoya", zoyaText)
                zoyaSpeechBuffer.setLength(0)
            }
        }
    }

    override fun onTranscriptReceived(text: String, isUser: Boolean) {
        Log.d(TAG, "Transcript: [${if (isUser) "User" else "Zoya"}] $text")
        
        // Append to local buffer for Supabase logging
        if (isUser) {
            userSpeechBuffer.append(text).append(" ")
        } else {
            zoyaSpeechBuffer.append(text).append(" ")
        }

        // Add to live transcript feed in UI
        val current = transcriptList.value.toMutableList()
        current.add(Pair(text, isUser))
        if (current.size > 20) {
            current.removeAt(0)
        }
        transcriptList.value = current
        
        if (!isUser) {
            liveTranscript.value = zoyaSpeechBuffer.toString().trim()
        }
    }

    override fun onAudioChunkReceived(pcmBytes: ByteArray) {
        try {
            audioTrack?.write(pcmBytes, 0, pcmBytes.size)
        } catch (e: Exception) {
            Log.e(TAG, "Error writing raw PCM to AudioTrack", e)
        }
    }

    override fun onInterrupted() {
        Log.i(TAG, "User interrupted Zoya! Flushing audio output buffer.")
        stopPlayback()
        zoyaSpeechBuffer.setLength(0) // Interrupted, clear current speech chunk
        liveTranscript.value = ""
    }

    private fun stopPlayback() {
        try {
            audioTrack?.apply {
                if (playState == AudioTrack.PLAYSTATE_PLAYING) {
                    stop()
                    flush()
                    play() // Resume ready-to-play state
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping audioTrack", e)
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null // pure background action, UI connects via static flow state
    }

    private fun flushBuffersToSupabase() {
        val userText = userSpeechBuffer.toString().trim()
        if (userText.isNotEmpty()) {
            SupabaseManager.getInstance(this).saveMemory("user", userText)
            userSpeechBuffer.setLength(0)
        }
        val zoyaText = zoyaSpeechBuffer.toString().trim()
        if (zoyaText.isNotEmpty()) {
            SupabaseManager.getInstance(this).saveMemory("zoya", zoyaText)
            zoyaSpeechBuffer.setLength(0)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "Service onDestroy")
        isServiceRunning.value = false
        
        flushBuffersToSupabase()
        
        wakeWordDetector?.stopListening()
        wakeWordDetector = null
        
        liveSessionManager?.disconnect()
        liveSessionManager = null
        
        try {
            audioTrack?.apply {
                stop()
                release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing audioTrack", e)
        }
        audioTrack = null
        
        instance = null
        serviceJob.cancel()
    }
}
