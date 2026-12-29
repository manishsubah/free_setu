@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.FileIOException
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.OpenFile
import platform.Foundation.NSData
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSURL
import platform.Foundation.NSURLBookmarkResolutionWithoutImplicitStartAccessing
import platform.Foundation.NSURLBookmarkResolutionWithoutUI
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.create

/** An original explicitly chosen with the Files picker. Room saves its bookmark only for an accepted send. */
class IosPickedFile private constructor(
    private val url: NSURL,
    savedReference: String?,
) : FileSource {
    constructor(url: NSURL) : this(url, null)

    private val bookmark: String? by lazy {
        savedReference ?: url.withFileAccess {
            // The Files picker grants the implicit security scope on iOS.
            url.bookmarkDataWithOptions(0u, null, null, null)
                ?.base64EncodedStringWithOptions(0u)
                ?.takeIf { it.length <= MAX_BOOKMARK_LENGTH }
                ?.let { BOOKMARK_PREFIX + it }
        }
    }

    override fun reference(): String? = bookmark

    override fun open(): OpenFile {
        val scoped = url.startAccessingSecurityScopedResource()
        try {
            // A provider can materialize a remote file or update its path while it coordinates the read.
            var opened: OpenFile? = null
            val coordinator = NSFileCoordinator(filePresenter = null)
            coordinator.coordinateReadingItemAtURL(url, 0u, null) { coordinated ->
                val path = coordinated?.path
                val name = url.lastPathComponent
                if (path != null && name != null) {
                    // Kotlin exceptions must not unwind through the Objective-C callback.
                    opened = try {
                        openIosFile(path, name)
                    } catch (_: FileIOException) {
                        null
                    }
                }
            }
            val file = opened ?: throw FileIOException("Could not open the selected file")
            return if (!scoped) file else object : OpenFile by file {
                override fun close() {
                    try {
                        file.close()
                    } finally {
                        url.stopAccessingSecurityScopedResource()
                    }
                }
            }
        } catch (failure: Throwable) {
            if (scoped) url.stopAccessingSecurityScopedResource()
            throw failure
        }
    }

    companion object {
        private const val BOOKMARK_PREFIX = "ios-bookmark:"
        private const val MAX_BOOKMARK_LENGTH = 65_536

        /** Resolves only bookmarks previously produced by this sender. */
        fun restore(reference: String): IosPickedFile? {
            if (!reference.startsWith(BOOKMARK_PREFIX)) return null
            val encoded = reference.substring(BOOKMARK_PREFIX.length)
            if (encoded.isEmpty() || encoded.length > MAX_BOOKMARK_LENGTH) return null
            val bookmark = NSData.create(base64EncodedString = encoded, options = 0u) ?: return null
            val url = NSURL.URLByResolvingBookmarkData(
                bookmark,
                NSURLBookmarkResolutionWithoutUI or NSURLBookmarkResolutionWithoutImplicitStartAccessing,
                null,
                null,
                null,
            ) ?: return null
            return IosPickedFile(url, reference)
        }
    }
}

private inline fun <T> NSURL.withFileAccess(block: () -> T): T {
    val scoped = startAccessingSecurityScopedResource()
    try {
        return block()
    } finally {
        if (scoped) stopAccessingSecurityScopedResource()
    }
}
