package com.recall.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.recall.app.scheduler.Ladder

@Database(
    entities = [
        SystemEntity::class,
        TopicEntity::class,
        ReviewEntity::class,
        DailyStatEntity::class,
        SettingEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun systemDao(): SystemDao
    abstract fun topicDao(): TopicDao
    abstract fun reviewDao(): ReviewDao
    abstract fun dailyStatDao(): DailyStatDao
    abstract fun settingDao(): SettingDao

    companion object {
        private const val NAME = "recall.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }

        // Version 1 has no migrations. Destructive fallback is deliberately not enabled.
        private fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addCallback(SeedCallback)
                .build()

        private object SeedCallback : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                seed(db, "schema_version", "1")
                seed(db, "ladder_days", Ladder.intervals.joinToString(","))
            }

            private fun seed(db: SupportSQLiteDatabase, key: String, value: String) {
                db.execSQL(
                    "INSERT OR IGNORE INTO settings (`key`, value) VALUES (?, ?)",
                    arrayOf<Any>(key, value)
                )
            }
        }
    }
}
