package com.manishsubah.freesetu.feature.transfer.receive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.SuccessMessage
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.desktop_received
import com.manishsubah.freesetu.feature.transfer.resources.desktop_received_files
import com.manishsubah.freesetu.feature.transfer.resources.desktop_received_some
import com.manishsubah.freesetu.feature.transfer.resources.file_interrupted
import com.manishsubah.freesetu.feature.transfer.resources.file_saved
import com.manishsubah.freesetu.feature.transfer.resources.nothing_saved
import com.manishsubah.freesetu.feature.transfer.resources.receive_cancelled
import com.manishsubah.freesetu.feature.transfer.resources.receive_cancelled_here
import com.manishsubah.freesetu.feature.transfer.resources.receive_cannot_save
import com.manishsubah.freesetu.feature.transfer.resources.receive_damaged
import com.manishsubah.freesetu.feature.transfer.resources.receive_no_space
import com.manishsubah.freesetu.feature.transfer.resources.receive_unreadable
import com.manishsubah.freesetu.feature.transfer.resources.received
import com.manishsubah.freesetu.feature.transfer.resources.received_files
import com.manishsubah.freesetu.feature.transfer.resources.received_some
import com.manishsubah.freesetu.feature.transfer.resources.files_app_received
import com.manishsubah.freesetu.feature.transfer.resources.files_app_received_files
import com.manishsubah.freesetu.feature.transfer.resources.files_app_received_some
import com.manishsubah.freesetu.feature.transfer.ui.FileList
import com.manishsubah.freesetu.feature.transfer.ui.FileRow
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** iOS exposes completed downloads through Files. */
val LocalReceiveInFilesApp = staticCompositionLocalOf { false }

@Composable
internal fun ReceiveResult(files: List<ReceivedFile>) {
    val desktop = koinInject<DeviceKind>() == DeviceKind.Laptop
    val filesApp = LocalReceiveInFilesApp.current
    val savedCount = files.count { it.failure == null }
    when (savedCount) {
        0 -> ErrorMessage(stringResource(Res.string.nothing_saved))
        files.size -> {
            val onlyName = files.singleOrNull()?.name
            SuccessMessage(
                if (onlyName != null) {
                    stringResource(
                        when {
                            filesApp -> Res.string.files_app_received
                            desktop -> Res.string.desktop_received
                            else -> Res.string.received
                        }, onlyName,
                    )
                } else {
                    pluralStringResource(
                        when {
                            filesApp -> Res.plurals.files_app_received_files
                            desktop -> Res.plurals.desktop_received_files
                            else -> Res.plurals.received_files
                        }, savedCount, savedCount,
                    )
                },
            )
            if (onlyName != null) return
        }
        else -> ErrorMessage(stringResource(
            when {
                filesApp -> Res.string.files_app_received_some
                desktop -> Res.string.desktop_received_some
                else -> Res.string.received_some
            }, savedCount, files.size,
        ))
    }
    Panel {
        FileList(files) { file ->
            FileRow(
                name = file.name,
                detail = stringResource(
                    when (file.failure) {
                        null -> Res.string.file_saved
                        ReceiveFailure.Interrupted -> Res.string.file_interrupted
                        ReceiveFailure.CancelledBySender -> Res.string.receive_cancelled
                        ReceiveFailure.CancelledByReceiver -> Res.string.receive_cancelled_here
                        ReceiveFailure.Damaged -> Res.string.receive_damaged
                        ReceiveFailure.NotEnoughSpace -> Res.string.receive_no_space
                        ReceiveFailure.CannotSave -> Res.string.receive_cannot_save
                        ReceiveFailure.Unreadable -> Res.string.receive_unreadable
                    },
                ),
                isProblem = file.failure != null,
            )
        }
    }
}
