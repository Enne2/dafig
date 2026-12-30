package net.enne2.dafig.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One sleep phase segment (0 sober, 1 light, 2 restful, 3 rem), minutes since midnight. */
@Entity(
    tableName = "sleep_segment",
    indices = [Index(value = ["dayEpoch", "startMin", "state"], unique = true)]
)
data class SleepSegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayEpoch: Long,
    val startMin: Int,
    val endMin: Int,
    val state: Int,
    val durationMin: Int,
    val source: String
)

data class SleepSegment(
    val state: Int,
    val startMin: Int,
    val endMin: Int,
    val durationMin: Int
)

data class SleepDay(
    val date: LocalDate,
    val segments: List<SleepSegment>
) {
    val startMin: Int get() = segments.minOfOrNull { it.startMin } ?: 0
    val endMin: Int get() = segments.maxOfOrNull { it.endMin } ?: 0
    val totalMin: Int get() = segments.sumOf { it.durationMin }
    val lightMin: Int get() = segments.filter { it.state == 1 }.sumOf { it.durationMin }
    val deepMin: Int get() = segments.filter { it.state == 2 }.sumOf { it.durationMin }
    val remMin: Int get() = segments.filter { it.state == 3 }.sumOf { it.durationMin }
    val awakeMin: Int get() = segments.filter { it.state == 0 }.sumOf { it.durationMin }
}

@Dao
interface SleepDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<SleepSegmentEntity>)

    @Query("DELETE FROM sleep_segment WHERE dayEpoch = :dayEpoch")
    suspend fun deleteDay(dayEpoch: Long)

    @Query("SELECT * FROM sleep_segment WHERE dayEpoch >= :fromEpoch ORDER BY dayEpoch DESC, startMin ASC")
    suspend fun fromEpoch(fromEpoch: Long): List<SleepSegmentEntity>
}

class SleepRepository(private val dao: SleepDao) {

    suspend fun saveDay(date: LocalDate, segments: List<SleepSegment>) {
        val epoch = date.toEpochDay()
        dao.deleteDay(epoch)
        if (segments.isEmpty()) return
        dao.insertAll(segments.map {
            SleepSegmentEntity(
                dayEpoch = epoch,
                startMin = it.startMin,
                endMin = it.endMin,
                state = it.state,
                durationMin = it.durationMin,
                source = "DAY"
            )
        })
    }

    suspend fun recentDays(count: Int = 7): List<SleepDay> {
        val from = LocalDate.now().minusDays(count.toLong()).toEpochDay()
        val rows = dao.fromEpoch(from)
        val grouped = rows.groupBy { it.dayEpoch }
        return grouped.entries
            .sortedByDescending { it.key }
            .map { (epoch, list) ->
                SleepDay(
                    date = LocalDate.ofEpochDay(epoch),
                    segments = list.map { SleepSegment(it.state, it.startMin, it.endMin, it.durationMin) }
                )
            }
    }

    companion object {
        /**
         * Mirrors Y4/P.a(byte[], boolean): records of 3 bytes [state, hour, minute] mark the start
         * of a phase that lasts until the next record; times before the previous one mean next day.
         */
        fun parseRecords(data: ByteArray): List<SleepSegment> {
            if (data.isEmpty() || data.size % 3 != 0) return emptyList()
            val out = ArrayList<SleepSegment>()
            var prevState = -1
            var prevHour = 0
            var prevMin = 0
            var i = 0
            while (i + 2 < data.size) {
                val state = data[i].toInt() and 0xFF
                val hour = (data[i + 1].toInt() and 0xFF) % 24
                val minute = data[i + 2].toInt() and 0xFF
                val duration = durationMinutes(prevHour, prevMin, hour, minute)
                if (duration >= 0) {
                    if (prevState >= 0) {
                        val start = prevHour * 60 + prevMin
                        out.add(SleepSegment(prevState, start, start + duration, duration))
                    }
                    prevState = state
                    prevHour = hour
                    prevMin = minute
                }
                i += 3
            }
            return out
        }

        private fun durationMinutes(startHour: Int, startMin: Int, endHour: Int, endMin: Int): Int {
            var h = endHour
            if (startHour > h) h += 24
            return ((h - startHour) * 60 + endMin) - startMin
        }

        /** Date a sleep record belongs to, same rule as Da Fit: -dayIndex (+1 after 20:00). */
        fun sleepDateForDayIndex(dayIndex: Int, nowMillis: Long = System.currentTimeMillis()): LocalDate {
            val zone = ZoneId.systemDefault()
            val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
            val shift = -dayIndex + if (now.hour >= 20) 1 else 0
            return now.toLocalDate().plusDays(shift.toLong())
        }
    }
}
