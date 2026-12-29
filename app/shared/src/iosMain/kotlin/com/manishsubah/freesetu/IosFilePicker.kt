@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.manishsubah.freesetu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.storage.IosPickedFile
import com.manishsubah.freesetu.feature.transfer.FilePicker
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject

internal class IosFilePicker : FilePicker {
    @Composable
    override fun rememberLauncher(onPicked: (List<FileSource>) -> Unit): () -> Unit {
        val controller = LocalUIViewController.current
        val callback = rememberUpdatedState(onPicked)
        val delegate = remember {
            object : NSObject(), UIDocumentPickerDelegateProtocol {
                override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                    val files = didPickDocumentsAtURLs.filterIsInstance<NSURL>().map(::IosPickedFile)
                    if (files.isNotEmpty()) callback.value(files)
                }
            }
        }
        return remember(controller, delegate) {
            {
                if (controller.presentedViewController == null) {
                    val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = false)
                    picker.allowsMultipleSelection = true
                    picker.delegate = delegate
                    controller.presentViewController(picker, animated = true, completion = null)
                }
            }
        }
    }
}
