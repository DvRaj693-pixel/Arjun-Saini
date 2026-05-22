package com.example.interpreter

import android.util.Log
import com.example.api.Content
import com.example.api.GenerateContentRequest
import com.example.api.GenerationConfig
import com.example.api.Part
import com.example.api.ParsedAction
import com.example.api.RetrofitClient
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ChanakyaInterpreter {
    private const val TAG = "ChanakyaInterpreter"

    // System instruction guiding the Gemini model to parse sentences as clear JSON tool actions
    private val SYSTEM_INSTRUCTION_TEXT = """
        You are Chanakya, the core system automation logic engine. 
        Analyze the user's vocal activation input and output a valid JSON array of tool calls.
        Do NOT reply with any conversations, explanations, markdown, or text. Output ONLY the JSON array.
        
        The allowed tools and their exact parameters are:
        1. {"tool": "open_website", "params": {"url": "<full_expanded_url_starting_with_http_or_https>"}}
           Example: "Chanakya, browse facebook" -> [{"tool": "open_website", "params": {"url": "https://facebook.com"}}]
        2. {"tool": "open_app", "params": {"app_name": "<name_of_the_app>"}}
           Example: "Chanakya, launch maps" -> [{"tool": "open_app", "params": {"app_name": "maps"}}]
        3. {"tool": "change_brightness", "params": {"level": "<integer_0_to_100>"}}
           Example: "Chanakya, dim screen to 30 percent" -> [{"tool": "change_brightness", "params": {"level": "30"}}]
        4. {"tool": "change_volume", "params": {"level": "<integer_0_to_100>"}}
           Example: "Chanakya, crank the volume to 80" -> [{"tool": "change_volume", "params": {"level": "80"}}]
        5. {"tool": "toggle_wifi", "params": {"state": "<on_or_off>"}}
           Example: "Chanakya, cut wifi connection" -> [{"tool": "toggle_wifi", "params": {"state": "off"}}]
        6. {"tool": "toggle_hotspot", "params": {"state": "<on_or_off>"}}
           Example: "Chanakya, start cellular hotspot" -> [{"tool": "toggle_hotspot", "params": {"state": "on"}}]
        7. {"tool": "click_on_page", "params": {"url": "<target_url>", "text_to_click": "<label_or_button_text>"}}
           Example: "Chanakya, load facebook and click Log In" -> [{"tool": "click_on_page", "params": {"url": "https://facebook.com", "text_to_click": "Log In"}}]
           
        If multiple instructions are combined, list them in cronological sequence inside the JSON array.
        If no tool triggers apply, return an empty JSON array: []
    """.trimIndent()

    suspend fun parseWithGemini(command: String, apiKey: String): List<ParsedAction> = withContext(Dispatchers.IO) {
        if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
            Log.w(TAG, "Gemini API key is empty or default, skipping network parsing")
            return@withContext emptyList()
        }

        try {
            val request = GenerateContentRequest(
                contents = listOf(Content(parts = listOf(Part(text = "User instruction: \"$command\"")))),
                generationConfig = GenerationConfig(
                    responseMimeType = "application/json",
                    temperature = 0.1f
                ),
                systemInstruction = Content(parts = listOf(Part(text = SYSTEM_INSTRUCTION_TEXT)))
            )

            val response = RetrofitClient.service.generateContent(apiKey, request)
            val jsonText = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text

            if (!jsonText.isNullOrEmpty()) {
                Log.d(TAG, "Gemini parsing result: $jsonText")
                val type = Types.newParameterizedType(List::class.java, ParsedAction::class.java)
                val adapter = RetrofitClient.jsonMoshi.adapter<List<ParsedAction>>(type)
                
                // Clean markdown tags if model ignored responseMimeType
                val cleanedJson = jsonText.trim()
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()

                return@withContext adapter.fromJson(cleanedJson) ?: emptyList()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error compiling automation triggers via Gemini API: ${e.message}", e)
        }
        return@withContext emptyList()
    }

    /**
     * Highly robust local regex interpreter.
     * Takes over whenever network is unavailable, Gemini fails, or Gemini Key is unconfigured.
     */
    fun parseLocally(command: String): List<ParsedAction> {
        val actions = mutableListOf<ParsedAction>()
        val lowercaseCmd = command.lowercase().trim()

        // 1. WiFi Toggles
        if (lowercaseCmd.contains("wifi") || lowercaseCmd.contains("wi-fi")) {
            val state = if (lowercaseCmd.contains("off") || lowercaseCmd.contains("disable") || lowercaseCmd.contains("disconnect")) "off" else "on"
            actions.add(ParsedAction("toggle_wifi", mapOf("state" to state)))
        }

        // 2. Hotspot Toggles
        if (lowercaseCmd.contains("hotspot") || lowercaseCmd.contains("tether")) {
            val state = if (lowercaseCmd.contains("off") || lowercaseCmd.contains("disable") || lowercaseCmd.contains("stop")) "off" else "on"
            actions.add(ParsedAction("toggle_hotspot", mapOf("state" to state)))
        }

        // 3. Brightness level changes
        val brightnessPattern = Regex("""brightness.*?(?:to|at|up to|down to)?\s*(\d+)""")
        brightnessPattern.find(lowercaseCmd)?.let { match ->
            val level = match.groupValues[1]
            actions.add(ParsedAction("change_brightness", mapOf("level" to level)))
        } ?: run {
            if (lowercaseCmd.contains("dim") || lowercaseCmd.contains("darker")) {
                actions.add(ParsedAction("change_brightness", mapOf("level" to "30")))
            } else if (lowercaseCmd.contains("bright") || lowercaseCmd.contains("lighter")) {
                actions.add(ParsedAction("change_brightness", mapOf("level" to "90")))
            }
        }

        // 4. Volume level changes
        val volumePattern = Regex("""volume.*?(?:to|at|up to|down to)?\s*(\d+)""")
        volumePattern.find(lowercaseCmd)?.let { match ->
            val level = match.groupValues[1]
            actions.add(ParsedAction("change_volume", mapOf("level" to level)))
        } ?: run {
            if (lowercaseCmd.contains("mute") || lowercaseCmd.contains("silent")) {
                actions.add(ParsedAction("change_volume", mapOf("level" to "0")))
            } else if (lowercaseCmd.contains("louder") || lowercaseCmd.contains("crank")) {
                actions.add(ParsedAction("change_volume", mapOf("level" to "80")))
            }
        }

        // 5. Open URL/Websites
        // Check "open facebook.com" or "open http://facebook.com" or "go to facebook.com"
        val webPattern = Regex("""(?:open|goto|go to|browse|website)\s+([a-zA-Z0-9.-]+\.[a-zA-Z]{2,}(?::\d+)?(?:/[^\s]*)?)""")
        webPattern.find(lowercaseCmd)?.let { match ->
            val rawUrl = match.groupValues[1]
            val fullUrl = if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) {
                "https://$rawUrl"
            } else {
                rawUrl
            }
            actions.add(ParsedAction("open_website", mapOf("url" to fullUrl)))
        } ?: run {
            // Check mapped aliases
            if (lowercaseCmd.contains("facebook")) {
                actions.add(ParsedAction("open_website", mapOf("url" to "https://facebook.com")))
            } else if (lowercaseCmd.contains("google")) {
                if (!lowercaseCmd.contains("maps")) { // avoid collision with google maps app
                    actions.add(ParsedAction("open_website", mapOf("url" to "https://google.com")))
                }
            } else if (lowercaseCmd.contains("youtube")) {
                actions.add(ParsedAction("open_website", mapOf("url" to "https://youtube.com")))
            } else if (lowercaseCmd.contains("github")) {
                actions.add(ParsedAction("open_website", mapOf("url" to "https://github.com")))
            }
        }

        // 6. Click on page (Web Automation)
        // e.g. "click log in on facebook.com"
        val clickPattern = Regex("""click\s+(.+?)\s+on\s+(.+?)$""")
        clickPattern.find(lowercaseCmd)?.let { match ->
            val label = match.groupValues[1].trim()
            val webDomain = match.groupValues[2].trim()
            val fullUrl = if (!webDomain.startsWith("http://") && !webDomain.startsWith("https://")) {
                "https://$webDomain"
            } else {
                webDomain
            }
            actions.add(ParsedAction("click_on_page", mapOf("url" to fullUrl, "text_to_click" to label)))
        }

        // 7. General App Launching
        if (actions.isEmpty()) {
            val appPattern = Regex("""(?:open|launch|run)\s+([a-zA-Z0-9\s]+)""")
            appPattern.find(lowercaseCmd)?.let { match ->
                val appName = match.groupValues[1].trim()
                // Ensure it's not a url we missed
                if (!appName.contains(".")) {
                    actions.add(ParsedAction("open_app", mapOf("app_name" to appName)))
                }
            }
        }

        return actions
    }

    suspend fun parseCommand(command: String, apiKey: String): List<ParsedAction> {
        val query = command.trim()
        val formattedQuery = if (query.lowercase().startsWith("chanakya")) {
            query.substring(8).trim().removePrefix(",").trim()
        } else {
            query
        }

        if (formattedQuery.isEmpty()) return emptyList()

        // Attempt Gemini API first
        val geminiResult = parseWithGemini(formattedQuery, apiKey)
        if (geminiResult.isNotEmpty()) {
            return geminiResult
        }

        // Local regex fallback
        return parseLocally(formattedQuery)
    }
}
