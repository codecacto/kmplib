package br.com.codecacto.kmplib.face

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.codecacto.kmplib.core.util.AppLogger
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "KmpLibFace"
private const val ANALYSIS_WIDTH = 640
private const val ANALYSIS_HEIGHT = 480

/** CameraX (`Preview` + `ImageAnalysis`) na câmera da frente, com o ML Kit em cima de cada quadro. */
@Composable
internal actual fun PlatformFaceCamera(machine: FaceCaptureMachine, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val camera = remember(machine) { FaceCameraSession(machine) }

    LaunchedEffect(camera, lifecycleOwner) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            machine.unavailable(FaceUnavailableReason.CAMERA_PERMISSION_MISSING)
            return@LaunchedEffect
        }
        try {
            val provider = withContext(Dispatchers.IO) { ProcessCameraProvider.getInstance(context).get() }
            camera.start(provider, lifecycleOwner, previewView)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Câmera do rosto não abriu (${e::class.simpleName}).")
            machine.unavailable(FaceUnavailableReason.CAMERA_FAILED)
        }
    }
    DisposableEffect(camera) { onDispose { camera.stop() } }

    AndroidView(factory = { previewView }, modifier = modifier)
}

/** [start] e [stop] são da thread principal; a análise roda no executor próprio, um quadro por vez. */
private class FaceCameraSession(private val machine: FaceCaptureMachine) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var detector: FaceDetector? = null
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var stopped = false

    fun start(cameraProvider: ProcessCameraProvider, owner: LifecycleOwner, view: PreviewView) {
        if (stopped) return
        if (!cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
            machine.unavailable(FaceUnavailableReason.NO_CAMERA)
            return
        }
        unbind()
        val faceDetector = detector ?: FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .enableTracking()
                .build(),
        ).also { detector = it }
        val rotation = view.display?.rotation ?: Surface.ROTATION_0
        val newPreview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
        val newAnalysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .setTargetRotation(rotation)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    )
                    .build(),
            )
            .build()
        newAnalysis.setAnalyzer(executor) { proxy -> analyze(proxy, faceDetector) }
        cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, newPreview, newAnalysis)
        provider = cameraProvider
        preview = newPreview
        analysis = newAnalysis
    }

    fun stop() {
        stopped = true
        unbind()
        // Na fila da análise: só apaga depois que o quadro em andamento terminar.
        executor.execute {
            machine.release()
            detector?.close()
        }
        executor.shutdown()
    }

    /** Solta só o que esta tela ligou. */
    private fun unbind() {
        analysis?.clearAnalyzer()
        listOfNotNull(preview, analysis).forEach { provider?.unbind(it) }
        preview = null
        analysis = null
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy, faceDetector: FaceDetector) {
        try {
            val media = proxy.image ?: return
            val rotation = proxy.imageInfo.rotationDegrees
            // Espera aqui: a imagem só pode ser fechada depois que o ML Kit terminar com ela.
            val faces = Tasks.await(faceDetector.process(InputImage.fromMediaImage(media, rotation)))
            machine.onFrame(CameraXFaceFrame(proxy, rotation), faces.toDetectedFaces())
        } catch (e: Exception) {
            AppLogger.w(TAG, "Quadro do rosto ignorado (${e::class.simpleName}).")
        } catch (e: OutOfMemoryError) {
            AppLogger.w(TAG, "Quadro do rosto ignorado (sem memória).")
        } finally {
            proxy.close()
        }
    }
}

private fun List<Face>.toDetectedFaces(): DetectedFaces {
    val face = maxByOrNull { it.boundingBox.width() } ?: return DetectedFaces(count = 0)
    val box = face.boundingBox
    val leftEye = face.leftEyeOpenProbability
    val rightEye = face.rightEyeOpenProbability
    return DetectedFaces(
        count = size,
        box = FaceBox(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat()),
        yawDegrees = face.headEulerAngleY,
        pitchDegrees = face.headEulerAngleX,
        rollDegrees = face.headEulerAngleZ,
        eyeOpenness = if (leftEye != null && rightEye != null) minOf(leftEye, rightEye) else null,
        landmarks = face.toLandmarks(),
        trackingId = face.trackingId,
    )
}

private fun Face.toLandmarks(): FaceLandmarks? {
    fun point(type: Int): FacePoint? = getLandmark(type)?.position?.let { FacePoint(it.x, it.y) }
    return FaceLandmarks.of(
        eyeA = point(FaceLandmark.LEFT_EYE) ?: return null,
        eyeB = point(FaceLandmark.RIGHT_EYE) ?: return null,
        nose = point(FaceLandmark.NOSE_BASE) ?: return null,
        mouthA = point(FaceLandmark.MOUTH_LEFT) ?: return null,
        mouthB = point(FaceLandmark.MOUTH_RIGHT) ?: return null,
    )
}

/** O `ImageProxy` visto em pé. A luz sai direto do plano Y, sem cópia; a cor só é convertida quando vira foto. */
private class CameraXFaceFrame(private val proxy: ImageProxy, private val rotation: Int) : FaceFrame {
    private val sideways = rotation == 90 || rotation == 270
    private val plane = proxy.planes[0]
    private val buffer: ByteBuffer = plane.buffer
    private val rowStride = plane.rowStride
    private val pixelStride = plane.pixelStride

    override val width: Int = if (sideways) proxy.height else proxy.width
    override val height: Int = if (sideways) proxy.width else proxy.height

    override fun luma(x: Int, y: Int): Int {
        val (bx, by) = uprightToBuffer(x, y, proxy.width, proxy.height, rotation)
        return buffer.get(by * rowStride + bx * pixelStride).toInt() and 0xFF
    }

    override fun copyRgb(): RgbImage? {
        val bitmap = proxy.toBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        return try {
            if (bitmap.width != proxy.width || bitmap.height != proxy.height) return null
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val bytes = ByteArray(width * height * 3)
            var i = 0
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val (bx, by) = uprightToBuffer(x, y, proxy.width, proxy.height, rotation)
                    val color = pixels[by * proxy.width + bx]
                    bytes[i++] = (color shr 16).toByte()
                    bytes[i++] = (color shr 8).toByte()
                    bytes[i++] = color.toByte()
                }
            }
            RgbImage(width, height, bytes)
        } finally {
            pixels.fill(0)
            bitmap.recycle()
        }
    }
}
