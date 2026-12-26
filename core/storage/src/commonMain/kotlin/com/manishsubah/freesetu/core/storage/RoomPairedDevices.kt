package com.manishsubah.freesetu.core.storage

import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.manishsubah.freesetu.core.domain.DeviceNameStore
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.TransferHistory
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** The repositories share a single database connection pool. */
interface SavedData : PairedDevices {
    val downloadFolder: DownloadFolderStore
    val localName: DeviceNameStore
    val history: TransferHistory
    val unfinished: UnfinishedTransfers
}

internal class RoomPairedDevices(
    private val ioDispatcher: CoroutineDispatcher,
    databaseBuilder: () -> RoomDatabase.Builder<AppDatabase>,
) : SavedData {

    private val database = lazy {
        // The same SQLite version on every device, instead of whatever the system has.
        databaseBuilder().setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(ioDispatcher).build()
    }

    override val downloadFolder = RoomDownloadFolder(ioDispatcher, database)
    override val localName = RoomDeviceName(ioDispatcher, database)
    override val history = RoomHistory(ioDispatcher, database)
    override val unfinished = RoomTransfers(ioDispatcher, database)

    override fun all(): Flow<List<PairedDevice>> = flow {
        emitAll(database.value.pairedDevices().all().map { rows -> rows.map(PairedDeviceRow::toDevice) })
    }.flowOn(ioDispatcher)

    override suspend fun save(device: PairedDevice) = change { save(device.toRow()) }

    override suspend fun remove(key: KeyFingerprint) = change { remove(key.hex) }

    private suspend fun change(block: suspend PairedDeviceDao.() -> Unit): Boolean = withContext(ioDispatcher) {
        try {
            database.value.pairedDevices().block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** The app keeps the database open until it ends. Tests close it to act like a restart. */
    internal fun close() {
        if (database.isInitialized()) database.value.close()
    }
}

private fun PairedDeviceRow.toDevice() = PairedDevice(
    key = KeyFingerprint(key),
    name = name,
    kind = kind,
    address = if (host != null && port != null) PeerAddress(host, port) else null,
)

private fun PairedDevice.toRow() = PairedDeviceRow(
    key = key.hex,
    name = name,
    kind = kind,
    host = address?.host,
    port = address?.port,
)
