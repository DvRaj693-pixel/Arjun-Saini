package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.data.AutomationLog
import com.example.data.AutomationPreset
import com.example.ui.WebSandbox
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.ChanakyaViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Create the ViewModel with custom Factory to pass Application context cleanly
        val viewModel: ChanakyaViewModel by viewModels {
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ChanakyaViewModel(application) as T
                }
            }
        }

        // Handle real screen brightness updates for the active window
        viewModel.registerBrightnessSetter { brightness ->
            val lp = window.attributes
            lp.screenBrightness = brightness.coerceIn(0f, 1f)
            window.attributes = lp
        }

        handleVoiceCommandIntent(intent, viewModel)

        setContent {
            MyApplicationTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        // Custom system bar space protector
                        Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                    }
                ) { innerPadding ->
                    ChanakyaMainScreen(
                        viewModel = viewModel,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val viewModel: ChanakyaViewModel by viewModels {
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ChanakyaViewModel(application) as T
                }
            }
        }
        handleVoiceCommandIntent(intent, viewModel)
    }

    private fun handleVoiceCommandIntent(intent: android.content.Intent?, viewModel: ChanakyaViewModel) {
        val command = intent?.getStringExtra("VOICE_COMMAND_INPUT")
        if (!command.isNullOrEmpty()) {
            viewModel.processVoiceCommand(command)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChanakyaMainScreen(viewModel: ChanakyaViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Refresh background listener state on creation
    LaunchedEffect(Unit) {
        viewModel.refreshBackgroundServiceState(context)
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val recordAudioGranted = results[android.Manifest.permission.RECORD_AUDIO] == true
        val postNotificationsGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            results[android.Manifest.permission.POST_NOTIFICATIONS] == true
        } else {
            true
        }

        if (recordAudioGranted) {
            viewModel.toggleBackgroundListening(context, true, postNotificationsGranted)
        } else {
            viewModel.appendConsole("[Bluetooth/Audio] Permission denied. Background listener deactivated.")
            viewModel.speak("Microphone permission is required to listen in the background.")
        }
    }

    val recordAudioPermissionGranted = ContextCompat.checkSelfPermission(
        context, android.Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    val postNotificationsPermissionGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    val logsList by viewModel.logs.collectAsState()
    val presetsList by viewModel.presets.collectAsState()

    var showCreatePresetDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }
    var presetCmdInput by remember { mutableStateOf("") }

    // Pulsing wake status dot animation for cyber console aesthetic
    val infiniteTransition = rememberInfiniteTransition(label = "wake_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )

    // Keyboard behavior and layout structure
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0C)) // Immersive dark system canvas
    ) {
        // --- 1. CORE IMMERSIVE HEADER ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "CHANAKYA",
                    style = TextStyle(
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        color = Color.White,
                        letterSpacing = (-0.5).sp
                    )
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Pulsing Status Core Glow Indicator
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .drawBehind {
                                drawCircle(
                                    color = Color(0xFF22D3EE),
                                    alpha = pulseAlpha,
                                    radius = size.minDimension / 1.1f
                                )
                            }
                            .background(Color(0xFF22D3EE), shape = RoundedCornerShape(4.dp))
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SYSTEM ACTIVE",
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = Color(0xFF22D3EE).copy(alpha = 0.8f),
                            letterSpacing = 1.5.sp
                        )
                    )
                }
            }

            // High aesthetic refresh Settings widget
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x0DFFFFFF))
                    .border(1.dp, Color(0x1BFFFFFF), RoundedCornerShape(16.dp))
                    .clickable {
                        // Quick memory optimize logging action
                        viewModel.terminalOutput += "[System Refresh] Memory optimizer active. Cache cleared.\n"
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "System Refresh",
                    tint = Color.White
                )
            }
        }

        // --- 2. HARDWARE SLIDERS GRID ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Volume representation Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF161618)),
                border = BorderStroke(1.dp, Color(0x0DFFFFFF)),
                modifier = Modifier.weight(1f)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Notifications,
                            contentDescription = "Volume State",
                            tint = Color(0xFF22D3EE),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "${viewModel.volumePct}%",
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = Color(0xFF22D3EE),
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                    
                    LinearProgressIndicator(
                        progress = { viewModel.volumePct / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = Color(0xFF22D3EE),
                        trackColor = Color(0x1AFFFFFF)
                    )
                    
                    Text(
                        text = "VOLUME",
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8),
                            fontWeight = FontWeight.Medium,
                            letterSpacing = (-0.2).sp
                        )
                    )
                }
            }

            // Brightness representation Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF161618)),
                border = BorderStroke(1.dp, Color(0x0DFFFFFF)),
                modifier = Modifier.weight(1f)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Brightness State",
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "${viewModel.brightnessPct}%",
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = Color(0xFFF59E0B),
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                    
                    LinearProgressIndicator(
                        progress = { viewModel.brightnessPct / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = Color(0xFFF59E0B),
                        trackColor = Color(0x1AFFFFFF)
                    )
                    
                    Text(
                        text = "BRIGHTNESS",
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8),
                            fontWeight = FontWeight.Medium,
                            letterSpacing = (-0.2).sp
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // --- 3. NETWORK & TOGGLES SECTION ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Wi-Fi Button Node
            val wifiActive = viewModel.wifiState == "on"
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (wifiActive) Color(0xFF06B6D4).copy(alpha = 0.1f) else Color(0x0DFFFFFF)
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (wifiActive) Color(0xFF06B6D4).copy(alpha = 0.2f) else Color(0x1BFFFFFF)
                ),
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        viewModel.processVoiceCommand("Chanakya, wifi " + (if (wifiActive) "off" else "on"))
                    }
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(
                                color = if (wifiActive) Color(0xFF06B6D4) else Color(0x1AFFFFFF),
                                shape = RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Wi-Fi",
                            tint = if (wifiActive) Color.Black else Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = "Wi-Fi",
                            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = if (wifiActive) "ACTIVE" else "MUTED",
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = if (wifiActive) Color(0xFF22D3EE) else Color.White.copy(alpha = 0.4f),
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }

            // Hotspot Button Node
            val hotspotActive = viewModel.hotspotState == "on"
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (hotspotActive) Color(0xFF06B6D4).copy(alpha = 0.1f) else Color(0x0DFFFFFF)
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (hotspotActive) Color(0xFF06B6D4).copy(alpha = 0.2f) else Color(0x1BFFFFFF)
                ),
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        viewModel.processVoiceCommand("Chanakya, tether hotspot " + (if (hotspotActive) "off" else "on"))
                    }
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(
                                color = if (hotspotActive) Color(0xFF06B6D4) else Color(0x1AFFFFFF),
                                shape = RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Hotspot",
                            tint = if (hotspotActive) Color.Black else Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = "Hotspot",
                            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = if (hotspotActive) "ACTIVE" else "MUTED",
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = if (hotspotActive) Color(0xFF22D3EE) else Color.White.copy(alpha = 0.4f),
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }

            // Continuous Background Listener Node
            val listenerActive = viewModel.isBackgroundListeningActive
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (listenerActive) Color(0xFF10B981).copy(alpha = 0.1f) else Color(0x0DFFFFFF)
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (listenerActive) Color(0xFF10B981).copy(alpha = 0.2f) else Color(0x1BFFFFFF)
                ),
                modifier = Modifier
                    .weight(1.1f)
                    .clickable {
                        if (recordAudioPermissionGranted && postNotificationsPermissionGranted) {
                            viewModel.toggleBackgroundListening(context, true, true)
                        } else {
                            val perms = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                arrayOf(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                arrayOf(android.Manifest.permission.RECORD_AUDIO)
                            }
                            permissionsLauncher.launch(perms)
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(
                                color = if (listenerActive) Color(0xFF10B981) else Color(0x1AFFFFFF),
                                shape = RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Ambient Monitoring Mode",
                            tint = if (listenerActive) Color.Black else Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = "AlwaysOn",
                            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = if (listenerActive) "ACTIVE" else "OFFLINE",
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = if (listenerActive) Color(0xFF10B981) else Color.White.copy(alpha = 0.4f),
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // --- 4. DYNAMIC INTERACTIVE CONSOLE NAVIGATION TABS ---
        TabRow(
            selectedTabIndex = when (viewModel.currentTab) {
                "CONSOLE" -> 0
                "WEB_AUTOMATION" -> 1
                "PRESETS" -> 2
                "LOGS" -> 3
                else -> 0
            },
            containerColor = Color(0xFF0A0A0C),
            contentColor = Color(0xFF22D3EE),
            indicator = { tabPositions ->
                val activeTabIdx = when (viewModel.currentTab) {
                    "CONSOLE" -> 0
                    "WEB_AUTOMATION" -> 1
                    "PRESETS" -> 2
                    "LOGS" -> 3
                    else -> 0
                }
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[activeTabIdx]),
                    color = Color(0xFF22D3EE)
                )
            },
            divider = { HorizontalDivider(color = Color(0x0DFFFFFF)) }
        ) {
            Tab(
                selected = viewModel.currentTab == "CONSOLE",
                onClick = { viewModel.currentTab = "CONSOLE" },
                text = { Text("CONSOLE", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) }
            )
            Tab(
                selected = viewModel.currentTab == "WEB_AUTOMATION",
                onClick = { viewModel.currentTab = "WEB_AUTOMATION" },
                text = { Text("WEB AUTO", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) }
            )
            Tab(
                selected = viewModel.currentTab == "PRESETS",
                onClick = { viewModel.currentTab = "PRESETS" },
                text = { Text("MACROS", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) }
            )
            Tab(
                selected = viewModel.currentTab == "LOGS",
                onClick = { viewModel.currentTab = "LOGS" },
                text = { Text("LOGS", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) }
            )
        }

        // --- 4. FLUID FRAME CONTENT SWITCHER ---
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (viewModel.currentTab) {
                "CONSOLE" -> {
                    ConsoleView(viewModel = viewModel)
                }
                "WEB_AUTOMATION" -> {
                    WebAutomationSandboxView(viewModel = viewModel)
                }
                "PRESETS" -> {
                    PresetsMacrosView(
                        viewModel = viewModel,
                        presets = presetsList,
                        onCreatePresetClick = { showCreatePresetDialog = true }
                    )
                }
                "LOGS" -> {
                    HistoricalLogsView(viewModel = viewModel, logs = logsList)
                }
            }
        }
    }

    // --- POPUP DIALOGS ---

    if (showCreatePresetDialog) {
        AlertDialog(
            modifier = Modifier.border(width = 1.dp, color = Color(0xFF00FF66), shape = RoundedCornerShape(12.dp)),
            containerColor = Color(0xFF0D1117),
            titleContentColor = Color(0xFF00FF66),
            textContentColor = Color(0xFFE2E8F0),
            onDismissRequest = { showCreatePresetDialog = false },
            title = {
                Text(
                    text = "CREATE CUSTOM AUTOMATION MACRO",
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Build user-specific scripts that bundle multiple Chanakya OS/Web automation commands together.",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF9CA3AF),
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    OutlinedTextField(
                        value = presetNameInput,
                        onValueChange = { presetNameInput = it },
                        label = { Text("Preset Title (e.g. Cinema Mode)", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Color.White),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00FF66),
                            unfocusedBorderColor = Color(0xFF1F2937),
                            focusedLabelColor = Color(0xFF00FF66)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("preset_name_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = presetCmdInput,
                        onValueChange = { presetCmdInput = it },
                        label = { Text("Trigger Action (Must prefix: Chanakya, ...)", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Color.White),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00FF66),
                            unfocusedBorderColor = Color(0xFF1F2937),
                            focusedLabelColor = Color(0xFF00FF66)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("preset_cmd_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (presetNameInput.isNotBlank() && presetCmdInput.isNotBlank()) {
                            val finalCmd = if (!presetCmdInput.trim().lowercase().startsWith("chanakya")) {
                                "Chanakya, $presetCmdInput"
                            } else {
                                presetCmdInput
                            }
                            viewModel.createPreset(presetNameInput, finalCmd, "custom")
                            presetNameInput = ""
                            presetCmdInput = ""
                            showCreatePresetDialog = false
                        }
                    },
                    modifier = Modifier.testTag("save_preset_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FF66), contentColor = Color.Black)
                ) {
                    Text("SAVE MACRO", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCreatePresetDialog = false }
                ) {
                    Text("CANCEL", color = Color.Gray, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        )
    }
}

// --- SUB SCREEN 1: CONSOLE LOGS & CLI INPUT ---

@Composable
fun ConsoleView(viewModel: ChanakyaViewModel) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val consoleScrollState = rememberScrollState()

    // Keep console scrolled to bottom on new log inserts
    LaunchedEffect(viewModel.terminalOutput) {
        consoleScrollState.animateScrollTo(consoleScrollState.maxValue)
    }

    // Suggestions to try out
    val quickPrompts = listOf(
        "Chanakya, turn off the wifi and crank volume up to 80%",
        "Chanakya, drop brightness to 30% and set volume to 0%",
        "Chanakya, go to wikipedia.org",
        "Chanakya, click English on wikipedia.org",
        "Chanakya, open YouTube app"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp)
    ) {
        // Monospace Terminal Output Panel
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.4f), shape = RoundedCornerShape(24.dp))
                .border(width = 1.dp, color = Color(0x0DFFFFFF), shape = RoundedCornerShape(24.dp))
                .padding(16.dp)
        ) {
            // Mock OS Window Manager Dots Header Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                // Red, amber, green circles
                Box(modifier = Modifier.size(6.dp).background(Color(0xFFEF4444), RoundedCornerShape(3.dp)))
                Spacer(modifier = Modifier.width(6.dp))
                Box(modifier = Modifier.size(6.dp).background(Color(0xFFF59E0B), RoundedCornerShape(3.dp)))
                Spacer(modifier = Modifier.width(6.dp))
                Box(modifier = Modifier.size(6.dp).background(Color(0xFF10B981), RoundedCornerShape(3.dp)))
                
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "CORE TERMINAL",
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        color = Color(0xFF64748B),
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp
                    )
                )
                
                Spacer(modifier = Modifier.weight(1f))
                
                IconButton(
                    onClick = { viewModel.clearLogHistory() },
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("clear_console_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Clear Logs",
                        tint = Color.White.copy(alpha = 0.3f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(consoleScrollState)
                ) {
                    Text(
                        text = viewModel.terminalOutput,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color(0xFF22D3EE),
                            lineHeight = 18.sp
                        )
                    )

                    if (viewModel.isExecuting) {
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                color = Color(0xFF22D3EE),
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "CHIP PROCESSING UNDERWAY...",
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = Color(0xFFF59E0B),
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }
        }

        // Suggested Prompt Drawer Carousel
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "SUGGESTED AUTOMATIONS //",
            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 9.sp, color = Color(0xFF475569), fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp)
        )

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(quickPrompts) { prompt ->
                Card(
                    modifier = Modifier
                        .widthIn(max = 240.dp)
                        .clickable { viewModel.commandInput = prompt },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF161618)),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0x0DFFFFFF))
                ) {
                    Text(
                        text = prompt,
                        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Color(0xFFE2E8F0)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // CLI COMMAND INPUT BAR PANEL (IMMERSIVE ACCENTS)
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF161618), shape = RoundedCornerShape(24.dp))
                .border(width = 1.dp, color = Color(0x1BFFFFFF), shape = RoundedCornerShape(24.dp))
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$",
                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Color(0xFF22D3EE), fontWeight = FontWeight.Bold)
            )

            Spacer(modifier = Modifier.width(8.dp))

            TextField(
                value = viewModel.commandInput,
                onValueChange = { viewModel.commandInput = it },
                placeholder = {
                    Text(
                        text = "Chanakya, click Log In on facebook.com",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = Color(0xFF64748B)
                    )
                },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color.White),
                modifier = Modifier
                    .weight(1f)
                    .testTag("terminal_cli_input"),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    keyboardController?.hide()
                    viewModel.processVoiceCommand(viewModel.commandInput)
                })
            )

            // Voice simulator activator glow button
            IconButton(
                onClick = {
                    viewModel.processVoiceCommand(viewModel.commandInput)
                    keyboardController?.hide()
                },
                enabled = viewModel.commandInput.isNotBlank() && !viewModel.isExecuting,
                modifier = Modifier
                    .size(34.dp)
                    .background(
                        if (viewModel.commandInput.isNotBlank() && !viewModel.isExecuting) Color(0xFF22D3EE) else Color(0x1AFFFFFF),
                        shape = RoundedCornerShape(17.dp)
                    )
                    .testTag("submit_cli_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Execute CLI Action",
                    tint = if (viewModel.commandInput.isNotBlank() && !viewModel.isExecuting) Color.Black else Color.White.copy(alpha = 0.3f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // --- 5. IMMERSIVE PULSE INTERACTION AREA ---
        val footerInfiniteTransition = rememberInfiniteTransition(label = "footer_pulse")
        val footerPulseAlpha by footerInfiniteTransition.animateFloat(
            initialValue = 0.2f,
            targetValue = 0.8f,
            animationSpec = infiniteRepeatable(
                animation = tween(1500, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "footer_pulse_alpha"
        )
        val footerScale by footerInfiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(1500, easing = EaseInOutSine),
                repeatMode = RepeatMode.Reverse
            ),
            label = "footer_scale"
        )

        Spacer(modifier = Modifier.height(16.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                // Pulse Visualizer Rings
                Box(
                    modifier = Modifier.size(100.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Outer Ring 2
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .drawBehind {
                                drawCircle(
                                    color = Color(0xFF22D3EE),
                                    alpha = footerPulseAlpha * 0.15f,
                                    radius = (size.minDimension / 2f) * (footerScale + 0.15f)
                                )
                            }
                    )
                    // Outer Ring 1
                    Box(
                        modifier = Modifier
                            .size(70.dp)
                            .drawBehind {
                                drawCircle(
                                    color = Color(0xFF22D3EE),
                                    alpha = footerPulseAlpha * 0.35f,
                                    radius = (size.minDimension / 2f) * footerScale
                                )
                            }
                    )
                    // Core Button
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .background(
                                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                                    colors = listOf(Color(0xFF22D3EE), Color(0xFF06B6D4))
                                ),
                                shape = RoundedCornerShape(30.dp)
                            )
                            .clickable {
                                // Dynamic interactive behavior - fills CLI input if empty
                                if (viewModel.commandInput.isBlank()) {
                                    viewModel.commandInput = "Chanakya, "
                                } else {
                                    viewModel.processVoiceCommand(viewModel.commandInput)
                                    keyboardController?.hide()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share, // Represents soundwaves
                            contentDescription = "Sound Wave Trigger",
                            tint = Color.Black,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Text(
                    text = "SAY \"CHANAKYA\"",
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF22D3EE).copy(alpha = 0.7f),
                        letterSpacing = 2.sp
                    )
                )
            }
        }
    }
}

// --- SUB SCREEN 2: LIVE WEB AUTOMATION WEBVIEW ---

@Composable
fun WebAutomationSandboxView(viewModel: ChanakyaViewModel) {
    var customUrlInput by remember { mutableStateOf(viewModel.currentWebUrl) }
    var customClickTargetInput by remember { mutableStateOf(viewModel.clickTargetText) }

    LaunchedEffect(viewModel.currentWebUrl) {
        customUrlInput = viewModel.currentWebUrl
    }

    LaunchedEffect(viewModel.clickTargetText) {
        customClickTargetInput = viewModel.clickTargetText
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Interactive control bar
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1117)),
            shape = RoundedCornerShape(0.dp),
            border = BorderStroke(1.dp, Color(0xFF1F2937)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = "SANDBOX CONTROL PLATFORM",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF00E5FF),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customUrlInput,
                        onValueChange = { customUrlInput = it },
                        label = { Text("Destination URL", fontSize = 9.sp, fontFamily = FontFamily.Monospace) },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.White),
                        modifier = Modifier
                            .weight(1.5f)
                            .testTag("sandbox_destination_url"),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00FF66),
                            unfocusedBorderColor = Color(0xFF1F2937)
                        )
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    OutlinedTextField(
                        value = customClickTargetInput,
                        onValueChange = { customClickTargetInput = it },
                        label = { Text("Click Text Node", fontSize = 9.sp, fontFamily = FontFamily.Monospace) },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.White),
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("sandbox_target_click"),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00FF66),
                            unfocusedBorderColor = Color(0xFF1F2937)
                        )
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    // Simulated automation executor inside sandbox panel
                    Button(
                        onClick = {
                            viewModel.currentWebUrl = customUrlInput
                            if (customClickTargetInput.isNotBlank()) {
                                viewModel.jsTriggerPayload = customClickTargetInput
                                viewModel.terminalOutput += "[Sandbox Automation] Triggered JS evaluation for click node \"$customClickTargetInput\"\n"
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FF66), contentColor = Color.Black),
                        shape = RoundedCornerShape(4.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .padding(top = 4.dp)
                            .testTag("sandbox_run_crawler")
                    ) {
                        Text("RUN", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Live WebView frame Sandbox
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            WebSandbox(
                url = viewModel.currentWebUrl,
                jsPayload = viewModel.jsTriggerPayload,
                onConsoleLog = { consoleLog ->
                    viewModel.terminalOutput += "$consoleLog\n"
                },
                onJsFinished = {
                    viewModel.jsTriggerPayload = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// --- SUB SCREEN 3: MACROS & PRESETS ---

@Composable
fun PresetsMacrosView(
    viewModel: ChanakyaViewModel,
    presets: List<AutomationPreset>,
    onCreatePresetClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "MACROS AND SCRIPTS",
                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color(0xFF00FF66), fontWeight = FontWeight.Bold)
            )

            Button(
                onClick = onCreatePresetClick,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D1117), contentColor = Color(0xFF00FF66)),
                border = BorderStroke(1.dp, Color(0xFF00FF66)),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.height(30.dp).testTag("dialog_preset_trigger")
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Add", modifier = Modifier.size(12.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("ADD SCRIPT", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (presets.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No custom scripts generated.\nClick 'ADD SCRIPT' to combine commands.",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(1),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(presets) { preset ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1117)),
                        border = BorderStroke(1.dp, Color(0xFF1F2937)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.executePreset(preset) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Dynamic preset icon design based on characteristics
                                val icon = when (preset.iconName) {
                                    "volume" -> Icons.Default.Notifications
                                    "wifi" -> Icons.Default.Refresh
                                    "brightness" -> Icons.Default.Settings
                                    "globe" -> Icons.Default.Search
                                    else -> Icons.Default.PlayArrow
                                }

                                CircleBadge(icon = icon, color = Color(0xFF00E5FF))

                                Spacer(modifier = Modifier.width(12.dp))

                                Column {
                                    Text(
                                        text = preset.presetName,
                                        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = preset.command,
                                        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Color(0xFF9CA3AF)),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(
                                    onClick = { viewModel.executePreset(preset) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FF66), contentColor = Color.Black),
                                    shape = RoundedCornerShape(4.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(26.dp)
                                ) {
                                    Text("RUN", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }

                                if (!preset.isSystemPreset) {
                                    IconButton(
                                        onClick = { viewModel.deletePreset(preset) },
                                        modifier = Modifier.size(24.dp).padding(start = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete Preset",
                                            tint = Color.Red.copy(alpha = 0.6f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CircleBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .background(color.copy(alpha = 0.15f), shape = RoundedCornerShape(16.dp))
            .border(width = 1.dp, color = color.copy(alpha = 0.4f), shape = RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(16.dp)
        )
    }
}

// --- SUB SCREEN 4: HISTORICAL LOG DATABASE ---

@Composable
fun HistoricalLogsView(viewModel: ChanakyaViewModel, logs: List<AutomationLog>) {
    val formatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Text(
            text = "PERSISTENT AUTOMATION DATABASE",
            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color(0xFF00FF66), fontWeight = FontWeight.Bold)
        )

        Spacer(modifier = Modifier.height(10.dp))

        if (logs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Historical command registries vacant.\nBuild or trigger system actions from the Console panel.",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(logs) { log ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1117)),
                        border = BorderStroke(1.dp, Color(0xFF1F2937)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val logDate = Date(log.timestamp)
                                Text(
                                    text = formatter.format(logDate),
                                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Color(0xFF6B7280))
                                )

                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (log.status == "SUCCESS") Color(0xFF00FF66).copy(alpha = 0.15f) else Color(0xFFEF4444).copy(alpha = 0.15f)
                                    ),
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (log.status == "SUCCESS") Color(0xFF00FF66) else Color(0xFFEF4444)
                                    ),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = log.status,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = TextStyle(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp,
                                            color = if (log.status == "SUCCESS") Color(0xFF00FF66) else Color(0xFFEF4444),
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = "Command: \"${log.command}\"",
                                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = "Parsed Pipeline: ${log.parsedActions}",
                                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Color(0xFFFFB300))
                            )
                        }
                    }
                }
            }
        }
    }
}
