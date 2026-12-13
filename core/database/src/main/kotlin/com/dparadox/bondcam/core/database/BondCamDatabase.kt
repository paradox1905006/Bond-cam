package com.dparadox.bondcam.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local source of truth (spec rule 6). Every schema change adds a real migration plus a test.
 * Version 2 adds cameras.secure (RTSPS cameras).
 */
@Database(
    entities = [
        EventEntity::class,
        CameraEntity::class,
        RecordingFileEntity::class,
        TransferJobEntity::class,
        TopicMappingEntity::class,
        DownloadJobEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class BondCamDatabase : RoomDatabase() {
    abstract fun eventDao(): EventDao
    abstract fun cameraDao(): CameraDao
    abstract fun recordingDao(): RecordingDao
    abstract fun transferDao(): TransferDao
    abstract fun topicDao(): TopicDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        const val NAME = "bondcam.db"
    }
}

/**
 * Deliberately no fallbackToDestructiveMigration(): data safety outranks convenience.
 * A missing migration must fail loudly in tests, never wipe a user's recording index.
 */
fun createBondCamDatabase(context: Context): BondCamDatabase =
    Room.databaseBuilder(context.applicationContext, BondCamDatabase::class.java, BondCamDatabase.NAME)
        .addMigrations(MIGRATION_1_2)
        .build()

/** Existing cameras keep working unchanged: secure = 0 means plain rtsp://. */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE cameras ADD COLUMN secure INTEGER NOT NULL DEFAULT 0")
    }
}
