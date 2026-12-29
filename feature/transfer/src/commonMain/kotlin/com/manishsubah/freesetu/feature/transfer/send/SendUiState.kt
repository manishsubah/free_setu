package com.manishsubah.freesetu.feature.transfer.send

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.speed.TransferSpeed

/** A device whose [key] the user already trusts. Files go to that key only, whoever answers at the [addresses]. */
data class SendTarget(val name: String, val addresses: List<PeerAddress>, val key: KeyFingerprint)

/** [target] is null until a device has been chosen. [sharedFiles] come from another app and still need a device. */
data class SendUiState(
    val target: SendTarget? = null,
    val step: SendStep = SendStep.Ready(),
    val sharedFiles: List<FileSource> = emptyList(),
)

sealed interface SendStep {
    data class Ready(val lastResult: SendOutcome? = null) : SendStep

    data object CheckingSelection : SendStep
    data class Review(val files: List<FileOffer>, val totalBytes: Long) : SendStep
    data object SelectionUnavailable : SendStep

    /** With [hasFiles], they do not have to be chosen again. */
    data class PermissionNeeded(val hasFiles: Boolean) : SendStep
    data object TooManyFiles : SendStep
    data object Cancelled : SendStep
    data class NeedsOriginals(val id: String, val mismatch: Boolean = false) : SendStep
    data object ResumeUnavailable : SendStep

    sealed interface Running : SendStep
    data object OpeningFiles : Running
    data class WaitingForAnswer(val fileNames: List<String>) : Running
    data class Reconnecting(
        val attempt: Int,
        val limit: Int,
        val repairing: Boolean,
        val progress: TransferProgress?,
    ) : Running
    data class Sending(val progress: TransferProgress, val speed: TransferSpeed? = null) : Running
}
