package com.manishsubah.freesetu.scan

import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.SurfaceRequest
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.camera_help
import com.manishsubah.freesetu.resources.camera_starting
import com.manishsubah.freesetu.resources.camera_title
import org.jetbrains.compose.resources.stringResource

/** [viewfinder] is null until the camera is ready. */
@Composable
internal fun ScannerContent(viewfinder: SurfaceRequest?, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.medium)) {
        ScreenTitle(stringResource(Res.string.camera_title), onBack = onClose)
        Text(
            text = stringResource(Res.string.camera_help),
            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.medium),
            textAlign = TextAlign.Center,
        )
        Box(Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
            if (viewfinder == null) {
                LoadingMessage(stringResource(Res.string.camera_starting))
            } else {
                CameraXViewfinder(viewfinder, Modifier.fillMaxSize())
            }
        }
    }
}
