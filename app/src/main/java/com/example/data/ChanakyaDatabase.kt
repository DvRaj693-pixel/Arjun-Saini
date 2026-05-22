package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [AutomationLog::class, AutomationPreset::class], version = 1, exportSchema = false)
abstract class ChanakyaDatabase : RoomDatabase() {
    abstract fun chanakyaDao(): ChanakyaDao

    companion object {
        @Volatile
        private var INSTANCE: ChanakyaDatabase? = null

        fun getDatabase(context: Context): ChanakyaDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    ChanakyaDatabase::class.java,
                    "chanakya_database"
                )
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
