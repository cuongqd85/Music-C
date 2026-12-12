package com.cloudpulse.music.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [
    CloudAccountEntity::class,
    SavedSourceEntity::class,
    TrackEntity::class,
    PlaylistEntity::class,
    PlaylistTrackEntity::class,
    EqPresetEntity::class,
    TrackLyricsEntity::class
  ],
  version = 4,
  exportSchema = false
)
abstract class CloudPulseDatabase : RoomDatabase() {
  abstract fun cloudAccountDao(): CloudAccountDao
  abstract fun savedSourceDao(): SavedSourceDao
  abstract fun trackDao(): TrackDao
  abstract fun playlistDao(): PlaylistDao
  abstract fun playlistTrackDao(): PlaylistTrackDao
  abstract fun eqPresetDao(): EqPresetDao
  abstract fun trackLyricsDao(): TrackLyricsDao

  companion object {
    const val DB_NAME = "cloudpulse_music.db"

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `track_lyrics` (
            `track_id` TEXT NOT NULL,
            `synced_lrc` TEXT,
            `plain_lyrics` TEXT,
            `source` TEXT NOT NULL,
            `updated_at` INTEGER NOT NULL,
            PRIMARY KEY(`track_id`)
          )
          """.trimIndent()
        )
      }
    }

    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `track_lyrics` ADD COLUMN `sync_state` TEXT NOT NULL DEFAULT 'DIRTY'")
        db.execSQL("ALTER TABLE `track_lyrics` ADD COLUMN `deleted_at` INTEGER")
      }
    }

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
      override fun migrate(db: SupportSQLiteDatabase) {
        // CUE Sheet virtual track boundaries + track number for composite uniqueness
        db.execSQL("ALTER TABLE `tracks` ADD COLUMN `cue_start_ms` INTEGER")
        db.execSQL("ALTER TABLE `tracks` ADD COLUMN `cue_end_ms` INTEGER")
        db.execSQL("ALTER TABLE `tracks` ADD COLUMN `cue_track_number` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("DROP INDEX IF EXISTS `index_tracks_provider_remote_file_id`")
        db.execSQL(
          "CREATE UNIQUE INDEX IF NOT EXISTS `index_tracks_provider_remote_file_id_cue_track_number` " +
            "ON `tracks` (`provider`, `remote_file_id`, `cue_track_number`)"
        )
        // Parametric EQ (AutoEq) filter bands JSON on eq_presets
        db.execSQL("ALTER TABLE `eq_presets` ADD COLUMN `peq_bands_json` TEXT")
      }
    }

    fun create(context: Context): CloudPulseDatabase =
      Room.databaseBuilder(
        context.applicationContext,
        CloudPulseDatabase::class.java,
        DB_NAME
      )
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        .build()
  }
}
