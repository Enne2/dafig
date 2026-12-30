package net.enne2.dafig.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "alarm")
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hour: Int,
    val minute: Int,
    val repeatMask: Int,
    val enabled: Boolean
)

@Entity(tableName = "contact")
data class ContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val number: String
)

@Dao
interface SettingsDao {
    @Query("SELECT * FROM alarm ORDER BY hour, minute")
    suspend fun alarms(): List<AlarmEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAlarm(alarm: AlarmEntity): Long

    @Query("DELETE FROM alarm WHERE id = :id")
    suspend fun deleteAlarm(id: Long)

    @Query("DELETE FROM alarm")
    suspend fun clearAlarms()

    @Query("SELECT * FROM contact ORDER BY id")
    suspend fun contacts(): List<ContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveContact(contact: ContactEntity): Long

    @Query("DELETE FROM contact WHERE id = :id")
    suspend fun deleteContact(id: Long)

    @Query("DELETE FROM contact")
    suspend fun clearContacts()
}
