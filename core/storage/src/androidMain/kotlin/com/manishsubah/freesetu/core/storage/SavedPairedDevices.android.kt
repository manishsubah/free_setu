package com.manishsubah.freesetu.core.storage

import android.content.Context
import androidx.room3.Room
import kotlinx.coroutines.CoroutineDispatcher

private const val DATABASE_NAME = "free-setu.db"

/** Android keeps databases in the app's private folder. Calls [context] on first use. */
fun savedPairedDevices(ioDispatcher: CoroutineDispatcher, context: () -> Context): SavedData =
    RoomPairedDevices(ioDispatcher) {
        setAsideIfDamaged(context().getDatabasePath(DATABASE_NAME))
        Room.databaseBuilder<AppDatabase>(context(), DATABASE_NAME)
    }
