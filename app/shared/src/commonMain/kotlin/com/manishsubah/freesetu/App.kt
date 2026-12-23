package com.manishsubah.freesetu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.manishsubah.freesetu.core.domain.APP_NAME
import com.manishsubah.freesetu.core.network.createTransportSecurity
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.running_on
import com.manishsubah.freesetu.resources.tls13_available
import com.manishsubah.freesetu.resources.tls13_unavailable
import org.jetbrains.compose.resources.stringResource

@Composable
@Preview
fun App() {
    val platformName = remember { getPlatform().name }
    val supportsTls13 = remember { createTransportSecurity().supportsTls13 }

    MaterialTheme {
        StartScreen(platformName = platformName, supportsTls13 = supportsTls13)
    }
}

@Composable
private fun StartScreen(platformName: String, supportsTls13: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeContentPadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = APP_NAME,
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = stringResource(Res.string.running_on, platformName),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(
                if (supportsTls13) Res.string.tls13_available else Res.string.tls13_unavailable,
            ),
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}
