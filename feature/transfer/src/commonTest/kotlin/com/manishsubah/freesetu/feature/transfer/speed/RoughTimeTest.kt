package com.manishsubah.freesetu.feature.transfer.speed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class RoughTimeTest {
    @Test
    fun roundsUpToASimpleNumber() {
        mapOf(
            Duration.ZERO to RoughTime.FewSeconds,
            5.seconds to RoughTime.FewSeconds,
            5.seconds + 1.milliseconds to RoughTime.Seconds(10),
            41.seconds to RoughTime.Seconds(45),
            55.seconds to RoughTime.Seconds(55),
            56.seconds to RoughTime.Minutes(1),
            61.seconds to RoughTime.Minutes(2),
            90.minutes to RoughTime.Minutes(90),
            91.minutes to RoughTime.Hours(2),
            24.hours to RoughTime.Hours(24),
            24.hours + 1.seconds to RoughTime.OverADay,
            Duration.INFINITE to RoughTime.OverADay,
        ).forEach { (exact, rough) -> assertEquals(rough, exact.toRoughTime(), "$exact") }
    }
}
