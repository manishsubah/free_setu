package com.manishsubah.freesetu.core.designsystem.permission

import androidx.compose.runtime.Composable

@Composable
actual fun rememberLocalNetworkPermission(onResult: (isGranted: Boolean) -> Unit): () -> Unit = { onResult(true) }
