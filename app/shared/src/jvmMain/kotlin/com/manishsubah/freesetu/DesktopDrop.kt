package com.manishsubah.freesetu

import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Snapshot the native payload before the drag session ends. No file I/O on the event thread. */
internal fun dropPaths(payload: Any?): List<Path>? {
    if (payload !is List<*> || payload.size !in 1..MAX_FILES_PER_TRANSFER) return null
    return try {
        payload.map { item ->
            val path = (item as? File)?.toPath() ?: return null
            if (!path.isAbsolute || path.root.toString().startsWith("\\\\")) return null
            path
        }.distinct()
    } catch (_: InvalidPathException) {
        null
    }
}

/** Resolve parent aliases before checking the private directory. Never silently send a subset. */
internal fun validateDrop(paths: List<Path>, privateDir: Path): List<Path>? {
    return try {
        val protected = privateDir.toRealPath()
        paths.map { path ->
            val name = path.fileName ?: return null
            if (name.toString().any { SafeFileName.isMisleading(it) }) return null
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return null
            val resolved = path.toRealPath()
            if (resolved.startsWith(protected) || !Files.isReadable(resolved)) return null
            resolved
        }.distinct()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}
