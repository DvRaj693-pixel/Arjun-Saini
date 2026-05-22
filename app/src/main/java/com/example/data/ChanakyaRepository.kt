package com.example.data

import kotlinx.coroutines.flow.Flow

class ChanakyaRepository(private val dao: ChanakyaDao) {
    val allLogs: Flow<List<AutomationLog>> = dao.getAllLogs()
    val allPresets: Flow<List<AutomationPreset>> = dao.getAllPresets()

    suspend fun insertLog(log: AutomationLog): Long {
        return dao.insertLog(log)
    }

    suspend fun updateLog(log: AutomationLog) {
        dao.updateLog(log)
    }

    suspend fun clearLogs() {
        dao.clearAllLogs()
    }

    suspend fun insertPreset(preset: AutomationPreset): Long {
        return dao.insertPreset(preset)
    }

    suspend fun deletePreset(preset: AutomationPreset) {
        dao.deletePreset(preset)
    }

    suspend fun getPresetsCount(): Int {
        return dao.getPresetsCount()
    }
}
