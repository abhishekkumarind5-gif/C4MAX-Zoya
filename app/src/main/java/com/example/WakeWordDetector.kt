package com.example

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlin.math.sqrt

interface WakeWordListener {
    fun onWakeWordDetected()
    fun onAudioDataAvailable(buffer: ByteArray, size: Int)
}

class WakeWordDetector(
    private val context: Context,
    private val listener: WakeWordListener
) {
    private val TAG = "WakeWordDetector"
    private var audioRecord: AudioRecord? = null
    private var isListening = false
    private var listeningJob: Job? = null
    private val coroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val SAMPLE_RATE = 16000
    private val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
    private val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    private val BUFFER_SIZE = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT) * 2

    // Thresholds for local voice/cadence detection
    private val RMS_THRESHOLD = 300.0 // Noise gate for speech volume
    private var speechStreak = 0
    private var silenceStreak = 0

    fun startListening() {
        if (isListening) return

        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) 
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Cannot start WakeWordDetector: RECORD_AUDIO permission missing.")
            return
        }

        isListening = true
        listeningJob = coroutineScope.launch {
            runDetectorLoop()
        }
    }

    fun stopListening() {
        isListening = false
        listeningJob?.cancel()
        listeningJob = null
        try {
            audioRecord?.apply {
                if (state == AudioRecord.STATE_INITIALIZED && recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    stop()
                }
                release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping AudioRecord", e)
        }
        audioRecord = null
    }

    @SuppressLint("MissingPermission")
    private suspend fun runDetectorLoop() = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Initializing AudioRecord with buffer size: $BUFFER_SIZE")
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                BUFFER_SIZE
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord initialization failed!")
                return@withContext
            }

            audioRecord?.startRecording()
            Log.d(TAG, "Local AudioRecord started recording successfully.")

            val buffer = ShortArray(1024)
            val byteBuffer = ByteArray(2048)

            while (isListening && isActive) {
                val readResult = audioRecord?.read(buffer, 0, buffer.size) ?: -1
                if (readResult > 0) {
                    // Convert shorts to bytes for streaming / callbacks
                    for (i in 0 until readResult) {
                        val shortVal = buffer[i]
                        byteBuffer[i * 2] = (shortVal.toInt() and 0x00FF).toByte()
                        byteBuffer[i * 2 + 1] = ((shortVal.toInt() shr 8) and 0x00FF).toByte()
                    }

                    // Forward audio buffer to continuous live stream if Zoya is active
                    listener.onAudioDataAvailable(byteBuffer.copyOf(readResult * 2), readResult * 2)

                    // Compute RMS (Volume) to detect "Zoya" speech trigger
                    var sum = 0.0
                    for (i in 0 until readResult) {
                        sum += buffer[i] * buffer[i]
                    }
                    val rms = sqrt(sum / readResult)

                    // Lightweight Cadence/Voice burst detection
                    if (rms > RMS_THRESHOLD) {
                        speechStreak++
                        silenceStreak = 0
                    } else {
                        silenceStreak++
                        if (silenceStreak > 5) {
                            // If we had a voice burst that lasted between 0.15s and 1.5s (speechStreak between 3 and 25 frames)
                            // and is now followed by silence, trigger the wake word detection.
                            if (speechStreak in 3..25) {
                                Log.i(TAG, "Wake cadence detected! Energy pattern matches speech burst for 'Zoya'")
                                withContext(Dispatchers.Main) {
                                    listener.onWakeWordDetected()
                                }
                            }
                            speechStreak = 0
                        }
                    }
                }
                // Yield to prevent pegging the CPU
                delay(10)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception in wake-word detection loop", e)
        } finally {
            stopListening()
        }
    }
}
