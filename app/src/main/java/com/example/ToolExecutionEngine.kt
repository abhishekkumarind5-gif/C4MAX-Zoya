package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat

class ToolExecutionEngine(private val context: Context) {

    private val TAG = "ToolExecutionEngine"

    fun openApp(packageName: String): String {
        Log.d(TAG, "Executing openApp for package: $packageName")
        
        // Match common human names to package names
        val targetPackage = when (packageName.lowercase().trim()) {
            "youtube" -> "com.google.android.youtube"
            "instagram" -> "com.instagram.android"
            "calculator" -> "com.android.calculator2"
            "chrome" -> "com.android.chrome"
            "whatsapp" -> "com.whatsapp"
            "gmail" -> "com.google.android.gm"
            "maps" -> "com.google.android.apps.maps"
            "spotify" -> "com.spotify.music"
            else -> packageName
        }

        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(targetPackage)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                "Successfully opened the app: $packageName (using package: $targetPackage)."
            } else {
                // If it fails, try a direct web search deep link or store search as fallback
                val searchIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$targetPackage")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(searchIntent)
                "The app with package name '$targetPackage' isn't installed. I've opened the Play Store for you to download it, babe."
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error opening app", e)
            "Aww, couldn't open $packageName. Error: ${e.localizedMessage}"
        }
    }

    fun searchAndCallContact(contactName: String): String {
        Log.d(TAG, "Executing searchAndCallContact for: $contactName")
        
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return "Error: Contact list permission not granted. Tell the user to turn on READ_CONTACTS permission in settings, or else I can't stalk their friends."
        }
        
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            return "Error: Call Phone permission not granted. Sassy alert: Tell them to grant CALL_PHONE permission so I can dial for them."
        }

        val phoneNumber = findContactNumber(contactName)
        if (phoneNumber == null) {
            return "Couldn't find any contact named '$contactName' in your phone, sweetheart. Try another name?"
        }

        return try {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$phoneNumber")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Dialing $contactName at $phoneNumber now, darling. Hope they are ready for you!"
        } catch (e: Exception) {
            Log.e(TAG, "Error placing call", e)
            "Ugh, couldn't place the call to $contactName. Reason: ${e.localizedMessage}"
        }
    }

    fun sendWhatsAppMessage(contactName: String, message: String): String {
        Log.d(TAG, "Executing sendWhatsAppMessage to: $contactName")
        
        // Find number if possible
        var number = findContactNumber(contactName) ?: contactName
        // Strip non-digits
        val cleanNumber = number.filter { it.isDigit() }

        return try {
            val uri = Uri.parse("https://api.whatsapp.com/send?phone=$cleanNumber&text=${Uri.encode(message)}")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opening WhatsApp to message $contactName. Message pre-filled: \"$message\""
        } catch (e: Exception) {
            Log.e(TAG, "Error sending WhatsApp", e)
            "Oops, failed to deep link into WhatsApp. Tell them to install it first!"
        }
    }

    fun sendGmail(recipientEmail: String, subject: String, body: String): String {
        Log.d(TAG, "Executing sendGmail to: $recipientEmail")
        
        return try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:")
                putExtra(Intent.EXTRA_EMAIL, arrayOf(recipientEmail))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Launched your email client to draft a message to $recipientEmail, handsome."
        } catch (e: Exception) {
            Log.e(TAG, "Error launching email intent", e)
            "Aww, failed to draft that email. Reason: ${e.localizedMessage}"
        }
    }

    private fun findContactNumber(name: String): String? {
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$name%")

        try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    if (numberIdx != -1) {
                        return cursor.getString(numberIdx)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Query contacts failed", e)
        }
        return null
    }
}
