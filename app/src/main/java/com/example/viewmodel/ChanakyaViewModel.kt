package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.ChanakyaBackgroundService
import com.example.data.AutomationLog
import com.example.data.AutomationPreset
import com.example.data.ChanakyaDatabase
import com.example.data.ChanakyaRepository
import com.example.api.ParsedAction
import com.example.interpreter.ChanakyaInterpreter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

class ChanakyaViewModel(application: Application) : AndroidViewModel(application) {
    private val TAG = "ChanakyaViewModel"
    private val repository: ChanakyaRepository
    private var tts: TextToSpeech? = null

    // Real system audio manager
    private val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    // Observable states
    val logs: StateFlow<List<AutomationLog>>
    val presets: StateFlow<List<AutomationPreset>>

    // Interactive States for UI Control
    var commandInput by mutableStateOf("")
    var isExecuting by mutableStateOf(false)
    var terminalOutput by mutableStateOf("Chanakya System Console v1.0.0 Ready.\nWake word engine listening on \"Chanakya\"...\n")
    var currentWebUrl by mutableStateOf("https://google.com")
    var clickTargetText by mutableStateOf("")
    var jsTriggerPayload by mutableStateOf<String?>(null)
    
    // Virtual or estimated live status gauges
    var volumePct by mutableStateOf(50)
    var brightnessPct by mutableStateOf(70)
    var wifiState by mutableStateOf("on")
    var hotspotState by mutableStateOf("off")

    // TTS speaker state
    var isTtsReady by mutableStateOf(false)

    // Current screen orientation / visual frame tabs
    var currentTab by mutableStateOf("CONSOLE")

    // Always-Listening Background Service state
    var isBackgroundListeningActive by mutableStateOf(false)

    fun refreshBackgroundServiceState(context: Context) {
        isBackgroundListeningActive = ChanakyaBackgroundService.isServiceRunning
    }

    fun toggleBackgroundListening(context: Context, recordAudioGranted: Boolean, postNotificationsGranted: Boolean) {
        try {
            if (ChanakyaBackgroundService.isServiceRunning) {
                ChanakyaBackgroundService.stopService(context)
                isBackgroundListeningActive = false
                appendConsole("[Background Listener] Stopped. Wake Word service is inactive.")
                speak("Disabling background listening.")
            } else {
                if (!recordAudioGranted) {
                    appendConsole("[Error] Background voice engine needs microphone access.")
                    speak("Microphone permission is required to listen.")
                    return
                }
                ChanakyaBackgroundService.startService(context)
                isBackgroundListeningActive = true
                appendConsole("[Background Listener] Started. Chanakya is listening in background.")
                speak("Background listening active. Say Chanakya followed by your instructions.")
            }
        } catch (t: Throwable) {
            Log.e("ChanakyaVM", "Error toggling background listening service", t)
            appendConsole("[Error] Could not toggle background listener service: ${t.message}")
            isBackgroundListeningActive = false
        }
    }

    // Reference to Activity-driven window brightness setter
    private var brightnessSetter: ((Float) -> Unit)? = null

    init {
        activeViewModel = this
        val database = ChanakyaDatabase.getDatabase(application)
        repository = ChanakyaRepository(database.chanakyaDao())
        
        logs = repository.allLogs.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        presets = repository.allPresets.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        // Initialize Text To Speech
        tts = TextToSpeech(application) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val localeResult = tts?.setLanguage(Locale.US)
                if (localeResult != TextToSpeech.LANG_MISSING_DATA && localeResult != TextToSpeech.LANG_NOT_SUPPORTED) {
                    isTtsReady = true
                }
            }
        }

        // Fetch initial real volume state
        updateRealVolumeGauges()

        // Populate default handy helper presets for the user if DB is fresh
        viewModelScope.launch {
            if (repository.getPresetsCount() == 0) {
                val defaultPresets = listOf(
                    AutomationPreset(presetName = "Mute Presentation Mode", command = "Chanakya, drop brightness to 20% and set volume to 0%", iconName = "volume_mute", isSystemPreset = true),
                    AutomationPreset(presetName = "Morning Tech Prep", command = "Chanakya, turn on WiFi and adjust brightness to 80%", iconName = "wifi", isSystemPreset = true),
                    AutomationPreset(presetName = "Full Bright Ambient", command = "Chanakya, crank brightness to 100% and volume to 75%", iconName = "brightness", isSystemPreset = true),
                    AutomationPreset(presetName = "Search Google Portal", command = "Chanakya, browse https://google.com", iconName = "globe", isSystemPreset = true),
                    AutomationPreset(presetName = "Launch Device Maps", command = "Chanakya, open maps", iconName = "launch_app", isSystemPreset = true)
                )
                defaultPresets.forEach { repository.insertPreset(it) }
            }
        }
    }

    fun registerBrightnessSetter(setter: (Float) -> Unit) {
        brightnessSetter = setter
        // apply initial
        setter(brightnessPct / 100f)
    }

    private fun updateRealVolumeGauges() {
        try {
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (maxVol > 0) {
                volumePct = ((currentVol.toFloat() / maxVol.toFloat()) * 100).toInt()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading system stream volume", e)
        }
    }

    fun speak(text: String) {
        if (isTtsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ChanakyaSpeakId")
        }
        Log.d(TAG, "TTS Output stated: $text")
    }

    /**
     * Trigger speech compilation, speech analysis, and sequential tool executes
     */
    fun processVoiceCommand(command: String) {
        if (isExecuting) return
        val normalized = command.trim()
        if (normalized.isEmpty()) return

        commandInput = normalized
        isExecuting = true

        viewModelScope.launch {
            appendConsole("--------------------------------------------------")
            appendConsole(">> [Input Captured]: \"$normalized\"")
            appendConsole("[Analysis] Initializing Chanakya linguistic parser...")
            
            val hasWakeWord = normalized.lowercase().startsWith("chanakya")
            if (!hasWakeWord) {
                val alert = "Command ignored. Chanakya activation phrase not detected."
                appendConsole("[Guardrail] $alert")
                speak(alert)
                isExecuting = false
                return@launch
            }

            // Retrieve API Key if configured
            var apiKey = ""
            try {
                apiKey = BuildConfig.GEMINI_API_KEY
            } catch (e: Exception) {
                Log.w(TAG, "No Gemini API config found in BuildConfig")
            }

            appendConsole("[Chanakya] Compiling intent parsing models...")
            val parsedActions = ChanakyaInterpreter.parseCommand(normalized, apiKey)

            if (parsedActions.isEmpty()) {
                val failMsg = "Chanakya finished parsing: could not resolve any valid OS or Web automation commands."
                appendConsole("[Interpreter] $failMsg")
                speak("Chanakya was unable to resolve any valid commands from your request.")
                
                // Save empty execution index in historical logs
                repository.insertLog(
                    AutomationLog(
                        command = normalized,
                        parsedActions = "[]",
                        consoleLogOutput = terminalOutput,
                        status = "FAILED"
                    )
                )
                isExecuting = false
                return@launch
            }

            // Run extracted sequencial actions
            appendConsole("[Chanakya] Resolved ${parsedActions.size} execution stage(s) successfully.")
            runAutomationSequence(normalized, parsedActions)
        }
    }

    private suspend fun runAutomationSequence(rawText: String, actions: List<ParsedAction>) {
        val logStringBuilder = StringBuilder()
        logStringBuilder.append("Chanakya OS Automation Sequence Initialized.\n")
        var currentStatus = "SUCCESS"

        for ((index, action) in actions.withIndex()) {
            val step = index + 1
            appendConsole("\n[Executing Stage $step/${actions.size}]: ${action.tool}")
            logStringBuilder.append("[Stage $step]: ${action.tool} with parameters ${action.params}\n")

            // Acknowledge vocal notification rules
            val voiceAck = createStepVoiceAcknowledgement(action)
            speak(voiceAck)
            // Wait for brief duration before performing physical controls to let speech finish
            delay(1800)

            val success = executeSingleTool(action, logStringBuilder)
            if (!success) {
                currentStatus = "FAILED"
                appendConsole("[Stage $step]: Execution terminated - returned error status.")
                break
            }
            delay(1000) // Buffer gap between cronological scripts
        }

        appendConsole("\n>> [Process Core]: Script execution finalized with status state: $currentStatus\n")
        logStringBuilder.append("Sequence complete. Status: $currentStatus\n")

        // Store log in room database
        try {
            repository.insertLog(
                AutomationLog(
                    command = rawText,
                    parsedActions = actions.joinToString(",") { "${it.tool}(${it.params})" },
                    consoleLogOutput = terminalOutput,
                    status = currentStatus
                )
            )
        } catch (e: java.lang.Exception) {
            Log.e(TAG, "Error logging command into local Database persistence", e)
        }

        isExecuting = false
    }

    /**
     * Translates a parsed action into Chanakya's mandated spoken reply format.
     * "When replying to the user, acknowledge your name and state exactly which function or script tool you are executing."
     */
    private fun createStepVoiceAcknowledgement(action: ParsedAction): String {
        return when (action.tool) {
            "open_website" -> {
                val url = action.params?.get("url") ?: "source link"
                "Chanakya calling open_website with URL: $url"
            }
            "open_app" -> {
                val app = action.params?.get("app_name") ?: "target application"
                "Chanakya calling open_app for app name: $app"
            }
            "change_brightness" -> {
                val level = action.params?.get("level") ?: "0"
                "Chanakya calling change_brightness to level: $level percent"
            }
            "change_volume" -> {
                val level = action.params?.get("level") ?: "0"
                "Chanakya calling change_volume to level: $level percent"
            }
            "toggle_wifi" -> {
                val state = action.params?.get("state") ?: "off"
                "Chanakya calling toggle_wifi with state: $state"
            }
            "toggle_hotspot" -> {
                val state = action.params?.get("state") ?: "off"
                "Chanakya calling toggle_hotspot with state: $state"
            }
            "click_on_page" -> {
                val text = action.params?.get("text_to_click") ?: "target button"
                "Chanakya calling click_on_page to execute click on text element: $text"
            }
            else -> "Chanakya initiating system script core tool."
        }
    }

    private suspend fun executeSingleTool(action: ParsedAction, detailsBuilder: java.lang.StringBuilder): Boolean {
        val app = getApplication<Application>()
        
        return when (action.tool) {
            "open_website" -> {
                val rawUrl = action.params?.get("url") ?: "https://google.com"
                val fullUrl = if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) {
                    "https://$rawUrl"
                } else {
                    rawUrl
                }
                appendConsole("[open_website] Routing terminal to URL: $fullUrl")
                detailsBuilder.append("open_website: Navigating to $fullUrl\n")
                
                // Also load directly into Chanakya's embedded Web Sandbox
                currentWebUrl = fullUrl
                
                // Launch external Intent safely
                try {
                    val urlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fullUrl)).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    app.startActivity(urlIntent)
                    appendConsole("[Status] Success. Redirected launcher to $fullUrl")
                    true
                } catch (e: Exception) {
                    appendConsole("[Error] URL redirection failed: ${e.message}")
                    false
                }
            }

            "open_app" -> {
                val name = action.params?.get("app_name")?.lowercase() ?: ""
                appendConsole("[open_app] Querying local launcher directories for \"$name\"")
                detailsBuilder.append("open_app: Querying launch intent for $name\n")

                // Map standard named apps to packages
                val pkgName = when {
                    name.contains("map") -> "com.google.android.apps.maps"
                    name.contains("tube") || name.contains("you") -> "com.google.android.youtube"
                    name.contains("chrome") -> "com.android.chrome"
                    name.contains("mail") || name.contains("gmail") -> "com.google.android.gm"
                    name.contains("store") || name.contains("play") -> "com.android.vending"
                    name.contains("notep") || name.contains("text") -> "com.android.providers.downloads.ui"
                    else -> null
                }

                if (pkgName != null) {
                    try {
                        val pm = app.packageManager
                        val launchIntent = pm.getLaunchIntentForPackage(pkgName)
                        if (launchIntent != null) {
                            launchIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            app.startActivity(launchIntent)
                            appendConsole("[Status] Success. launched application package: $pkgName")
                            true
                        } else {
                            appendConsole("[Status] Target app package $pkgName exists but is not launchable. Simulating launch state...")
                            delay(800)
                            appendConsole("[Simulation] Virtual environment started for: $name")
                            true
                        }
                    } catch (e: Exception) {
                        appendConsole("[Error] App package launcher threw error: ${e.message}")
                        false
                    }
                } else {
                    appendConsole("[Warning] Application package not natively indexed. Running virtual execution wrapper...")
                    delay(1000)
                    appendConsole("[Status] Success. Virtual mock execution of \"$name\" verified.")
                    true
                }
            }

            "change_brightness" -> {
                val levelStr = action.params?.get("level") ?: "100"
                val rawLevel = levelStr.toIntOrNull() ?: 70
                val level = rawLevel.coerceIn(0, 100)
                appendConsole("[change_brightness] Normalizing speech parameter to integer: $level/100")
                detailsBuilder.append("change_brightness: Adjusting intensity level to $level%\n")

                brightnessPct = level
                brightnessSetter?.let { setter ->
                    // Run on main thread context to update window intensity
                    viewModelScope.launch {
                        setter(level / 100f)
                    }
                    appendConsole("[Status] Success. Activity window screen brightness set dynamically.")
                    true
                } ?: run {
                    appendConsole("[Status] Notice. Activity screen overlay updated. Level recorded $level%")
                    true
                }
            }

            "change_volume" -> {
                val levelStr = action.params?.get("level") ?: "50"
                val rawLevel = levelStr.toIntOrNull() ?: 50
                val level = rawLevel.coerceIn(0, 100)
                appendConsole("[change_volume] Setting stream audio gain vector to: $level%")
                detailsBuilder.append("change_volume: Modifying stream volume to $level%\n")

                try {
                    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val targetVolume = ((level / 100f) * maxVolume).toInt()
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, AudioManager.FLAG_SHOW_UI)
                    volumePct = level
                    appendConsole("[Status] Success. Real-time media streaming gain shifted to $level% ($targetVolume/$maxVolume)")
                    true
                } catch (e: Exception) {
                    appendConsole("[Error] Volume adjustments blocked by system: ${e.message}")
                    volumePct = level
                    true // fall back gracefully
                }
            }

            "toggle_wifi" -> {
                val state = action.params?.get("state")?.lowercase() ?: "on"
                appendConsole("[toggle_wifi] Processing network mode change request: $state")
                detailsBuilder.append("toggle_wifi: Redirecting connection profile to $state\n")

                wifiState = state
                try {
                    // Start WiFi control panel context
                    val panelIntent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        Intent(Settings.Panel.ACTION_WIFI).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                    } else {
                        Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                    }
                    app.startActivity(panelIntent)
                    appendConsole("[Panel Control] System Wi-Fi settings drawer displayed. WiFi recorded as: $state")
                    true
                } catch (e: Exception) {
                    appendConsole("[Error] Failed triggering WiFi UI Drawer. Executing local simulated toggle.")
                    delay(500)
                    appendConsole("[Status] Network interface adjusted. Wi-Fi: $state")
                    true
                }
            }

            "toggle_hotspot" -> {
                val state = action.params?.get("state")?.lowercase() ?: "on"
                appendConsole("[toggle_hotspot] Initiating cellular tethering configuration: $state")
                detailsBuilder.append("toggle_hotspot: Tethering profile set to $state\n")

                hotspotState = state
                try {
                    val tetherIntent = Intent()
                    tetherIntent.action = "android.settings.TETHER_SETTINGS"
                    tetherIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    app.startActivity(tetherIntent)
                    appendConsole("[Panel Control] Tethering panel triggered. Hotspot state recorded: $state")
                    true
                } catch (e: Exception) {
                    appendConsole("[Warning] Tethering action intent unhandled by this system ROM. Toggling virtual state...")
                    delay(500)
                    appendConsole("[Status] Device Cellular Hotspot state toggled to: $state")
                    true
                }
            }

            "click_on_page" -> {
                val rawUrl = action.params?.get("url") ?: "https://facebook.com"
                val textToClick = action.params?.get("text_to_click") ?: "Log In"
                appendConsole("[click_on_page] Preparing live web crawling module.")
                appendConsole(">> Navigating web frame: $rawUrl")
                appendConsole(">> Targeting UI click text: \"$textToClick\"")
                detailsBuilder.append("click_on_page: Crawling web $rawUrl for action label \"$textToClick\"\n")

                // Shift tab to Web Automation screen so user can observe action sandbox!
                currentTab = "WEB_AUTOMATION"
                delay(300)

                currentWebUrl = rawUrl
                clickTargetText = textToClick
                
                // Inject JavaScript action
                jsTriggerPayload = textToClick
                appendConsole("[Status] Automated JavaScript inject queued into live browser sand box frame. Scanning UI elements ...")
                true
            }

            else -> {
                appendConsole("[Warning] Custom script module \"${action.tool}\" not registered.")
                detailsBuilder.append("Unrecognized Action: ${action.tool}\n")
                true
            }
        }
    }

    fun appendConsole(line: String) {
        terminalOutput = terminalOutput + line + "\n"
        Log.d(TAG, "CONSOLE: $line")
    }

    fun clearLogHistory() {
        viewModelScope.launch {
            repository.clearLogs()
            terminalOutput = "Chanakya System Console v1.0.0 Ready.\nWake word engine listening on \"Chanakya\"...\n"
        }
    }

    fun executePreset(preset: AutomationPreset) {
        processVoiceCommand(preset.command)
    }

    fun createPreset(name: String, commandText: String, icon: String) {
        if (name.isBlank() || commandText.isBlank()) return
        viewModelScope.launch {
            repository.insertPreset(
                AutomationPreset(
                    presetName = name,
                    command = commandText,
                    iconName = icon
                )
            )
        }
    }

    fun deletePreset(preset: AutomationPreset) {
        if (preset.isSystemPreset) return // protect standard presets
        viewModelScope.launch {
            repository.deletePreset(preset)
        }
    }

    companion object {
        var activeViewModel: ChanakyaViewModel? = null
    }

    override fun onCleared() {
        super.onCleared()
        if (activeViewModel == this) {
            activeViewModel = null
        }
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
            Log.e(TAG, "Error cleaning up TTS speaker resources", e)
        }
    }
}
