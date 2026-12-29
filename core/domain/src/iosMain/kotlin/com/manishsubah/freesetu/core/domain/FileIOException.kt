package com.manishsubah.freesetu.core.domain

actual open class FileIOException : Exception {
    actual constructor(message: String?) : super(message)
    actual constructor(cause: Throwable?) : super(cause)
}
