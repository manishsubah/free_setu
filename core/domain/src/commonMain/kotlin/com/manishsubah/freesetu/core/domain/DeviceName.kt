package com.manishsubah.freesetu.core.domain

import kotlin.jvm.JvmInline

/** A name to show to the user, cleaned so it cannot trick them. It proves nothing about who the device is. */
@JvmInline
value class DeviceName private constructor(val value: String) {

    override fun toString() = value

    companion object {
        /** A long name could push the rest of a question off the screen. */
        const val MAX_LENGTH = 40

        /** An invisible character that joins emoji, so it is needed. */
        private const val EMOJI_JOINER = '\u200D'

        /** Local edits must be valid as entered. Only ordinary spacing is normalized. */
        fun edited(input: String): DeviceName? {
            if (input.length > MAX_LENGTH || input.any {
                    it.isISOControl() || isInvisible(it) || it == '\u2028' || it == '\u2029'
                }) return null
            if (input.encodeToByteArray().decodeToString() != input) return null
            return from(input)
        }

        /** Returns null when nothing readable is left. */
        fun from(untrusted: String): DeviceName? {
            val oneLine = untrusted
                .map { if (it.isWhitespace() || it.isISOControl()) ' ' else it }
                .filterNot(::isInvisible)
                .joinToString("")
                .split(' ').filter { it.isNotEmpty() }.joinToString(" ")
            return limitLength(oneLine).takeIf { name -> name.any { it != EMOJI_JOINER } }?.let(::DeviceName)
        }

        /** Some of these change the direction of the text, which can make a name look like another one. */
        private fun isInvisible(char: Char) = char.category == CharCategory.FORMAT && char != EMOJI_JOINER

        private fun limitLength(name: String): String {
            if (name.length <= MAX_LENGTH) return name
            // Do not cut an emoji in half.
            val end = if (name[MAX_LENGTH - 1].isHighSurrogate()) MAX_LENGTH - 1 else MAX_LENGTH
            return name.substring(0, end).trimEnd()
        }
    }
}
