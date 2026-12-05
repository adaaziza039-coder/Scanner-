package com.example.barcheck

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    var result by remember { mutableStateOf<ScanResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val r = result
        if (r == null) {
            if (!granted) Text("Camera permission is required.", Modifier.padding(16.dp))
            else Box(Modifier.weight(1f)) {
                CameraView { code ->
                    if (!loading) {
                        loading = true
                        scope.launch { result = Verifier.check(code); loading = false }
                    }
                }
                if (loading) CircularProgressIndicator(Modifier.padding(24.dp))
            }
        } else {
            ResultCard(r) { result = null }
        }
    }
}

@Composable
fun ResultCard(r: ScanResult, onAgain: () -> Unit) {
    val (label, color) = when (r.verdict) {
        Verdict.INVALID -> "SUSPICIOUS: invalid barcode" to Color(0xFFC62828)
        Verdict.UNKNOWN -> "UNKNOWN: not in databases" to Color(0xFFEF6C00)
        Verdict.REGISTERED -> "REGISTERED (authenticity not confirmed)" to Color(0xFF2E7D32)
    }
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, color = color, style = MaterialTheme.typography.titleLarge)
        Text("Code: ${r.code}")
        r.product?.let {
            Text(it.name, style = MaterialTheme.typography.titleMedium)
            it.brand?.let { b -> Text("Brand: $b") }
            Text("Source: ${it.source}", style = MaterialTheme.typography.bodySmall)
        }
        r.notes.forEach { Text("• $it") }
        if (r.code.startsWith("http://") || r.code.startsWith("https://")) {
            val uri = LocalUriHandler.current
            val host = try { java.net.URI(r.code).host ?: "" } catch (e: Exception) { "" }
            Text("QR link goes to: $host", style = MaterialTheme.typography.titleSmall)
            Text("Fake products often use look-alike verification sites. Make sure this is the brand's official domain.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { uri.openUri(r.code) }) { Text("Open link") }
        }
        Button(onClick = onAgain) { Text("Scan again") }
    }
}
@Composable
fun CameraView(onCode: (String) -> Unit) {
    val owner = LocalLifecycleOwner.current
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
        val pv = PreviewView(c)
        val future = ProcessCameraProvider.getInstance(c)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
            val scanner = BarcodeScanning.getClient()
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(ContextCompat.getMainExecutor(c)) { proxy ->
                val img = proxy.image
                if (img == null) { proxy.close(); return@setAnalyzer }
                scanner.process(InputImage.fromMediaImage(img, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { list -> list.firstNotNullOfOrNull { it.rawValue }?.let(onCode) }
                    .addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(c))
        pv
    })
}
