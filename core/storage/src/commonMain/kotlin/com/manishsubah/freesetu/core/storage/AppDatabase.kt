package com.manishsubah.freesetu.core.storage

import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Upsert
import com.manishsubah.freesetu.core.domain.DeviceKind
import kotlinx.coroutines.flow.Flow

/** One row of the table. It has no private key: Android Keystore and the laptop's key file hold those. */
@Entity(tableName = "paired_device")
internal data class PairedDeviceRow(
    @PrimaryKey val key: String,
    val name: String,
    val kind: DeviceKind,
    val host: String?,
    val port: Int?,
)

@Dao
internal interface PairedDeviceDao {
    @Query("SELECT * FROM paired_device ORDER BY name COLLATE NOCASE, `key`")
    fun all(): Flow<List<PairedDeviceRow>>

    @Upsert
    suspend fun save(row: PairedDeviceRow)

    @Query("DELETE FROM paired_device WHERE `key` = :key")
    suspend fun remove(key: String)
}

@Database(entities = [PairedDeviceRow::class], version = 1)
@ConstructedBy(AppDatabaseConstructor::class)
internal abstract class AppDatabase : RoomDatabase() {
    abstract fun pairedDevices(): PairedDeviceDao
}

/** Room writes the actual object for each platform. */
@Suppress("KotlinNoActualForExpect")
internal expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
