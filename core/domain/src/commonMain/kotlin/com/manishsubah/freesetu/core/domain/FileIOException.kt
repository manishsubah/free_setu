package com.manishsubah.freesetu.core.domain

/** File or connection I/O failed. */
expect open class FileIOException : Exception {
    constructor(message: String?)
    constructor(cause: Throwable?)
}
