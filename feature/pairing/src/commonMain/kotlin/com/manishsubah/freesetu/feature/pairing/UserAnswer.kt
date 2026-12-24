package com.manishsubah.freesetu.feature.pairing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

/** Waits for a yes or no from the user. An answer never counts for a later question. */
internal class UserAnswer {
    private val current = MutableStateFlow<CompletableDeferred<Boolean>?>(null)

    /** Suspends until [give] is called. [showQuestion] puts the question on screen. */
    suspend fun await(showQuestion: () -> Unit): Boolean {
        val answer = CompletableDeferred<Boolean>()
        current.value = answer
        showQuestion()
        return answer.await()
    }

    fun give(isYes: Boolean) {
        current.value?.complete(isYes)
    }
}
