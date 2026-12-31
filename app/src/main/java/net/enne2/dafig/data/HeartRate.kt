package net.enne2.dafig.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * One heart-rate reading. Sources:
 *  - SERIES: today's 5-minute series from command 0x35 (start of day + index * 5 min)
 *  - ONCE: single measurement from command 0x6D (or 2A37 notification)
 *  - HISTORY: timestamped records from command 0xAB
 */
@Entity(
    tableName = "heart_rate",
    indices = [Index(value = ["timestamp", "source"], unique = true)]
)
data class HeartRateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val bpm: Int,
    val source: String
)

data class HrPoint(val timestamp: Long, val bpm: Int, val source: String)

@Dao
interface HeartRateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<HeartRateEntity>)

    @Query("SELECT timestamp, bpm, source FROM heart_rate WHERE source = 'SERIES' AND timestamp >= :from AND timestamp < :to ORDER BY timestamp ASC")
    suspend fun seriesBetween(from: Long, to: Long): List<HrPoint>

    @Query("SELECT timestamp, bpm, source FROM heart_rate WHERE source IN ('ONCE','HISTORY','SERIES') ORDER BY timestamp DESC LIMIT :limit")
    suspend fun recentMeasurements(limit: Int): List<HrPoint>

    @Query("SELECT timestamp, bpm, source FROM heart_rate WHERE source = 'ONCE' ORDER BY timestamp DESC LIMIT 1")
    suspend fun latestOnce(): HrPoint?

    @Query("DELETE FROM heart_rate WHERE source = 'SERIES' AND timestamp >= :from AND timestamp < :to")
    suspend fun deleteSeriesBetween(from: Long, to: Long)

    @Query("DELETE FROM heart_rate WHERE source = 'HISTORY'")
    suspend fun deleteHistory()
}

@Database(
    entities = [HeartRateEntity::class, SleepSegmentEntity::class, AlarmEntity::class, ContactEntity::class],
    version = 3,
    exportSchema = true
)
abstract class DaFigDatabase : RoomDatabase() {
    abstract fun heartRateDao(): HeartRateDao
    abstract fun sleepDao(): SleepDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        @Volatile
        private var instance: DaFigDatabase? = null

        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `alarm` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`hour` INTEGER NOT NULL, " +
                        "`minute` INTEGER NOT NULL, " +
                        "`repeatMask` INTEGER NOT NULL, " +
                        "`enabled` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `contact` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`number` TEXT NOT NULL)"
                )
            }
        }

        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sleep_segment` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`dayEpoch` INTEGER NOT NULL, " +
                        "`startMin` INTEGER NOT NULL, " +
                        "`endMin` INTEGER NOT NULL, " +
                        "`state` INTEGER NOT NULL, " +
                        "`durationMin` INTEGER NOT NULL, " +
                        "`source` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_sleep_segment_dayEpoch_startMin_state` " +
                        "ON `sleep_segment` (`dayEpoch`, `startMin`, `state`)"
                )
            }
        }

        fun get(context: Context): DaFigDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DaFigDatabase::class.java,
                    "dafig.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
            }
    }
}
