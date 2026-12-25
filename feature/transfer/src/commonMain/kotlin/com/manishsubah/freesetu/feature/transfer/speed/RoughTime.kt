package com.manishsubah.freesetu.feature.transfer.speed

import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val SECONDS_STEP = 5

/** An estimate changes all the time, so an exact number would only look nervous. */
internal sealed interface RoughTime {
    data object FewSeconds : RoughTime
    data class Seconds(val count: Int) : RoughTime
    data class Minutes(val count: Int) : RoughTime
    data class Hours(val count: Int) : RoughTime
    data object OverADay : RoughTime
}

/** Rounds up, because finishing early is a nicer surprise than finishing late. */
internal fun Duration.toRoughTime(): RoughTime = when {
    this <= 5.seconds -> RoughTime.FewSeconds
    this <= 55.seconds -> RoughTime.Seconds(roundUp(this / SECONDS_STEP.seconds) * SECONDS_STEP)
    this <= 90.minutes -> RoughTime.Minutes(roundUp(this / 1.minutes))
    this <= 24.hours -> RoughTime.Hours(roundUp(this / 1.hours))
    else -> RoughTime.OverADay
}

private fun roundUp(value: Double) = ceil(value).toInt()
