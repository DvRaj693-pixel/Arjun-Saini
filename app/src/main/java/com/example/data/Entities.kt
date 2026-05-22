package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "automation_logs")
data class AutomationLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val command: String,
    val timestamp: Long = System.currentTimeMillis(),
    val parsedActions: String, // JSON serialization of executing commands
    val consoleLogOutput: String, // Log history of execution
    val status: String // SUCCESS, FAILED, RUNNING, CANCELLED
)

@Entity(tableName = "automation_presets")
data class AutomationPreset(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val presetName: String,
    val command: String,
    val iconName: String, // e.g. "wifi", "volume", "routine", "globe"
    val isSystemPreset: Boolean = false
)
