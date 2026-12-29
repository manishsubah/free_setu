package com.manishsubah.freesetu.scan

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.InitializationException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.manishsubah.freesetu.AppTheme
import com.manishsubah.freesetu.feature.pairing.scan.ScanResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Enough detail for the longest pairing code, and still fast to search. */
private val PICTURE_SIZE = Size(1280, 720)

/**
 * Shows the camera until it sees a QR code, then answers [CameraCodeScanner] and closes.
 *
 * Pictures exist only in memory, one at a time. They are never saved.
 */
class ScanActivity : ComponentActivity(), KoinComponent {

    private val scanner: CameraCodeScanner by inject()
    private val viewfinder = MutableStateFlow<SurfaceRequest?>(null)
    private var request: CompletableDeferred<ScanResult>? = null

    private val askForCamera = registerForActivityResult(RequestPermission()) { isGranted ->
        if (isGranted) startCamera() else request?.complete(ScanResult.CameraDenied)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val current = scanner.request ?: return finish()
        request = current
        lifecycleScope.launch {
            current.join()
            finish()
        }
        setContent {
            AppTheme { ScannerContent(viewfinder.collectAsStateWithLifecycle().value, onClose = ::finish) }
        }
        when {
            checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> startCamera()
            // After turning the phone, the question is still open and answers this new screen.
            savedInstanceState == null -> askForCamera.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onDestroy() {
        // Does nothing when a code was found. Turning the phone also ends up here, but does not end the scan.
        if (isFinishing) request?.complete(ScanResult.Closed)
        super.onDestroy()
    }

    private fun startCamera() {
        lifecycleScope.launch {
            try {
                val cameras = ProcessCameraProvider.awaitInstance(this@ScanActivity)
                val camera = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                    .firstOrNull(cameras::hasCamera)
                if (camera == null) {
                    request?.complete(ScanResult.Unavailable)
                } else {
                    cameras.unbindAll()
                    cameras.bindToLifecycle(this@ScanActivity, camera, preview(), codeSearch())
                }
            } catch (_: InitializationException) {
                request?.complete(ScanResult.Unavailable)
            } catch (_: IllegalArgumentException) {
                // This camera cannot give the pictures that the scanner needs.
                request?.complete(ScanResult.Unavailable)
            }
        }
    }

    private fun preview() = Preview.Builder().build().apply {
        setSurfaceProvider { viewfinder.value = it }
    }

    private fun codeSearch(): ImageAnalysis {
        val size = ResolutionStrategy(PICTURE_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
        val reader = QrReader()
        return ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(size).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .apply {
                setAnalyzer(Dispatchers.Default.limitedParallelism(1).asExecutor()) { picture ->
                    picture.use { search(reader, it) }
                }
            }
    }

    private fun search(reader: QrReader, picture: ImageProxy) {
        val brightness = picture.planes.first()
        val text = reader.read(brightness.buffer, brightness.rowStride, picture.width, picture.height) ?: return
        request?.complete(ScanResult.Found(text))
    }
}
