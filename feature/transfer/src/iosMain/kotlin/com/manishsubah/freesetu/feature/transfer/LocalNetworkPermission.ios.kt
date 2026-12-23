package com.manishsubah.freesetu.feature.transfer

import androidx.compose.runtime.Composable

@Composable
actual fun rememberLocalNetworkPermission(onResult: (isGranted: Boolean) -> Unit): () -> Unit = { onResult(true) }
