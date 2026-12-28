package com.manishsubah.freesetu.core.storage

import androidx.room3.AutoMigration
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
) {
    override fun toString() = "PairedDeviceRow(kind=$kind)"
}

@Dao
internal interface PairedDeviceDao {
    @Query("SELECT * FROM paired_device ORDER BY name COLLATE NOCASE, `key`")
    fun all(): Flow<List<PairedDeviceRow>>

    @Upsert
    suspend fun save(row: PairedDeviceRow)

    @Query("DELETE FROM paired_device WHERE `key` = :key")
    suspend fun remove(key: String)
}

@Database(
    entities = [PairedDeviceRow::class, TransferRow::class, HistoryRow::class, LocalNameRow::class, DownloadFolderRow::class],
    version = 6,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
    ],
)
@ConstructedBy(AppDatabaseConstructor::class)
internal abstract class AppDatabase : RoomDatabase() {
    abstract fun downloadFolder(): DownloadFolderDao
    abstract fun localName(): LocalNameDao
    abstract fun history(): HistoryDao
    abstract fun unfinished(): TransferDao
    abstract fun pairedDevices(): PairedDeviceDao
}

/** Room writes the actual object for each platform. */
@Suppress("KotlinNoActualForExpect")
internal expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
