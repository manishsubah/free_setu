package com.manishsubah.freesetu.core.storage

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.DeviceNameStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Entity(tableName = "local_device_name")
internal data class LocalNameRow(val name: String, @PrimaryKey val id: Int = 1)

@Dao
internal interface LocalNameDao {
    @Query("SELECT name FROM local_device_name WHERE id = 1")
    suspend fun read(): String?

    @Upsert
    suspend fun save(row: LocalNameRow)

    @Query("DELETE FROM local_device_name WHERE id = 1")
    suspend fun reset()
}

internal class RoomDeviceName(
    private val io: CoroutineDispatcher,
    private val database: Lazy<AppDatabase>,
) : DeviceNameStore {
    override suspend fun read() = withContext(io) {
        database.value.localName().read()?.let { checkNotNull(DeviceName.edited(it)) }
    }

    override suspend fun write(name: DeviceName?) = withContext(io) {
        val dao = database.value.localName()
        if (name == null) dao.reset() else dao.save(LocalNameRow(name.value))
    }
}
