package com.example.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ChanakyaDao {
    // --- Automation Logs ---
    @Query("SELECT * FROM automation_logs ORDER BY timestamp DESC")
    fun getAllLogs(): Flow<List<AutomationLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: AutomationLog): Long

    @Update
    suspend fun updateLog(log: AutomationLog)

    @Query("DELETE FROM automation_logs")
    suspend fun clearAllLogs()

    // --- Presets ---
    @Query("SELECT * FROM automation_presets")
    fun getAllPresets(): Flow<List<AutomationPreset>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreset(preset: AutomationPreset): Long

    @Delete
    suspend fun deletePreset(preset: AutomationPreset)

    @Query("SELECT COUNT(*) FROM automation_presets")
    suspend fun getPresetsCount(): Int
}
