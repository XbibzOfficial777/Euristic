package com.app.euristic.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.app.euristic.R
import com.app.euristic.qr.QrDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrScannerScreen(
    onResult: (String) -> Unit, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok ->
        granted = ok
        denied = !ok
    }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(Manifest.permission.CAMERA)
    }

    FeatureScaffold(
        title = stringResource(R.string.settings_qr),
        testTag = "qr_scanner_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        BodyText(stringResource(R.string.settings_qr_body))
        if (!granted) {
            SectionCard {
                BodyText(
                    if (denied) stringResource(R.string.error_generic)
                    else stringResource(R.string.settings_qr_body),
                )
                PrimaryAction(
                    text = stringResource(R.string.grant),
                    testTag = "qr_grant_permission",
                ) { launcher.launch(Manifest.permission.CAMERA) }
                // Fixture path for KVM/emulator without a camera: decode a
                // generated QR bitmap through the same ZXing pipeline.
                SecondaryAction(
                    text = "QR · Euristic",
                    testTag = "qr_fixture_decode",
                ) {
                    val fixture = "euristic://listen?room=TEST01&song=fixture&pos=0&at=0&playing=0"
                    val bitmap = QrDecoder.encodeQr(fixture)
                    val decoded = bitmap?.let { QrDecoder.decodeBitmap(it) }
                    if (decoded != null) onResult(decoded)
                }
            }
        } else {
            val delivered = remember { AtomicBoolean(false) }
            val executor = remember { Executors.newSingleThreadExecutor() }
            DisposableEffect(Unit) {
                onDispose {
                    // Bound to the Activity lifecycle, so without this the
                    // camera + ZXing analyzer keep running after leaving
                    // the screen (battery + privacy).
                    val _ = runCatching {
                        ProcessCameraProvider.getInstance(context).get().unbindAll()
                    }
                    executor.shutdown()
                }
            }
            Box(
                Modifier.fillMaxSize().testTag("qr_preview"),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener({
                            val _ = runCatching {
                                val provider = future.get()
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                analysis.setAnalyzer(executor) { image ->
                                    try {
                                        if (!delivered.get()) {
                                            val text = QrDecoder.decodeImageProxy(image)
                                            if (!text.isNullOrBlank() &&
                                                delivered.compareAndSet(false, true)
                                            ) {
                                                previewView.post { onResult(text) }
                                            }
                                        }
                                    } finally {
                                        image.close()
                                    }
                                }
                                provider.unbindAll()
                                provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis,
                                )
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.size(260.dp)
                        .border(3.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(28.dp))
                        .background(Color.Transparent)
                        .testTag("qr_reticle"),
                )
                Column(
                    Modifier.align(Alignment.BottomCenter).padding(20.dp),
                ) {
                    Text(
                        stringResource(R.string.settings_qr),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}
