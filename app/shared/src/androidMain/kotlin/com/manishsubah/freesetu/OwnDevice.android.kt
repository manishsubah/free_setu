package com.manishsubah.freesetu

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.OwnDevice

/** The name the user gave this phone in Settings, or else its model. */
internal fun ownDevice(context: Context): OwnDevice {
    val chosenName = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
    val name = listOfNotNull(chosenName, Build.MODEL, "Phone").firstNotNullOf(DeviceName::from)
    return OwnDevice(name, DeviceKind.Phone)
}
