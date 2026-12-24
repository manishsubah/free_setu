package com.manishsubah.freesetu.core.designsystem.permission

import androidx.compose.runtime.Composable

/**
 * Returns a function that asks the user for local network access where the system requires it.
 *
 * [onResult] is passed here and not with each request, so the answer still arrives when Android rebuilds the
 * screen while the question is open.
 */
@Composable
expect fun rememberLocalNetworkPermission(onResult: (isGranted: Boolean) -> Unit): () -> Unit
