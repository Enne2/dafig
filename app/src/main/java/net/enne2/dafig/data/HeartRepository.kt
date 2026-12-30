package net.enne2.dafig.data

import java.time.LocalDate
import java.time.ZoneId

class HeartRepository(private val dao: HeartRateDao) {

    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun startOfDay(date: LocalDate = LocalDate.now()): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    /** Stores today's 5-minute series (command 0x35): one sample every 5 minutes from midnight. */
    suspend fun saveSeries(samples: List<Int>, date: LocalDate = LocalDate.now()) {
        val start = startOfDay(date)
        val end = startOfDay(date.plusDays(1))
        dao.deleteSeriesBetween(start, end)
        val entities = ArrayList<HeartRateEntity>(samples.size)
        for ((index, bpm) in samples.withIndex()) {
            if (bpm !in 40..200) continue
            entities.add(
                HeartRateEntity(
                    timestamp = start + index * 5L * 60_000L,
                    bpm = bpm,
                    source = SOURCE_SERIES
                )
            )
        }
        if (entities.isNotEmpty()) dao.insertAll(entities)
    }

    suspend fun saveOnce(timestamp: Long, bpm: Int) {
        if (bpm !in 30..220) return
        dao.insertAll(listOf(HeartRateEntity(timestamp = timestamp, bpm = bpm, source = SOURCE_ONCE)))
    }

    suspend fun saveHistory(records: List<Pair<Long, Int>>) {
        val valid = records.filter { it.second in 30..220 }
        if (valid.isEmpty()) return
        dao.insertAll(valid.map { (ts, bpm) ->
            HeartRateEntity(timestamp = ts, bpm = bpm, source = SOURCE_HISTORY)
        })
    }

    suspend fun todaySeries(date: LocalDate = LocalDate.now()): List<HrPoint> =
        dao.seriesBetween(startOfDay(date), startOfDay(date.plusDays(1)))

    suspend fun recentMeasurements(limit: Int = 30): List<HrPoint> =
        dao.recentMeasurements(limit)

    suspend fun latestOnce(): HrPoint? = dao.latestOnce()

    companion object {
        const val SOURCE_SERIES = "SERIES"
        const val SOURCE_ONCE = "ONCE"
        const val SOURCE_HISTORY = "HISTORY"
    }
}
