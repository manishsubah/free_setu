package com.manishsubah.freesetu.feature.pairing.match

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.WaitingLaptop
import com.manishsubah.freesetu.core.domain.WaitingLaptops
import com.manishsubah.freesetu.feature.pairing.resources.Res
import com.manishsubah.freesetu.feature.pairing.resources.allow_search
import com.manishsubah.freesetu.feature.pairing.resources.permission_needed
import com.manishsubah.freesetu.feature.pairing.resources.searching
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LaptopList(search: WaitingLaptops, onChoose: (WaitingLaptop) -> Unit, onAllow: () -> Unit) = when (search) {
    WaitingLaptops.NotAllowed -> {
        Text(stringResource(Res.string.permission_needed), textAlign = TextAlign.Center)
        SecondaryButton(stringResource(Res.string.allow_search), onAllow)
    }
    is WaitingLaptops.Found -> if (search.laptops.isEmpty()) {
        LoadingMessage(stringResource(Res.string.searching))
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            search.laptops.forEach { laptop -> key(laptop.address) { LaptopRow(laptop, onChoose) } }
        }
    }
}

/** Shows the address too, because two laptops can have the same name. */
@Composable
private fun LaptopRow(laptop: WaitingLaptop, onChoose: (WaitingLaptop) -> Unit) =
    Card(onClick = { onChoose(laptop) }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.medium)) {
            Text(laptop.name.value, style = MaterialTheme.typography.titleMedium)
            Text(
                text = laptop.address.toShortText(usualPort = PeerAddress.DEFAULT_PAIRING_PORT),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
