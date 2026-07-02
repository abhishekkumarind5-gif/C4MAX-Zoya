package com.example

import android.content.Context
import android.util.Log
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class SupabaseManager private constructor(context: Context) {

    private val TAG = "SupabaseManager"
    
    // Injected by Secrets Gradle Plugin from .env / Secrets Panel
    private val supabaseUrl = BuildConfig.SUPABASE_URL
    private val supabaseAnonKey = BuildConfig.SUPABASE_ANON_KEY

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    companion object {
        @Volatile
        private var INSTANCE: SupabaseManager? = null

        fun getInstance(context: Context): SupabaseManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SupabaseManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    /**
     * Checks if the Supabase credentials are valid (i.e. not placeholders)
     */
    fun isConfigured(): Boolean {
        return supabaseUrl.isNotBlank() && 
               supabaseUrl != "MY_SUPABASE_URL" && 
               supabaseAnonKey.isNotBlank() && 
               supabaseAnonKey != "MY_SUPABASE_ANON_KEY"
    }

    /**
     * Saves a new conversation memory in the background (fire-and-forget)
     */
    fun saveMemory(speaker: String, message: String) {
        if (!isConfigured()) {
            Log.w(TAG, "Supabase is not configured yet. Skipping saveMemory.")
            return
        }

        val url = "$supabaseUrl/rest/v1/zoya_memories"
        
        try {
            val jsonBody = JSONObject().apply {
                put("speaker", speaker)
                put("message", message)
            }

            val requestBody = jsonBody.toString().toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url(url)
                .header("apikey", supabaseAnonKey)
                .header("Authorization", "Bearer $supabaseAnonKey")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .post(requestBody)
                .build()

            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    Log.e(TAG, "Failed to save memory to Supabase", e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        if (!response.isSuccessful) {
                            Log.e(TAG, "Supabase save error: ${response.code} / ${response.message}")
                        } else {
                            Log.d(TAG, "Memory saved successfully to Supabase for speaker: $speaker")
                        }
                    }
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "Error building Supabase insert request", e)
        }
    }

    /**
     * Retrieves recent conversation memory to seed Zoya's context.
     * Invokes callback with chronological history (oldest first).
     */
    fun getRecentMemories(limit: Int = 10, callback: (List<Pair<String, String>>) -> Unit) {
        if (!isConfigured()) {
            Log.w(TAG, "Supabase is not configured yet. Returning empty memories list.")
            callback(emptyList())
            return
        }

        // Fetch recent records ordered by created_at descending (latest first) to limit,
        // then we will reverse them before returning so they are in chronological order (oldest first).
        val url = "$supabaseUrl/rest/v1/zoya_memories?select=speaker,message&order=created_at.desc&limit=$limit"

        val request = Request.Builder()
            .url(url)
            .header("apikey", supabaseAnonKey)
            .header("Authorization", "Bearer $supabaseAnonKey")
            .get()
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e(TAG, "Failed to fetch memories from Supabase", e)
                callback(emptyList())
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!response.isSuccessful) {
                        Log.e(TAG, "Supabase fetch error: ${response.code} / ${response.message}")
                        callback(emptyList())
                        return
                    }

                    val responseBody = response.body?.string() ?: ""
                    try {
                        val jsonArray = JSONArray(responseBody)
                        val memories = mutableListOf<Pair<String, String>>()
                        
                        // Parse in reverse order so we return chronological oldest-to-newest
                        for (i in (jsonArray.length() - 1) downTo 0) {
                            val obj = jsonArray.getJSONObject(i)
                            val speaker = obj.optString("speaker", "")
                            val message = obj.optString("message", "")
                            if (speaker.isNotBlank() && message.isNotBlank()) {
                                memories.add(Pair(speaker, message))
                            }
                        }
                        
                        Log.d(TAG, "Fetched ${memories.size} memories from Supabase.")
                        callback(memories)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to parse Supabase memories response", e)
                        callback(emptyList())
                    }
                }
            }
        })
    }

    /**
     * Clear all conversation memories. Useful for resets.
     */
    fun clearMemories(callback: (Boolean) -> Unit) {
        if (!isConfigured()) {
            Log.w(TAG, "Supabase is not configured yet.")
            callback(false)
            return
        }

        val url = "$supabaseUrl/rest/v1/zoya_memories?id=gt.0" // matches all rows

        val request = Request.Builder()
            .url(url)
            .header("apikey", supabaseAnonKey)
            .header("Authorization", "Bearer $supabaseAnonKey")
            .delete()
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e(TAG, "Failed to clear memories", e)
                callback(false)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    callback(response.isSuccessful)
                }
            }
        })
    }
}
