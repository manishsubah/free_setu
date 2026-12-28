package com.manishsubah.freesetu.core.storage

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Entity(tableName = "download_folder")
internal data class DownloadFolderRow(val path: String, @PrimaryKey val id: Int = 1) {
    override fun toString() = "DownloadFolderRow(id=$id)"
}

@Dao
internal interface DownloadFolderDao {
    @Query("SELECT path FROM download_folder WHERE id = 1")
    suspend fun read(): String?

    @Upsert
    suspend fun save(row: DownloadFolderRow)

    @Query("DELETE FROM download_folder WHERE id = 1")
    suspend fun reset()
}

interface DownloadFolderStore {
    suspend fun read(): String?
    suspend fun write(path: String?)
}

internal class RoomDownloadFolder(
    private val io: CoroutineDispatcher,
    private val database: Lazy<AppDatabase>,
) : DownloadFolderStore {
    override suspend fun read() = withContext(io) { database.value.downloadFolder().read() }

    override suspend fun write(path: String?) = withContext(io) {
        val dao = database.value.downloadFolder()
        if (path == null) dao.reset() else dao.save(DownloadFolderRow(path))
    }
}
