package com.manishsubah.freesetu.core.storage

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.UserDefinedFileAttributeView
import java.util.concurrent.TimeUnit

private const val SECONDS_TO_MARK = 5L

/**
 * Tells the system that a file came from somewhere else, like a browser does. The system can then warn the user
 * before it opens an app or a script.
 *
 * The mark never says which device sent the file.
 */
internal fun interface DownloadMark {
    /** Throws an [IOException] when the file cannot be marked. Some USB drives do not support it. */
    fun addTo(file: Path)
}

internal fun systemDownloadMark(system: String = System.getProperty("os.name")): DownloadMark = when {
    system.startsWith("Mac") -> MacDownloadMark
    system.startsWith("Windows") -> WindowsDownloadMark
    // Linux has no mark that its file managers check.
    else -> DownloadMark {}
}

/** Java puts "user." before the name of every attribute, and macOS would not recognize that. So Apple's tool writes it. */
private object MacDownloadMark : DownloadMark {
    override fun addTo(file: Path) {
        val time = (System.currentTimeMillis() / 1000).toString(radix = 16)
        val process = ProcessBuilder(
            // -s: never follows a link to another file.
            "/usr/bin/xattr", "-w", "-s", "com.apple.quarantine", "0081;$time;Free Setu;", file.toAbsolutePath().toString(),
        )
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        try {
            if (!process.waitFor(SECONDS_TO_MARK, TimeUnit.SECONDS)) throw IOException("Marking the file took too long")
            if (process.exitValue() != 0) throw IOException("The file could not be marked")
        } finally {
            process.destroyForcibly()
        }
    }
}

/** Windows keeps the mark in a hidden second part of the file. Zone 3 is the internet. */
internal object WindowsDownloadMark : DownloadMark {
    const val NAME = "Zone.Identifier"
    const val TEXT = "[ZoneTransfer]\r\nZoneId=3\r\n"

    override fun addTo(file: Path) {
        val attributes = Files.getFileAttributeView(file, UserDefinedFileAttributeView::class.java, NOFOLLOW_LINKS)
            ?: throw IOException("This disk does not support marks")
        attributes.write(NAME, ByteBuffer.wrap(TEXT.encodeToByteArray()))
    }
}
