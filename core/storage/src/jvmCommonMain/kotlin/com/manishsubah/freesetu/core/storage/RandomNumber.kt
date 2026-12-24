package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.SafeFileName

private val RANDOM_NUMBERS = 100_000..999_999

/** For a name that is used so often that counting up takes too long. */
internal fun SafeFileName.withRandomNumber() = numbered(RANDOM_NUMBERS.random())
