package com.manishsubah.freesetu.core.protocol

/**
 * The other device broke the rules of the protocol, so the connection must be closed.
 *
 * The message never contains received data, because it may end up in a log.
 */
class ProtocolException(message: String) : Exception(message)
