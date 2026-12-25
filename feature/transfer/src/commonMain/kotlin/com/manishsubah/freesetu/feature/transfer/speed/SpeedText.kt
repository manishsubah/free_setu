package com.manishsubah.freesetu.feature.transfer.speed

import androidx.compose.runtime.Composable
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.few_seconds_left
import com.manishsubah.freesetu.feature.transfer.resources.hours_left
import com.manishsubah.freesetu.feature.transfer.resources.minutes_left
import com.manishsubah.freesetu.feature.transfer.resources.over_a_day_left
import com.manishsubah.freesetu.feature.transfer.resources.seconds_left
import com.manishsubah.freesetu.feature.transfer.resources.speed
import com.manishsubah.freesetu.feature.transfer.resources.speed_and_time_left
import com.manishsubah.freesetu.feature.transfer.ui.fileSizeText
import kotlin.time.Duration
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** For example "2.1 MB/s, about 3 minutes left". */
@Composable
internal fun speedText(speed: TransferSpeed): String {
    val perSecond = stringResource(Res.string.speed, fileSizeText(speed.bytesPerSecond))
    val timeLeft = speed.timeLeft ?: return perSecond
    return stringResource(Res.string.speed_and_time_left, perSecond, timeLeftText(timeLeft))
}

@Composable
private fun timeLeftText(timeLeft: Duration): String = when (val time = timeLeft.toRoughTime()) {
    RoughTime.FewSeconds -> stringResource(Res.string.few_seconds_left)
    is RoughTime.Seconds -> pluralStringResource(Res.plurals.seconds_left, time.count, time.count)
    is RoughTime.Minutes -> pluralStringResource(Res.plurals.minutes_left, time.count, time.count)
    is RoughTime.Hours -> pluralStringResource(Res.plurals.hours_left, time.count, time.count)
    RoughTime.OverADay -> stringResource(Res.string.over_a_day_left)
}
