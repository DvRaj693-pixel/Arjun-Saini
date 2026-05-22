package com.example

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.viewmodel.ChanakyaViewModel
import java.util.Locale

class ChanakyaBackgroundService : Service() {
    private val TAG = "ChanakyaBgService"
    private val CHANNEL_ID = "ChanakyaListeningChannel"
    private var speechRecognizer: SpeechRecognizer? = null
    private var recognizerIntent: Intent? = null
    private val handler = Handler(Looper.getMainLooper())
    private var isListening = false
    private var shouldStopRecognizer = false

    companion object {
        var isServiceRunning = false

        fun startService(context: Context) {
            val intent = Intent(context, ChanakyaBackgroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context, ChanakyaBackgroundService::class.java)
            context.stopService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate base setup initialized.")
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand trigger action.")
        isServiceRunning = true
        shouldStopRecognizer = false

        val notification = createNotification("Monitoring background context...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                startForeground(
                    1, 
                    notification, 
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } catch (e: Throwable) {
                Log.e(TAG, "Fail start microphone service type, trying fallback", e)
                try {
                    startForeground(1, notification)
                } catch (t: Throwable) {
                    Log.e(TAG, "Absolute fallback failure starting foreground service", t)
                }
            }
        } else {
            try {
                startForeground(1, notification)
            } catch (t: Throwable) {
                Log.e(TAG, "Absolute fallback failure starting foreground service below Q", t)
            }
        }

        startSpeechRecognizer()
        return START_STICKY
    }

    private fun startSpeechRecognizer() {
        handler.post {
            try {
                if (speechRecognizer != null) {
                    try {
                        speechRecognizer?.stopListening()
                        speechRecognizer?.destroy()
                    } catch (e: Throwable) {
                        Log.e(TAG, "Error cleaning old recognizer", e)
                    }
                    speechRecognizer = null
                }

                if (shouldStopRecognizer) return@post

                // Safety: Avoid SecurityException or IllegalStateException when permission is missing or service type is invalid
                val hasRecordAudio = androidx.core.content.ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED

                if (!hasRecordAudio) {
                    Log.w(TAG, "Microphone permission is not granted. Aborting background recognizer engine.")
                    updateNotification("Microphone permission required for ambient listening.")
                    stopSelf()
                    return@post
                }

                if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                    Log.e(TAG, "Standard Voice recognition is unavailable on this device model.")
                    updateNotification("Speech recognition is not supported on this device.")
                    return@post
                }

                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
                speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        Log.d(TAG, "onReadyForSpeech: Sound capture active")
                        isListening = true
                        updateNotification("Chanakya in background listening for \"Chanakya\" command...")
                    }

                    override fun onBeginningOfSpeech() {
                        Log.d(TAG, "onBeginningOfSpeech: user start talking")
                    }

                    override fun onRmsChanged(rmsdB: Float) {}

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        Log.d(TAG, "onEndOfSpeech")
                        isListening = false
                    }

                    override fun onError(error: Int) {
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "Audio record error"
                            SpeechRecognizer.ERROR_CLIENT -> "Speech recognizer client error"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permissions denied"
                            SpeechRecognizer.ERROR_NETWORK -> "Network failure"
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network speed timeout"
                            SpeechRecognizer.ERROR_NO_MATCH -> "Silence/No match"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic busy or parsing"
                            SpeechRecognizer.ERROR_SERVER -> "Server parsing failure"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Voice pause timeout"
                            else -> "Generic Speech error $error"
                        }
                        Log.w(TAG, "Recognizer state event error: $msg")
                        isListening = false
                        restartListeningLater()
                    }

                    override fun onResults(results: Bundle?) {
                        isListening = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        if (!matches.isNullOrEmpty()) {
                            Log.d(TAG, "Recognized candidates: $matches")
                            for (text in matches) {
                                if (text.lowercase().contains("chanakya")) {
                                    Log.i(TAG, "Matched wake word command in: \"$text\"")
                                    dispatchCommand(text)
                                    break
                                }
                            }
                        }
                        restartListeningLater()
                    }

                    override fun onPartialResults(partialResults: Bundle?) {}

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }

                speechRecognizer?.startListening(recognizerIntent)
            } catch (e: Throwable) {
                Log.e(TAG, "Failed initiating speech cycle", e)
                restartListeningLater()
            }
        }
    }

    private fun restartListeningLater() {
        if (shouldStopRecognizer) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (!shouldStopRecognizer && !isListening) {
                startSpeechRecognizer()
            }
        }, 1200)
    }

    private fun dispatchCommand(command: String) {
        handler.post {
            val activeVM = ChanakyaViewModel.activeViewModel
            if (activeVM != null) {
                activeVM.processVoiceCommand(command)
            } else {
                Log.i(TAG, "ViewModel is inactive. Launching activity to execute command context...")
                // Wake the core application cleanly
                try {
                    val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        putExtra("VOICE_COMMAND_INPUT", command)
                    }
                    if (launchIntent != null) {
                        startActivity(launchIntent)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Activity execution lookup failed: ${e.message}")
                }
            }
        }
    }

    private fun createNotification(content: String): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                this, 
                0, 
                launchIntent, 
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            null
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Chanakya AI Assistant")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(content: String) {
        try {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val notification = createNotification(content)
            notificationManager.notify(1, notification)
        } catch (e: Throwable) {
            Log.e(TAG, "Cannot update notification content", e)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelName = "Chanakya Background Orchestration"
            val channel = NotificationChannel(
                CHANNEL_ID,
                channelName,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls background service that processes ambient AI trigger words"
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        Log.d(TAG, "destroyService backdrop lifecycle invoked.")
        isServiceRunning = false
        shouldStopRecognizer = true
        handler.removeCallbacksAndMessages(null)
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        } catch (e: Throwable) {
            Log.e(TAG, "Failed cleanup on speech component destroy", e)
        }
        speechRecognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
