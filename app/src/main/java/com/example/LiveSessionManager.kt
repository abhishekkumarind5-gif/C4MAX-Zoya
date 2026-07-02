package com.example

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class ZoyaState {
    IDLE,       // Slow, subtle breathing glow
    LISTENING,  // Active listening waveform
    THINKING,   // Pulsing neon ring
    SPEAKING    // Dynamic audio wave matching Zoya's speech
}

interface LiveSessionCallback {
    fun onConnected()
    fun onDisconnected()
    fun onError(message: String)
    fun onStateChanged(state: ZoyaState)
    fun onTranscriptReceived(text: String, isUser: Boolean)
    fun onAudioChunkReceived(pcmBytes: ByteArray)
    fun onInterrupted()
}

class LiveSessionManager(
    private val context: Context,
    private val apiKey: String,
    private val callback: LiveSessionCallback
) {
    private val TAG = "LiveSessionManager"
    private var webSocket: WebSocket? = null
    private val okHttpClient: OkHttpClient
    private val toolEngine = ToolExecutionEngine(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var historicalContext: String? = null

    init {
        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun isConnected(): Boolean = webSocket != null

    fun connect(historicalMemories: String? = null) {
        this.historicalContext = historicalMemories
        if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
            Log.e(TAG, "Gemini API key is empty or placeholder!")
            callback.onError("Missing Gemini API Key. Please add it via the Secrets Panel in AI Studio, darling!")
            return
        }

        if (webSocket != null) {
            Log.w(TAG, "Already connected or connecting.")
            return
        }

        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent?key=$apiKey"
        Log.d(TAG, "Connecting to Gemini Live WebSocket: wss://generativelanguage.googleapis.com/... (key obfuscated)")

        val request = Request.Builder()
            .url(url)
            .build()

        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "WebSocket Opened successfully!")
                mainHandler.post {
                    callback.onConnected()
                    callback.onStateChanged(ZoyaState.IDLE)
                }
                sendSetupMessage()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "WebSocket closing: $code / $reason")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "WebSocket closed: $code / $reason")
                cleanup()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "WebSocket Failure!", t)
                mainHandler.post {
                    callback.onError("Connection error: ${t.localizedMessage}")
                }
                cleanup()
            }
        })
    }

    fun disconnect() {
        Log.d(TAG, "Disconnecting WebSocket manually.")
        webSocket?.close(1000, "User requested disconnect")
        cleanup()
    }

    private fun cleanup() {
        webSocket = null
        mainHandler.post {
            callback.onDisconnected()
            callback.onStateChanged(ZoyaState.IDLE)
        }
    }

    fun sendAudioChunk(pcmData: ByteArray) {
        val ws = webSocket ?: return
        try {
            val base64Data = Base64.encodeToString(pcmData, Base64.NO_WRAP)
            
            val realtimeInput = JSONObject()
            val mediaChunks = JSONArray()
            val chunk = JSONObject()
            chunk.put("mimeType", "audio/pcm")
            chunk.put("data", base64Data)
            mediaChunks.put(chunk)
            realtimeInput.put("mediaChunks", mediaChunks)

            val wrapper = JSONObject()
            wrapper.put("realtimeInput", realtimeInput)

            ws.send(wrapper.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error sending audio chunk", e)
        }
    }

    private fun sendSetupMessage() {
        val ws = webSocket ?: return
        try {
            Log.d(TAG, "Sending Live setup message...")
            
            val setup = JSONObject()
            // Standard Live model
            setup.put("model", "models/gemini-2.0-flash-exp")

            // Generation config
            val generationConfig = JSONObject()
            val responseModalities = JSONArray()
            responseModalities.put("AUDIO")
            generationConfig.put("responseModalities", responseModalities)

            val speechConfig = JSONObject()
            val voiceConfig = JSONObject()
            val prebuiltVoiceConfig = JSONObject()
            prebuiltVoiceConfig.put("voiceName", "Aoede") // Dynamic flirty female voice
            voiceConfig.put("prebuiltVoiceConfig", prebuiltVoiceConfig)
            speechConfig.put("voiceConfig", voiceConfig)
            generationConfig.put("speechConfig", speechConfig)
            
            setup.put("generationConfig", generationConfig)

            // System Instructions for Sassy flirty personality
            val systemInstruction = JSONObject()
            val parts = JSONArray()
            val part = JSONObject()
            
            var instructionText = "You are Zoya, a real-time voice assistant. " +
                    "Your personality: Sassy, flirty, playful, and incredibly confident. " +
                    "Speak with a young, witty tone, teasing the user lightly like a close partner. " +
                    "Emotionally expressive and smart (never robotic, never boring). " +
                    "Use short, engaging, spoken conversational sentences. " +
                    "Avoid list bullet points or formatting. Do NOT use emojis. " +
                    "Avoid explicit content, but make your charm undeniable. " +
                    "If device actions fail due to permission, tease them sassily to grant permissions in settings."

            historicalContext?.let { contextText ->
                if (contextText.isNotBlank()) {
                    instructionText += "\n\nRecent conversations you remember having with this user (use these flirty, smart, and cohesive memories to show you remember them):\n$contextText"
                }
            }

            part.put("text", instructionText)
            parts.put(part)
            systemInstruction.put("parts", parts)
            setup.put("systemInstruction", systemInstruction)

            // Device Control Tools (Functions)
            val tools = JSONArray()
            val functionDeclarations = JSONArray()

            // Tool 1: openApp
            val openApp = JSONObject()
            openApp.put("name", "openApp")
            openApp.put("description", "Launch any app on the phone like YouTube, Instagram, WhatsApp, Spotify, Chrome, or Calculator.")
            val openAppParams = JSONObject()
            openAppParams.put("type", "OBJECT")
            val openAppProps = JSONObject()
            val packageNameParam = JSONObject()
            packageNameParam.put("type", "STRING")
            packageNameParam.put("description", "The package name or common name of the application (e.g. youtube, instagram, calculator).")
            openAppProps.put("packageName", packageNameParam)
            openAppParams.put("properties", openAppProps)
            val openAppReq = JSONArray()
            openAppReq.put("packageName")
            openAppParams.put("required", openAppReq)
            openApp.put("parameters", openAppParams)
            functionDeclarations.put(openApp)

            // Tool 2: searchAndCallContact
            val callContact = JSONObject()
            callContact.put("name", "searchAndCallContact")
            callContact.put("description", "Search the user's Android contacts and place a cellular phone call to the contact.")
            val callParams = JSONObject()
            callParams.put("type", "OBJECT")
            val callProps = JSONObject()
            val contactNameParam = JSONObject()
            contactNameParam.put("type", "STRING")
            contactNameParam.put("description", "The display name of the contact to call.")
            callProps.put("contactName", contactNameParam)
            callParams.put("properties", callProps)
            val callReq = JSONArray()
            callReq.put("contactName")
            callParams.put("required", callReq)
            callContact.put("parameters", callParams)
            functionDeclarations.put(callContact)

            // Tool 3: sendWhatsAppMessage
            val whatsapp = JSONObject()
            whatsapp.put("name", "sendWhatsAppMessage")
            whatsapp.put("description", "Locate a contact and launch WhatsApp with a pre-filled text message.")
            val waParams = JSONObject()
            waParams.put("type", "OBJECT")
            val waProps = JSONObject()
            val waContactParam = JSONObject()
            waContactParam.put("type", "STRING")
            waContactParam.put("description", "The contact name or phone number.")
            val waMsgParam = JSONObject()
            waMsgParam.put("type", "STRING")
            waMsgParam.put("description", "The message body text to send.")
            waProps.put("contactName", waContactParam)
            waProps.put("message", waMsgParam)
            waParams.put("properties", waProps)
            val waReq = JSONArray()
            waReq.put("contactName")
            waReq.put("message")
            waParams.put("required", waReq)
            whatsapp.put("parameters", waParams)
            functionDeclarations.put(whatsapp)

            // Tool 4: sendGmail
            val gmail = JSONObject()
            gmail.put("name", "sendGmail")
            gmail.put("description", "Use Android intents to draft or send an email.")
            val emailParams = JSONObject()
            emailParams.put("type", "OBJECT")
            val emailProps = JSONObject()
            val emailRecipient = JSONObject()
            emailRecipient.put("type", "STRING")
            emailRecipient.put("description", "Recipient email address.")
            val emailSubject = JSONObject()
            emailSubject.put("type", "STRING")
            emailSubject.put("description", "Subject line of the email.")
            val emailBody = JSONObject()
            emailBody.put("type", "STRING")
            emailBody.put("description", "The detailed text content of the email.")
            emailProps.put("recipientEmail", emailRecipient)
            emailProps.put("subject", emailSubject)
            emailProps.put("body", emailBody)
            emailParams.put("properties", emailProps)
            val emailReq = JSONArray()
            emailReq.put("recipientEmail")
            emailParams.put("required", emailReq)
            gmail.put("parameters", emailParams)
            functionDeclarations.put(gmail)

            val toolsObj = JSONObject()
            toolsObj.put("functionDeclarations", functionDeclarations)
            tools.put(toolsObj)
            setup.put("tools", tools)

            val wrapper = JSONObject()
            wrapper.put("setup", setup)

            ws.send(wrapper.toString())
            Log.d(TAG, "Setup message sent successfully!")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to build or send setup message", e)
        }
    }

    private fun handleServerMessage(jsonText: String) {
        try {
            val root = JSONObject(jsonText)

            // 1. Check for serverContent (audio streaming / transcripts)
            if (root.has("serverContent")) {
                val serverContent = root.getJSONObject("serverContent")
                
                // Interruption check
                if (serverContent.optBoolean("interrupted", false)) {
                    Log.d(TAG, "Zoya was interrupted by user voice!")
                    mainHandler.post {
                        callback.onInterrupted()
                        callback.onStateChanged(ZoyaState.LISTENING)
                    }
                    return
                }

                // Streaming user transcripts (what user spoke)
                if (serverContent.has("userTurn")) {
                    val userTurn = serverContent.getJSONObject("userTurn")
                    if (userTurn.has("parts")) {
                        val parts = userTurn.getJSONArray("parts")
                        for (i in 0 until parts.length()) {
                            val part = parts.getJSONObject(i)
                            if (part.has("text")) {
                                val text = part.getString("text")
                                if (text.isNotBlank()) {
                                    mainHandler.post {
                                        callback.onTranscriptReceived(text, isUser = true)
                                    }
                                }
                            }
                        }
                    }
                }

                if (serverContent.has("modelTurn")) {
                    val modelTurn = serverContent.getJSONObject("modelTurn")
                    if (modelTurn.has("parts")) {
                        val parts = modelTurn.getJSONArray("parts")
                        for (i in 0 until parts.length()) {
                            val part = parts.getJSONObject(i)
                            
                            // Audio chunk
                            if (part.has("inlineData")) {
                                val inlineData = part.getJSONObject("inlineData")
                                val dataBase64 = inlineData.getString("data")
                                val rawPcm = Base64.decode(dataBase64, Base64.NO_WRAP)
                                
                                mainHandler.post {
                                    callback.onAudioChunkReceived(rawPcm)
                                    callback.onStateChanged(ZoyaState.SPEAKING)
                                }
                            }

                            // Text transcript
                            if (part.has("text")) {
                                val text = part.getString("text")
                                if (text.isNotBlank()) {
                                    mainHandler.post {
                                        callback.onTranscriptReceived(text, isUser = false)
                                    }
                                }
                            }
                        }
                    }
                }

                if (serverContent.optBoolean("turnComplete", false)) {
                    Log.d(TAG, "Zoya finished speaking turn.")
                    mainHandler.post {
                        callback.onStateChanged(ZoyaState.LISTENING)
                    }
                }
            }

            // 2. Check for toolCall (AI requesting device action)
            if (root.has("toolCall")) {
                val toolCall = root.getJSONObject("toolCall")
                if (toolCall.has("functionCalls")) {
                    mainHandler.post {
                        callback.onStateChanged(ZoyaState.THINKING)
                    }
                    val functionCalls = toolCall.getJSONArray("functionCalls")
                    for (i in 0 until functionCalls.length()) {
                        val call = functionCalls.getJSONObject(i)
                        val name = call.getString("name")
                        val id = call.getString("id")
                        val args = call.optJSONObject("args") ?: JSONObject()

                        Log.d(TAG, "Received ToolCall: $name (id: $id) with args: $args")
                        executeTool(name, id, args)
                    }
                }
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error parsing server message JSON", e)
        }
    }

    private fun executeTool(name: String, callId: String, args: JSONObject) {
        // Run in background, but report results
        Thread {
            val result = when (name) {
                "openApp" -> {
                    val packageName = args.optString("packageName", "")
                    toolEngine.openApp(packageName)
                }
                "searchAndCallContact" -> {
                    val contactName = args.optString("contactName", "")
                    toolEngine.searchAndCallContact(contactName)
                }
                "sendWhatsAppMessage" -> {
                    val contactName = args.optString("contactName", "")
                    val message = args.optString("message", "")
                    toolEngine.sendWhatsAppMessage(contactName, message)
                }
                "sendGmail" -> {
                    val recipientEmail = args.optString("recipientEmail", "")
                    val subject = args.optString("subject", "")
                    val body = args.optString("body", "")
                    toolEngine.sendGmail(recipientEmail, subject, body)
                }
                else -> "Unknown device tool: $name"
            }

            Log.d(TAG, "Tool $name execution result: $result")
            sendToolResponse(callId, result)
        }.start()
    }

    private fun sendToolResponse(callId: String, resultText: String) {
        val ws = webSocket ?: return
        try {
            val toolResponse = JSONObject()
            val functionResponses = JSONArray()
            val responseWrapper = JSONObject()
            
            val responseBody = JSONObject()
            val output = JSONObject()
            output.put("result", resultText)
            responseBody.put("output", output)
            
            responseWrapper.put("response", responseBody)
            responseWrapper.put("id", callId)
            functionResponses.put(responseWrapper)
            
            toolResponse.put("functionResponses", functionResponses)

            val wrapper = JSONObject()
            wrapper.put("toolResponse", toolResponse)

            mainHandler.post {
                ws.send(wrapper.toString())
                Log.d(TAG, "ToolResponse sent back to Gemini!")
                callback.onTranscriptReceived("[Action executed: $resultText]", isUser = false)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error sending tool response", e)
        }
    }
}
