package com.manishsubah.freesetu.core.domain

import kotlin.jvm.JvmInline

/** A file name from another device, cleaned so it can only ever name one visible file inside one folder. */
@JvmInline
value class SafeFileName private constructor(val value: String) {

    /** "photo.jpg" becomes "photo (2).jpg". */
    fun numbered(number: Int): SafeFileName {
        val (base, extension) = splitExtension(value)
        return SafeFileName("$base ($number)$extension")
    }

    override fun toString() = value

    companion object {
        private const val REPLACEMENT = '_'
        private const val FALLBACK = "file"

        /** Most systems allow 255 bytes. The rest is room for a number. */
        private const val MAX_BYTES = 200
        private const val MAX_EXTENSION_LENGTH = 16

        private const val FORBIDDEN = "/\\:*?\"<>|"

        /** Invisible characters that can make "gpj.exe" look like "exe.jpg", or break a line. */
        private val MISLEADING =
            listOf('\u061C'..'\u061C', '\u200E'..'\u200F', '\u2028'..'\u202E', '\u2066'..'\u2069', '\uFEFF'..'\uFEFF')

        /** Windows treats these as devices, whatever the extension. */
        private val RESERVED_ON_WINDOWS =
            setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

        fun from(untrusted: String): SafeFileName {
            val cleaned = untrusted
                .map { if (isAllowed(it)) it else REPLACEMENT }
                .joinToString("")
                .trim(::isDotOrSpace)
            val limited = limitLength(cleaned).ifEmpty { FALLBACK }
            val device = limited.substringBefore('.').trimEnd().uppercase()
            return SafeFileName(if (device in RESERVED_ON_WINDOWS) "$REPLACEMENT$limited" else limited)
        }

        fun isMisleading(char: Char) = char.isISOControl() || MISLEADING.any { char in it }

        private fun isAllowed(char: Char) = char !in FORBIDDEN && !isMisleading(char)

        private fun isDotOrSpace(char: Char) = char == '.' || char.isWhitespace()

        private fun limitLength(name: String): String {
            if (name.encodeToByteArray().size <= MAX_BYTES) return name
            val (base, extension) = splitExtension(name)
            val bytesForBase = MAX_BYTES - extension.encodeToByteArray().size
            var end = minOf(base.length, bytesForBase)
            while (base.substring(0, end).encodeToByteArray().size > bytesForBase) end--
            // Do not cut an emoji in half.
            if (end > 0 && base[end - 1].isHighSurrogate()) end--
            return base.substring(0, end).trimEnd(::isDotOrSpace) + extension
        }

        /** The extension keeps its dot, so both parts together are the whole name. */
        private fun splitExtension(name: String): Pair<String, String> {
            val dot = name.lastIndexOf('.')
            val hasExtension = dot > 0 && name.length - dot - 1 in 1..MAX_EXTENSION_LENGTH
            return if (hasExtension) name.substring(0, dot) to name.substring(dot) else name to ""
        }
    }
}
