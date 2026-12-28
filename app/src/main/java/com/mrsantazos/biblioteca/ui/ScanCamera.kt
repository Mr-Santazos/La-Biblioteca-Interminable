package com.mrsantazos.biblioteca.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.mrsantazos.biblioteca.scan.TextLine

/**
 * La cámara, leyendo códigos todo el rato. Las imágenes no salen del móvil ni se guardan.
 *
 * Cada vez que [photo] sube se lee el texto de lo que se ve. Con [onCover] nulo, no se ha podido hacer la foto.
 */
@Composable
internal fun ScanCamera(photo: Int, onBarcode: (String) -> Unit, onCover: (List<TextLine>?) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    // Puede haberse dado desde los ajustes.
    LifecycleResumeEffect(Unit) {
        granted = allowed()
        onPauseOrDispose {}
    }
    if (granted) {
        Preview(photo, onBarcode, onCover, modifier)
        return
    }
    Column(
        modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text("Hace falta permiso para usar la cámara.", color = Color.White, textAlign = TextAlign.Center)
        Button(
            onClick = {
                // Si ya se ha rechazado, Android no vuelve a preguntar.
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            },
        ) { Text("Abrir los ajustes") }
    }
}

@Composable
private fun Preview(photo: Int, onBarcode: (String) -> Unit, onCover: (List<TextLine>?) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val barcode by rememberUpdatedState(onBarcode)
    val cover by rememberUpdatedState(onCover)
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val barcodes = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_UPC_A).build(),
        )
    }
    val texts = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS or CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        }
    }
    DisposableEffect(owner) {
        controller.setImageAnalysisAnalyzer(executor) @OptIn(ExperimentalGetImage::class) { frame ->
            val image = frame.image
            if (image == null) {
                frame.close()
            } else {
                barcodes.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
                    .addOnSuccessListener { found -> found.firstNotNullOfOrNull { it.rawValue }?.let(barcode) }
                    .addOnCompleteListener { frame.close() }
            }
        }
        controller.bindToLifecycle(owner)
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            barcodes.close()
            texts.close()
        }
    }
    val first = remember { photo }
    LaunchedEffect(photo) {
        if (photo == first) return@LaunchedEffect
        controller.takePicture(
            executor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val picture = image.use { InputImage.fromBitmap(it.toBitmap(), it.imageInfo.rotationDegrees) }
                    texts.process(picture)
                        .addOnSuccessListener { read ->
                            cover(
                                read.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                                    line.boundingBox?.let { TextLine(line.text, it.height(), it.top) }
                                },
                            )
                        }
                        .addOnFailureListener { cover(null) }
                }

                override fun onError(exception: ImageCaptureException) = cover(null)
            },
        )
    }
    AndroidView(
        factory = {
            PreviewView(it).apply {
                // La otra forma de pintar se sale de las esquinas redondeadas.
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                this.controller = controller
            }
        },
        modifier = modifier,
    )
}
